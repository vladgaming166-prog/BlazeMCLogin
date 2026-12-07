package net.blazemc.login.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.blazemc.login.config.DatabaseSettings;

public final class DatabaseManager implements AutoCloseable {

    private static final List<String> REQUIRED_TABLES = List.of(
            "schema_migrations", "accounts", "sessions"
    );
    private static final String RESERVATION_TABLE = "premium_username_reservations";
    private static final String[] MYSQL_DRIVER_CANDIDATES = {
            "com.mysql.cj.jdbc.Driver",
            "net.blazemc.login.libs.mysql.cj.jdbc.Driver",
            "org.mariadb.jdbc.Driver"
    };

    private final DatabaseSettings settings;
    private final Path dataFolder;
    private final Logger logger;
    private final SqlDialect dialect;
    private volatile HikariDataSource dataSource;
    private volatile Path sqliteFile;
    private volatile String loadedDriverClass;

    public DatabaseManager(DatabaseSettings settings, Path dataFolder, Logger logger) {
        this.settings = Objects.requireNonNull(settings);
        this.dataFolder = Objects.requireNonNull(dataFolder);
        this.logger = logger;
        this.dialect = new SqlDialect(settings.type());
    }

    public void open() {
        closeQuietly();
        try {
            logSelectedBackend();
            ClassLoader loader = DatabaseManager.class.getClassLoader();
            HikariConfig config = basePoolConfig();
            if (settings.type() == DatabaseSettings.Type.SQLITE) {
                this.sqliteFile = resolveSqliteFile();
                logSqlitePath(sqliteFile);
                SqliteNativeSupport.prepare(dataFolder, loader, logger);
                this.loadedDriverClass = loadDriver("org.sqlite.JDBC", loader);
                configureSqlite(config, sqliteFile);
            } else {
                this.loadedDriverClass = loadMysqlFamilyDriver(loader);
                configureMysql(config);
            }
            logger.info("[db] JDBC driver available class=" + loadedDriverClass
                    + " classLoader=" + loaderName(loader));
            this.dataSource = new HikariDataSource(config);
            logger.info("[db] connection creation succeeded pool=" + dataSource.getPoolName()
                    + " open=" + isOpen());
            SchemaMigrator migrator = new SchemaMigrator(this, dialect, logger);
            migrator.migrate();
            logger.info("[db] schema initialization succeeded");
            boolean reservations = migrator.ensurePremiumReservationTable();
            verifyRequiredTables(reservations);
            runTestQuery();
            applySqliteJournalBestEffort();
            logger.info("[db] database initialization complete type=" + settings.type()
                    + (sqliteFile == null ? "" : " file=" + sqliteFile.toAbsolutePath()));
        } catch (Exception ex) {
            logger.log(Level.SEVERE, "[db] database initialization failed type=" + settings.type()
                    + (sqliteFile == null ? "" : " file=" + sqliteFile)
                    + " driver=" + loadedDriverClass
                    + " original=" + JdbcExceptionFormatter.format(ex), ex);
            closeQuietly();
            throw new IllegalStateException("database initialization failed: " + JdbcExceptionFormatter.format(ex), ex);
        } catch (Error error) {
            logger.log(Level.SEVERE, "[db] database initialization failed type=" + settings.type()
                    + (sqliteFile == null ? "" : " file=" + sqliteFile)
                    + " driver=" + loadedDriverClass
                    + " original=" + JdbcExceptionFormatter.format(error), error);
            closeQuietly();
            throw error;
        }
    }

    public Connection connection() throws SQLException {
        HikariDataSource ds = dataSource;
        if (ds == null || ds.isClosed()) {
            throw new SQLException("database is not open");
        }
        return ds.getConnection();
    }

    public SqlDialect dialect() {
        return dialect;
    }

    public DatabaseSettings settings() {
        return settings;
    }

    public Path dataFolder() {
        return dataFolder;
    }

    public Path sqliteFile() {
        return sqliteFile;
    }

    public String loadedDriverClass() {
        return loadedDriverClass;
    }

    public boolean isOpen() {
        HikariDataSource ds = dataSource;
        return ds != null && !ds.isClosed();
    }

    public void reconnect() {
        logger.info("[BlazeMCLogin] Reconnecting database...");
        open();
    }

    @Override
    public void close() {
        closeQuietly();
    }

    Set<String> listTables() throws SQLException {
        try (Connection connection = connection()) {
            Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            DatabaseMetaData meta = connection.getMetaData();
            String catalog = connection.getCatalog();
            try (ResultSet rs = meta.getTables(catalog, null, "%", new String[]{"TABLE"})) {
                while (rs.next()) {
                    String name = rs.getString("TABLE_NAME");
                    if (name != null && !name.isBlank()) {
                        names.add(name);
                    }
                }
            }
            if (names.isEmpty() && dialect.sqlite()) {
                try (Statement statement = connection.createStatement();
                     ResultSet rs = statement.executeQuery(
                             "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'")) {
                    while (rs.next()) {
                        names.add(rs.getString(1));
                    }
                }
            }
            return names;
        }
    }

    boolean tableExists(String table) throws SQLException {
        String wanted = table.toLowerCase(Locale.ROOT);
        for (String name : listTables()) {
            if (name.toLowerCase(Locale.ROOT).equals(wanted)) {
                return true;
            }
        }
        return false;
    }

    private void logSelectedBackend() {
        if (settings.type() == DatabaseSettings.Type.SQLITE) {
            logger.info("[db] selected database type=SQLITE sqliteFile=" + settings.sqliteFile());
            return;
        }
        logger.info("[db] selected database type=" + settings.type()
                + " host=" + settings.mysqlHost()
                + " port=" + settings.mysqlPort()
                + " database=" + settings.mysqlDatabase()
                + " username=" + settings.mysqlUsername()
                + " ssl=" + settings.mysqlSsl()
                + " poolSize=" + settings.poolSize()
                + " password=(redacted)");
    }

    private Path resolveSqliteFile() {
        String configured = settings.sqliteFile() == null || settings.sqliteFile().isBlank()
                ? "accounts.db"
                : settings.sqliteFile().trim();
        Path configuredPath = Path.of(configured);
        if (configuredPath.isAbsolute()) {
            return configuredPath.normalize();
        }
        Path canonical = dataFolder.resolve("database").resolve(configuredPath.getFileName().toString()).normalize();
        Path legacy = dataFolder.resolve(configuredPath.getFileName().toString()).normalize();
        try {
            Path parent = canonical.getParent();
            if (parent != null && Files.exists(parent) && !Files.isDirectory(parent)) {
                logger.severe("[db] SQLite parent path exists but is not a directory: " + parent
                        + " — using " + legacy + " so the existing path is not overwritten");
                return legacy;
            }
            if (Files.isRegularFile(canonical) && Files.isRegularFile(legacy) && !canonical.equals(legacy)) {
                logger.warning("[db] Both " + canonical.toAbsolutePath() + " and legacy "
                        + legacy.toAbsolutePath() + " exist. Using the canonical file. The legacy file is left untouched.");
            }
            if (!Files.exists(canonical) && Files.isRegularFile(legacy)) {
                logger.warning("[db] Using existing SQLite file at legacy path " + legacy.toAbsolutePath()
                        + " (canonical path " + canonical.toAbsolutePath() + " does not exist). Existing accounts are preserved.");
                return legacy;
            }
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to prepare SQLite directory for " + canonical, ex);
        }
        return canonical;
    }

    private void logSqlitePath(Path file) {
        Path parent = file.getParent();
        boolean parentExists = parent != null && Files.isDirectory(parent);
        boolean parentWritable = parent != null && Files.isWritable(parent);
        boolean fileExists = Files.isRegularFile(file);
        boolean fileWritable = fileExists && Files.isWritable(file);
        logger.info("[db] sqlite path=" + file.toAbsolutePath()
                + " fileExists=" + fileExists
                + " fileWritable=" + (fileExists ? fileWritable : "n/a-will-create")
                + " parent=" + (parent == null ? "none" : parent.toAbsolutePath())
                + " parentExists=" + parentExists
                + " parentWritable=" + parentWritable);
        if (parent != null && !parentExists) {
            throw new IllegalStateException("SQLite parent directory does not exist: " + parent);
        }
        if (parent != null && !parentWritable) {
            throw new IllegalStateException("SQLite parent directory is not writable: " + parent);
        }
        if (fileExists && !fileWritable) {
            throw new IllegalStateException("SQLite database file is not writable: " + file);
        }
    }

    private HikariConfig basePoolConfig() {
        HikariConfig config = new HikariConfig();
        config.setPoolName("BlazeMCLogin");
        config.setMaximumPoolSize(Math.max(2, settings.poolSize()));
        config.setMinimumIdle(1);
        config.setConnectionTimeout(10_000);
        config.setValidationTimeout(3_000);
        config.setIdleTimeout(300_000);
        config.setMaxLifetime(1_800_000);
        config.setInitializationFailTimeout(15_000);
        config.setConnectionTestQuery("SELECT 1");
        config.setRegisterMbeans(false);
        config.setAutoCommit(true);
        return config;
    }

    private void configureSqlite(HikariConfig config, Path file) {
        String jdbcPath = file.toAbsolutePath().normalize().toString().replace('\\', '/');
        config.setJdbcUrl("jdbc:sqlite:" + jdbcPath);
        config.setDriverClassName(loadedDriverClass);
        config.setMaximumPoolSize(1);
        config.setMinimumIdle(1);
        config.setIdleTimeout(0);
        config.setMaxLifetime(0);
        config.setKeepaliveTime(0);
        // WAL is applied best-effort after the pool is up. Setting it as a Hikari
        // dataSource property aborts pool init on NFS/no-shm hosts.
        config.setConnectionInitSql("PRAGMA foreign_keys = ON");
        logger.info("[db] sqlite jdbcUrl=jdbc:sqlite:" + jdbcPath);
    }

    private void configureMysql(HikariConfig config) {
        String host = settings.mysqlHost();
        int port = settings.mysqlPort();
        String db = settings.mysqlDatabase();
        String params = "useUnicode=true&characterEncoding=utf8&cachePrepStmts=true&prepStmtCacheSize=250"
                + "&prepStmtCacheSqlLimit=2048&useSSL=" + settings.mysqlSsl()
                + "&requireSSL=" + settings.mysqlSsl()
                + "&allowPublicKeyRetrieval=" + !settings.mysqlSsl();
        String jdbcUrl = "jdbc:mysql://" + host + ":" + port + "/" + db + "?" + params;
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(settings.mysqlUsername());
        config.setPassword(settings.mysqlPassword());
        config.setDriverClassName(loadedDriverClass);
        logger.info("[db] mysql jdbcUrl=" + jdbcUrl + " username=" + settings.mysqlUsername() + " password=(redacted)");
    }

    private String loadDriver(String className, ClassLoader loader) {
        try {
            Class.forName(className, true, loader);
            logger.info("[db] JDBC driver loaded class=" + className);
            return className;
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException("JDBC driver is not available: " + className
                    + " classLoader=" + loaderName(loader), ex);
        }
    }

    private String loadMysqlFamilyDriver(ClassLoader loader) {
        List<String> missing = new ArrayList<>();
        for (String className : MYSQL_DRIVER_CANDIDATES) {
            try {
                Class.forName(className, true, loader);
                logger.info("[db] JDBC driver loaded class=" + className);
                return className;
            } catch (ClassNotFoundException ex) {
                missing.add(className);
            }
        }
        throw new IllegalStateException("MySQL/MariaDB JDBC driver is not available. Tried: " + missing
                + " classLoader=" + loaderName(loader));
    }

    private void verifyRequiredTables(boolean reservationsReady) {
        try {
            Set<String> tables = listTables();
            logger.info("[db] tables present=" + tables);
            List<String> missing = new ArrayList<>();
            for (String required : REQUIRED_TABLES) {
                if (!containsIgnoreCase(tables, required)) {
                    missing.add(required);
                }
            }
            boolean reservationPresent = containsIgnoreCase(tables, RESERVATION_TABLE);
            logger.info("[db] required tables accounts/sessions/schema_migrations missing=" + missing
                    + " premium_username_reservations=" + reservationPresent
                    + " reservationInit=" + reservationsReady);
            if (!missing.isEmpty()) {
                throw new IllegalStateException("required authentication tables are missing: " + missing
                        + " present=" + tables);
            }
            if (!reservationPresent) {
                logger.severe("[db] premium_username_reservations is missing; reservation lookups will fail closed. "
                        + "accounts/sessions remain available.");
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("unable to list database tables: " + JdbcExceptionFormatter.format(ex), ex);
        }
    }

    private void runTestQuery() {
        try (Connection connection = connection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT 1")) {
            if (!rs.next()) {
                throw new IllegalStateException("test query SELECT 1 returned no row");
            }
            logger.info("[db] test query succeeded SELECT 1=" + rs.getString(1));
        } catch (SQLException ex) {
            throw new IllegalStateException("test query failed: " + JdbcExceptionFormatter.format(ex), ex);
        }
    }

    private void applySqliteJournalBestEffort() {
        if (settings.type() != DatabaseSettings.Type.SQLITE) {
            return;
        }
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode = WAL");
            statement.execute("PRAGMA synchronous = NORMAL");
            statement.execute("PRAGMA busy_timeout = 5000");
            logger.info("[db] sqlite PRAGMA journal_mode/synchronous applied");
        } catch (SQLException ex) {
            logger.log(Level.WARNING, "[db] sqlite WAL pragma was not applied; continuing with the default journal. "
                    + JdbcExceptionFormatter.format(ex), ex);
        }
    }

    private void closeQuietly() {
        HikariDataSource ds = dataSource;
        dataSource = null;
        if (ds != null && !ds.isClosed()) {
            ds.close();
        }
    }

    private static boolean containsIgnoreCase(Set<String> names, String wanted) {
        for (String name : names) {
            if (name.equalsIgnoreCase(wanted)) {
                return true;
            }
        }
        return false;
    }

    private static String loaderName(ClassLoader loader) {
        return loader == null ? "bootstrap" : loader.getClass().getName();
    }
}
