package net.blazemc.login.storage;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import net.blazemc.login.config.DatabaseSettings;
import net.blazemc.login.model.AccountStatus;
import net.blazemc.login.model.AccountType;
import net.blazemc.login.security.Argon2PasswordHasher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class DatabaseManagerTest {

    private static final UUID CRACKED = UUID.fromString("8a90c0c4-135a-3a09-91cf-d7bc5306cad6");
    private static final UUID PREMIUM = UUID.fromString("1f48bda5-d011-4abc-a777-6fdbe66647d0");

    @TempDir
    Path temp;

    @Test
    void sqliteInitializationCreatesSchemaAndSupportsAuthLifecycle() throws Exception {
        DatabaseManager database = openSqlite(temp);
        try {
            assertThat(database.isOpen()).isTrue();
            assertThat(database.loadedDriverClass()).isEqualTo("org.sqlite.JDBC");
            assertThat(Files.isRegularFile(database.sqliteFile())).isTrue();
            assertThat(database.tableExists("accounts")).isTrue();
            assertThat(database.tableExists("sessions")).isTrue();
            assertThat(database.tableExists("schema_migrations")).isTrue();
            assertThat(database.tableExists("premium_username_reservations")).isTrue();

            AccountRepository accounts = new AccountRepository(database);
            assertThat(accounts.findByUuid(CRACKED)).isEmpty();
            assertThat(accounts.findByUsername("Steve")).isEmpty();

            Argon2PasswordHasher hasher = new Argon2PasswordHasher(8192, 1, 1);
            String hash = hasher.hash("UniquePass9x".toCharArray());
            accounts.save(new AccountRecord(
                    CRACKED, "Steve", "steve", AccountType.CRACKED, hash, hasher.algorithmName(),
                    1L, 1L, "ip", AccountStatus.ACTIVE, 1, null
            ));
            AccountRecord loaded = accounts.findByUsername("Steve").orElseThrow();
            assertThat(loaded.uuid()).isEqualTo(CRACKED);
            assertThat(hasher.verify("UniquePass9x".toCharArray(), loaded.passwordHash())).isTrue();
            assertThat(hasher.verify("WrongPass99".toCharArray(), loaded.passwordHash())).isFalse();

            PremiumReservationRepository reservations = new PremiumReservationRepository(database);
            assertThat(reservations.findByUsername("Notch")).isEmpty();
            reservations.reserveVerified("Notch", PREMIUM, 99L);
            assertThat(reservations.findByUsername("notch").orElseThrow().premiumUuid()).isEqualTo(PREMIUM);
            assertThat(reservations.findByUuid(PREMIUM)).isPresent();
        } finally {
            database.close();
        }
    }

    @Test
    void sqliteRemainsAccessibleAfterRestartAndPreservesAccounts() throws Exception {
        Path data = temp.resolve("restart");
        DatabaseManager first = openSqlite(data);
        try {
            AccountRepository accounts = new AccountRepository(first);
            accounts.save(new AccountRecord(
                    CRACKED, "Steve", "steve", AccountType.CRACKED, "stored-hash", "ARGON2ID",
                    1L, 1L, "ip", AccountStatus.ACTIVE, 1, null
            ));
        } finally {
            first.close();
        }
        DatabaseManager second = openSqlite(data);
        try {
            AccountRecord loaded = new AccountRepository(second).findByUuid(CRACKED).orElseThrow();
            assertThat(loaded.username()).isEqualTo("Steve");
            assertThat(loaded.uuid()).isEqualTo(CRACKED);
            assertThat(loaded.passwordHash()).isEqualTo("stored-hash");
            assertThat(second.tableExists("premium_username_reservations")).isTrue();
        } finally {
            second.close();
        }
    }

    @Test
    void concurrentLookupsShareTheSqlitePool() throws Exception {
        DatabaseManager database = openSqlite(temp.resolve("concurrent"));
        try {
            AccountRepository accounts = new AccountRepository(database);
            accounts.save(new AccountRecord(
                    CRACKED, "Steve", "steve", AccountType.CRACKED, "hash", "ARGON2ID",
                    1L, 1L, "ip", AccountStatus.ACTIVE, 1, null
            ));
            int threads = 16;
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            CountDownLatch start = new CountDownLatch(threads);
            AtomicInteger hits = new AtomicInteger();
            List<Future<?>> futures = new ArrayList<>();
            try {
                for (int i = 0; i < threads; i++) {
                    futures.add(pool.submit(() -> {
                        start.countDown();
                        start.await(2, TimeUnit.SECONDS);
                        if (accounts.findByUuid(CRACKED).isPresent()
                                && accounts.findByUsername("Steve").isPresent()) {
                            hits.incrementAndGet();
                        }
                        return null;
                    }));
                }
                for (Future<?> future : futures) {
                    future.get(10, TimeUnit.SECONDS);
                }
            } finally {
                pool.shutdownNow();
            }
            assertThat(hits.get()).isEqualTo(threads);
        } finally {
            database.close();
        }
    }

    @Test
    void migratesExistingV1SchemaWithoutRewritingAccounts() throws Exception {
        Path data = temp.resolve("legacy");
        Path dbFile = data.resolve("database").resolve("accounts.db");
        Files.createDirectories(dbFile.getParent());
        Class.forName("org.sqlite.JDBC");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TABLE schema_migrations (
                      version INTEGER PRIMARY KEY,
                      name VARCHAR(128) NOT NULL,
                      applied_at BIGINT NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE accounts (
                      uuid TEXT PRIMARY KEY,
                      username VARCHAR(16) NOT NULL,
                      username_lower VARCHAR(16) NOT NULL UNIQUE,
                      account_type VARCHAR(16) NOT NULL,
                      password_hash TEXT,
                      hash_algorithm VARCHAR(32),
                      registered_at BIGINT NOT NULL,
                      last_login_at BIGINT NOT NULL,
                      ip_hash CHAR(64),
                      status VARCHAR(32) NOT NULL,
                      password_version INTEGER NOT NULL,
                      premium_uuid TEXT
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE sessions (
                      session_id_hash CHAR(64) PRIMARY KEY,
                      uuid TEXT NOT NULL,
                      created_at BIGINT NOT NULL,
                      expires_at BIGINT NOT NULL,
                      ip_hash CHAR(64),
                      password_version INTEGER NOT NULL
                    )
                    """);
            statement.executeUpdate("INSERT INTO schema_migrations(version, name, applied_at) VALUES (1, 'initial_schema', 1)");
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO accounts(uuid, username, username_lower, account_type, password_hash, hash_algorithm, registered_at, last_login_at, ip_hash, status, password_version, premium_uuid) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)")) {
                insert.setString(1, CRACKED.toString());
                insert.setString(2, "Steve");
                insert.setString(3, "steve");
                insert.setString(4, "CRACKED");
                insert.setString(5, "legacy-hash");
                insert.setString(6, "ARGON2ID");
                insert.setLong(7, 10L);
                insert.setLong(8, 10L);
                insert.setString(9, "ip");
                insert.setString(10, "ACTIVE");
                insert.setInt(11, 1);
                insert.setString(12, null);
                insert.executeUpdate();
            }
        }
        DatabaseManager database = openSqlite(data);
        try {
            AccountRecord loaded = new AccountRepository(database).findByUuid(CRACKED).orElseThrow();
            assertThat(loaded.uuid()).isEqualTo(CRACKED);
            assertThat(loaded.passwordHash()).isEqualTo("legacy-hash");
            assertThat(loaded.premiumUuid()).isNull();
            assertThat(database.tableExists("premium_username_reservations")).isTrue();
            assertThat(new PremiumReservationRepository(database).findByUsername("Steve")).isEmpty();
        } finally {
            database.close();
        }
    }

    @Test
    void usesLegacySqliteFileWhenCanonicalPathIsMissing() throws Exception {
        Path data = temp.resolve("legacy-path");
        Files.createDirectories(data);
        Path legacy = data.resolve("accounts.db");
        Class.forName("org.sqlite.JDBC");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + legacy.toAbsolutePath());
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE keep_me (id INTEGER)");
        }
        DatabaseManager database = openSqlite(data);
        try {
            assertThat(database.sqliteFile().toAbsolutePath()).isEqualTo(legacy.toAbsolutePath());
            assertThat(Files.exists(data.resolve("database").resolve("accounts.db"))).isFalse();
        } finally {
            database.close();
        }
    }

    @Test
    void sqliteJdbcJarContainsDriverAndNativeLibrary() throws Exception {
        Path sqliteJar = findSqliteJdbcJar();
        assertThat(sqliteJar).isNotNull();
        try (URLClassLoader child = new URLClassLoader(new URL[]{sqliteJar.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            assertThat(child.getResource("org/sqlite/JDBC.class")).isNotNull();
            assertThat(child.getResource("org/sqlite/native/Linux/x86_64/libsqlitejdbc.so")).isNotNull();
            assertThat(child.getResource("META-INF/services/java.sql.Driver")).isNotNull();
        }
        Class.forName("com.mysql.cj.jdbc.Driver");
    }

    private static DatabaseManager openSqlite(Path dataFolder) {
        DatabaseSettings settings = new DatabaseSettings(
                DatabaseSettings.Type.SQLITE, "accounts.db",
                "localhost", 3306, "blazemclogin", "root", "CHANGE_ME", false, 2
        );
        DatabaseManager database = new DatabaseManager(settings, dataFolder, Logger.getLogger("db-test"));
        database.open();
        return database;
    }

    private static Path findSqliteJdbcJar() {
        String classpath = System.getProperty("java.class.path");
        if (classpath == null) {
            return null;
        }
        for (String entry : classpath.split(File.pathSeparator)) {
            if (entry.contains("sqlite-jdbc") && entry.endsWith(".jar")) {
                return Path.of(entry);
            }
        }
        return null;
    }
}
