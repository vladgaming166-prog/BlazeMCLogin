package net.blazemc.login.paper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import net.blazemc.login.PluginConstants;
import net.blazemc.login.auth.AuthService;
import net.blazemc.login.auth.PluginReadiness;
import net.blazemc.login.config.AuthLobbySettings;
import net.blazemc.login.config.AuthLobbyYaml;
import net.blazemc.login.config.ConfigLoader;
import net.blazemc.login.config.ConfigMigration;
import net.blazemc.login.config.ConfigValidator;
import net.blazemc.login.config.PluginSettings;
import net.blazemc.login.config.SecretYaml;
import net.blazemc.login.config.YamlKeyPatcher;
import net.blazemc.login.config.YamlSyntaxException;
import net.blazemc.login.ip.AccountLimitService;
import net.blazemc.login.ip.IpHasher;
import net.blazemc.login.message.MessageCatalog;
import net.blazemc.login.model.LanguageCode;
import net.blazemc.login.paper.command.AdminCommand;
import net.blazemc.login.paper.command.PlayerCommands;
import net.blazemc.login.paper.listener.FailClosedListener;
import net.blazemc.login.paper.listener.JoinQuitListener;
import net.blazemc.login.paper.listener.PreLoginListener;
import net.blazemc.login.paper.listener.PremiumMessageListener;
import net.blazemc.login.paper.listener.RestrictionListener;
import net.blazemc.login.paper.listener.SpawnLocationListener;
import net.blazemc.login.paper.lobby.AuthLobbyService;
import net.blazemc.login.paper.prompt.AuthPromptService;
import net.blazemc.login.premium.PremiumVerifier;
import net.blazemc.login.security.Argon2PasswordHasher;
import net.blazemc.login.security.PasswordPolicy;
import net.blazemc.login.security.SecureTokens;
import net.blazemc.login.session.SessionService;
import net.blazemc.login.storage.AccountRepository;
import net.blazemc.login.storage.BackupService;
import net.blazemc.login.storage.DatabaseManager;
import net.blazemc.login.storage.SessionRepository;
import net.blazemc.login.util.AsyncWorkers;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class BlazeMCLoginPlugin extends JavaPlugin {

    private PluginSettings settings;
    private MessageCatalog messages;
    private DatabaseManager database;
    private AuthService auth;
    private AsyncWorkers workers;
    private PremiumVerifier premiumVerifier;
    private byte[] premiumSecret;
    private IpHasher ipHasher;
    private BackupService backups;
    private AccountRepository accounts;
    private AuthLobbyService authLobby;
    private AuthPromptService prompts;
    private PlayerCommands playerCommands;
    private AdminCommand adminCommand;
    private volatile PluginReadiness readiness = new PluginReadiness();

    @Override
    public void onLoad() {
        try {
            Class<?> bootstrap = Class.forName("net.blazemc.login.paper.command.PaperBrigadierBootstrap");
            bootstrap.getMethod("install", BlazeMCLoginPlugin.class).invoke(null, this);
        } catch (ClassNotFoundException ignored) {
            // Paper 1.20.4 adapter does not ship the Brigadier lifecycle registrar.
        } catch (ReflectiveOperationException ex) {
            getLogger().warning("Unable to install Brigadier command tree: " + ex.getMessage());
        }
    }

    @Override
    public void onEnable() {
        this.readiness = new PluginReadiness();
        getServer().getPluginManager().registerEvents(new FailClosedListener(this), this);
        Throwable initFailure = null;
        try {
            getLogger().info("Core initialization started");
            saveDefaultConfigs();
            reloadRuntime(false);
            registerOptionalBridgeChannel();
            registerAuthListeners();
            this.playerCommands = new PlayerCommands(this);
            bindPlayerCommand("login", playerCommands);
            bindPlayerCommand("register", playerCommands);
            bindPlayerCommand("logout", playerCommands);
            bindPlayerCommand("changepassword", playerCommands);
            this.adminCommand = new AdminCommand(this);
            bind("bmlogin", adminCommand);
            try {
                getServer().getScheduler().runTaskTimer(this, this::tickTimeouts, 20L, 20L);
            } catch (RuntimeException ex) {
                getLogger().log(Level.WARNING, "Login timeout scheduler could not start; restrictions still apply", ex);
            }
            getLogger().info("BlazeMCLogin " + PluginConstants.VERSION + " build=" + PluginConstants.BUILD_ID
                    + " enabled language=" + (settings == null ? "?" : settings.language().code())
                    + " " + readiness.diagnostic()
                    + " channel=" + PluginConstants.CHANNEL_ID);
        } catch (RuntimeException | Error ex) {
            initFailure = ex;
            if (!readiness.mandatoryReady()) {
                if (readiness.status(PluginReadiness.Component.CORE) != PluginReadiness.Status.READY) {
                    readiness.markFailed(PluginReadiness.Component.CORE, ex.getMessage());
                } else if (readiness.status(PluginReadiness.Component.DATABASE) != PluginReadiness.Status.READY
                        && readiness.status(PluginReadiness.Component.DATABASE) != PluginReadiness.Status.FAILED) {
                    readiness.markFailed(PluginReadiness.Component.DATABASE, ex.getMessage());
                } else if (readiness.status(PluginReadiness.Component.AUTH) != PluginReadiness.Status.READY) {
                    readiness.markFailed(PluginReadiness.Component.AUTH, ex.getMessage());
                }
            }
            getLogger().log(Level.SEVERE, "Initialization failed component="
                    + (readiness.failedComponent() == null ? "unknown" : readiness.failedComponent())
                    + " " + readiness.diagnostic()
                    + " original=" + net.blazemc.login.storage.JdbcExceptionFormatter.format(ex), ex);
        } finally {
            readiness.finishInitialization();
            writeInitReport(initFailure);
            if (readiness.mandatoryReady()) {
                getLogger().info("Authentication READY");
            } else {
                getLogger().severe("Authentication NOT READY " + readiness.diagnostic()
                        + " reason=" + readiness.failClosedRejectReason()
                        + " cracked and premium connections will be rejected until DATABASE and AUTH are ready"
                        + " see plugins/BlazeMCLogin/last-init.log");
            }
        }
    }

    @Override
    public void onDisable() {
        if (readiness != null) {
            readiness.markShutdown();
        }
        getServer().getMessenger().unregisterIncomingPluginChannel(this);
        getServer().getMessenger().unregisterOutgoingPluginChannel(this);
        if (prompts != null) {
            prompts.shutdown();
        }
        getServer().getScheduler().cancelTasks(this);
        if (workers != null) {
            workers.close();
        }
        if (database != null) {
            database.close();
        }
    }

    public void reloadRuntime(boolean keepDatabase) {
        Path data = getDataFolder().toPath();
        ensureSecrets(data);
        ConfigLoader.Loaded loaded = new ConfigLoader().loadPrepared(data);
        this.settings = loaded.settings();
        for (String note : loaded.repairs()) {
            getLogger().warning("[config] " + note);
        }
        this.messages = new MessageCatalog();
        this.messages.load(data, settings.language(), getClass().getClassLoader());
        readiness.markReady(PluginReadiness.Component.CORE);
        getLogger().info("Database initialization started type=" + settings.database().type());
        try {
            if (!keepDatabase || database == null || !database.isOpen()) {
                if (database != null) {
                    database.close();
                }
                this.database = new DatabaseManager(settings.database(), data, getLogger());
                this.database.open();
            }
            if (database == null || !database.isOpen()) {
                throw new IllegalStateException("database is not open");
            }
            readiness.markReady(PluginReadiness.Component.DATABASE);
            getLogger().info("Database READY type=" + settings.database().type()
                    + (database.sqliteFile() == null ? "" : " file=" + database.sqliteFile().toAbsolutePath())
                    + " driver=" + database.loadedDriverClass());
        } catch (RuntimeException | Error ex) {
            readiness.markFailed(PluginReadiness.Component.DATABASE, ex.getMessage());
            readiness.markFailed(PluginReadiness.Component.AUTH, "database unavailable");
            getLogger().log(Level.SEVERE, "Database initialization failed original="
                    + net.blazemc.login.storage.JdbcExceptionFormatter.format(ex), ex);
            throw ex;
        }
        this.accounts = new AccountRepository(database);
        SessionRepository sessionRepository = new SessionRepository(database);
        this.ipHasher = new IpHasher(parseSecret(settings.security().ipHmacSecretHex(), "ip"));
        String sessionSecret = settings.security().premiumHmacSecretHex().isBlank()
                ? settings.security().ipHmacSecretHex()
                : settings.security().premiumHmacSecretHex();
        SessionService sessionService = new SessionService(sessionRepository, parseSecret(sessionSecret, "session"));
        Argon2PasswordHasher hasher = new Argon2PasswordHasher(
                settings.security().argonMemoryKib(),
                settings.security().argonIterations(),
                settings.security().argonParallelism()
        );
        AccountLimitService limits = new AccountLimitService(accounts, ipHasher);
        this.auth = new AuthService(
                accounts,
                hasher,
                new PasswordPolicy(settings.security()),
                limits,
                sessionService,
                settings,
                new net.blazemc.login.storage.PremiumReservationRepository(database)
        );
        readiness.markReady(PluginReadiness.Component.AUTH);
        this.premiumSecret = PremiumVerifier.parseSecret(settings.premium().sharedSecretHex());
        this.premiumVerifier = new PremiumVerifier(Math.max(15, settings.premium().maxMessageAgeSeconds()) * 2000L);
        this.backups = new BackupService(database);
        this.authLobby = new AuthLobbyService(this);
        if (workers != null) {
            workers.close();
        }
        this.workers = new AsyncWorkers(settings.general().asyncThreads());
        prompts().start();
        if (premiumSecret.length == 0) {
            readiness.markUnavailable(PluginReadiness.Component.PREMIUM_BRIDGE,
                    "HMAC shared secret is not configured");
            getLogger().warning("Premium Bridge UNAVAILABLE HMAC shared secret is not configured. "
                    + "Cracked login/register still works. Premium auto-login is disabled until the secret is set.");
        } else {
            readiness.markReady(PluginReadiness.Component.PREMIUM_BRIDGE);
            getLogger().info("Premium Bridge READY");
        }
        if (!settings.authLobby().authLobby().set() && !settings.authLobby().hasAuthWorld()) {
            getLogger().severe("Auth Lobby is not configured. Unauthenticated players will be frozen in place and will not be sent to the default lobby. Use /bml setauthlobby.");
        }
    }

    public boolean setLanguage(LanguageCode code) {
        Path config = getDataFolder().toPath().resolve("config.yml");
        try {
            String yaml = Files.readString(config, StandardCharsets.UTF_8);
            if (yaml.contains("language:")) {
                yaml = yaml.replaceAll("(?m)^language:.*$", "language: " + code.code());
            } else {
                yaml = "language: " + code.code() + "\n" + yaml;
            }
            Files.writeString(config, yaml, StandardCharsets.UTF_8);
            reloadRuntime(true);
            return true;
        } catch (IOException ex) {
            getLogger().log(Level.SEVERE, "Unable to write language setting", ex);
            return false;
        }
    }

    public PluginSettings settings() {
        return settings;
    }

    public MessageCatalog messages() {
        return messages;
    }

    public AuthService auth() {
        return auth;
    }

    public AsyncWorkers workers() {
        return workers;
    }

    public PremiumVerifier premiumVerifier() {
        return premiumVerifier;
    }

    public byte[] premiumSecret() {
        return premiumSecret;
    }

    public IpHasher ipHasher() {
        return ipHasher;
    }

    public BackupService backups() {
        return backups;
    }

    public DatabaseManager database() {
        return database;
    }

    public AccountRepository accounts() {
        return accounts;
    }

    public AuthLobbyService authLobby() {
        if (authLobby == null) {
            authLobby = new AuthLobbyService(this);
        }
        return authLobby;
    }

    public AuthPromptService prompts() {
        if (prompts == null) {
            prompts = new AuthPromptService(this);
        }
        return prompts;
    }

    public PlayerCommands playerCommands() {
        return playerCommands;
    }

    public AdminCommand adminCommand() {
        return adminCommand;
    }

    public boolean ready() {
        return readiness != null && readiness.mandatoryReady();
    }

    public PluginReadiness readiness() {
        return readiness;
    }

    private void registerOptionalBridgeChannel() {
        try {
            getServer().getMessenger().registerIncomingPluginChannel(this, PluginConstants.CHANNEL_ID, new PremiumMessageListener(this));
            getServer().getMessenger().registerOutgoingPluginChannel(this, PluginConstants.CHANNEL_ID);
        } catch (RuntimeException | Error ex) {
            readiness.markUnavailable(PluginReadiness.Component.PREMIUM_BRIDGE, ex.getMessage());
            getLogger().log(Level.WARNING, "Premium Bridge UNAVAILABLE plugin channel could not be registered. "
                    + "Cracked login/register still works.", ex);
        }
    }

    private void registerAuthListeners() {
        getServer().getPluginManager().registerEvents(new PreLoginListener(this), this);
        getServer().getPluginManager().registerEvents(new JoinQuitListener(this), this);
        getServer().getPluginManager().registerEvents(new RestrictionListener(this), this);
        try {
            getServer().getPluginManager().registerEvents(new SpawnLocationListener(this), this);
        } catch (RuntimeException | Error ex) {
            getLogger().log(Level.WARNING, "Legacy PlayerSpawnLocationEvent listener was not registered. "
                    + "Authentication still continues.", ex);
        }
        try {
            Class<?> asyncSpawn = Class.forName("net.blazemc.login.paper.listener.AsyncSpawnLocationListener");
            Object listener = asyncSpawn.getConstructor(BlazeMCLoginPlugin.class).newInstance(this);
            if (listener instanceof org.bukkit.event.Listener eventListener) {
                getServer().getPluginManager().registerEvents(eventListener, this);
                getLogger().info("Registered AsyncPlayerSpawnLocationEvent listener for Paper 26 spawn.");
            }
        } catch (ClassNotFoundException ignored) {
            getLogger().info("Using PlayerSpawnLocationEvent (legacy Paper spawn).");
        } catch (ReflectiveOperationException | RuntimeException | Error ex) {
            getLogger().log(Level.WARNING, "Async spawn listener was not registered. Authentication still continues.", ex);
        }
    }

    public void kickReservedImpersonators(String username, UUID owner) {
        if (username == null || owner == null) {
            return;
        }
        for (org.bukkit.entity.Player online : List.copyOf(getServer().getOnlinePlayers())) {
            if (online.getName().equalsIgnoreCase(username) && !online.getUniqueId().equals(owner)) {
                getLogger().info("[auth] kicking reserved-username impersonator name=" + online.getName()
                        + " paperUuid=" + online.getUniqueId() + " owner=" + owner);
                online.kick(net.blazemc.login.message.ColorParser.parse(PluginConstants.PREMIUM_USERNAME_KICK));
            }
        }
    }

    public void debug(String message) {
        if (settings != null && settings.general().debug()) {
            getLogger().info("[debug] " + message);
        }
    }

    public boolean savePremiumFlags(boolean autoLogin, boolean authLobbyFirst) {
        Path config = getDataFolder().toPath().resolve("config.yml");
        try {
            YamlKeyPatcher.upsertSectionBoolean(config, "premium", "auto-login", autoLogin);
            YamlKeyPatcher.upsertSectionBoolean(config, "premium", "auth-lobby-first", authLobbyFirst);
            settings.setPremium(settings.premium().withAutoLoginEnabled(autoLogin).withAuthLobbyFirst(authLobbyFirst));
            return true;
        } catch (IOException ex) {
            getLogger().log(Level.SEVERE, "Unable to write premium flags to config.yml", ex);
            return false;
        }
    }

    public boolean saveAuthLobby(AuthLobbySettings lobby) {
        try {
            AuthLobbyYaml.save(getDataFolder().toPath(), lobby);
            settings.setAuthLobby(lobby);
            return true;
        } catch (IOException ex) {
            getLogger().log(Level.SEVERE, "Unable to write auth-lobby.yml", ex);
            return false;
        }
    }

    private void bindPlayerCommand(String name, PlayerCommands executor) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().severe("Command not defined in plugin.yml: " + name);
            return;
        }
        command.setPermission(null);
        command.setPermissionMessage("");
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    private void bind(String name, Object executor) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().severe("Command not defined in plugin.yml: " + name);
            return;
        }
        if (executor instanceof org.bukkit.command.CommandExecutor commandExecutor) {
            command.setExecutor(commandExecutor);
        }
        if (executor instanceof org.bukkit.command.TabCompleter tabCompleter) {
            command.setTabCompleter(tabCompleter);
        }
    }

    private void tickTimeouts() {
        if (settings == null || auth == null || messages == null) {
            return;
        }
        int timeout = settings.security().loginTimeoutSeconds();
        long now = System.currentTimeMillis();
        for (org.bukkit.entity.Player player : List.copyOf(getServer().getOnlinePlayers())) {
            var pending = auth.pending(player.getUniqueId());
            if (pending != null && pending.timedOut(now, timeout)) {
                player.kick(messages.component("kick.timeout", Map.of()));
            }
        }
    }

    private void writeInitReport(Throwable initFailure) {
        try {
            Path file = getDataFolder().toPath().resolve("last-init.log");
            StringBuilder report = new StringBuilder();
            report.append("BlazeMCLogin init report\n");
            report.append("version=").append(PluginConstants.VERSION)
                    .append(" build=").append(PluginConstants.BUILD_ID).append('\n');
            report.append("java=").append(System.getProperty("java.version"))
                    .append(" javaHome=").append(System.getProperty("java.home")).append('\n');
            report.append("os=").append(System.getProperty("os.name"))
                    .append(" ").append(System.getProperty("os.arch")).append('\n');
            report.append("dataFolder=").append(getDataFolder().getAbsolutePath()).append('\n');
            report.append("readiness=").append(readiness == null ? "null" : readiness.diagnostic()).append('\n');
            report.append("rejectReason=").append(readiness == null ? "null" : readiness.failClosedRejectReason()).append('\n');
            if (settings != null) {
                report.append("databaseType=").append(settings.database().type()).append('\n');
                report.append("sqliteFileConfig=").append(settings.database().sqliteFile()).append('\n');
                report.append("mysqlHost=").append(settings.database().mysqlHost())
                        .append(" port=").append(settings.database().mysqlPort())
                        .append(" database=").append(settings.database().mysqlDatabase())
                        .append(" ssl=").append(settings.database().mysqlSsl())
                        .append(" username=").append(settings.database().mysqlUsername())
                        .append(" password=(redacted)\n");
            } else {
                report.append("settings=null\n");
            }
            if (database != null) {
                report.append("databaseOpen=").append(database.isOpen()).append('\n');
                report.append("loadedDriver=").append(database.loadedDriverClass()).append('\n');
                if (database.sqliteFile() != null) {
                    Path sqlite = database.sqliteFile();
                    report.append("sqlitePath=").append(sqlite.toAbsolutePath()).append('\n');
                    report.append("sqliteExists=").append(Files.isRegularFile(sqlite)).append('\n');
                    report.append("sqliteWritable=").append(Files.isRegularFile(sqlite) && Files.isWritable(sqlite)).append('\n');
                    Path parent = sqlite.getParent();
                    report.append("sqliteParentExists=").append(parent != null && Files.isDirectory(parent)).append('\n');
                }
            } else {
                report.append("database=null\n");
            }
            report.append("auth=").append(auth == null ? "null" : "present").append('\n');
            report.append("premiumBridge=").append(readiness == null ? "null"
                    : readiness.status(PluginReadiness.Component.PREMIUM_BRIDGE)).append('\n');
            if (initFailure != null) {
                report.append("initFailure=").append(net.blazemc.login.storage.JdbcExceptionFormatter.format(initFailure)).append('\n');
            }
            Files.writeString(file, report.toString(), StandardCharsets.UTF_8);
            getLogger().info("[auth] wrote " + file.toAbsolutePath());
        } catch (IOException ex) {
            getLogger().log(Level.WARNING, "Unable to write last-init.log", ex);
        }
    }

    private void saveDefaultConfigs() {
        getDataFolder().mkdirs();
        Path data = getDataFolder().toPath();
        copyIfMissing("config.yml");
        copyIfMissing("messages.yml");
        copyIfMissing("security.yml");
        copyIfMissing("database.yml");
        copyIfMissing("premium.yml");
        copyIfMissing("sessions.yml");
        copyIfMissing("account-limits.yml");
        copyIfMissing("login-spawn.yml");
        copyIfMissing("login-restrictions.yml");
        copyIfMissing("auth-lobby.yml");
        try {
            Files.createDirectories(data.resolve("lang"));
            Files.createDirectories(data.resolve("backups"));
            Files.createDirectories(data.resolve("database"));
            for (LanguageCode code : LanguageCode.values()) {
                Path dest = data.resolve("lang").resolve(code.resourceFile());
                if (!Files.exists(dest)) {
                    try (InputStream in = getResource("lang/" + code.resourceFile())) {
                        if (in != null) {
                            Files.copy(in, dest);
                        }
                    }
                }
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to create plugin directories", ex);
        }
        try {
            List<String> repairs = ConfigValidator.repairAndValidate(data);
            for (String note : repairs) {
                getLogger().warning("[config] " + note);
            }
            if (ConfigMigration.migrateConfigYml(data)) {
                getLogger().info("Added new config.yml settings without changing existing values.");
                ConfigValidator.validate(data);
            }
        } catch (YamlSyntaxException ex) {
            throw ex;
        } catch (IOException ex) {
            getLogger().log(Level.WARNING, "Unable to migrate config.yml", ex);
        }
    }

    private void copyIfMissing(String name) {
        Path dest = getDataFolder().toPath().resolve(name);
        if (Files.exists(dest)) {
            return;
        }
        saveResource(name, false);
    }

    private void ensureSecrets(Path data) {
        fillSecrets(data.resolve("security.yml"), "ip-hmac:", "session-hmac:");
        fillSecrets(data.resolve("premium.yml"), "shared-secret:");
    }

    private void fillSecrets(Path file, String... keys) {
        try {
            if (!Files.exists(file)) {
                return;
            }
            String yaml = Files.readString(file, StandardCharsets.UTF_8);
            String filled = yaml;
            for (String key : keys) {
                filled = SecretYaml.fill(filled, key, SecureTokens::randomSecret);
            }
            if (!filled.equals(yaml)) {
                Files.writeString(file, filled, StandardCharsets.UTF_8);
                getLogger().info("Generated a new secret in " + file.getFileName() + ". Copy premium shared-secret to the Velocity bridge. The value is not logged.");
            }
        } catch (IOException ex) {
            getLogger().log(Level.WARNING, "Unable to persist generated secrets in " + file.getFileName(), ex);
        }
    }

    private static byte[] parseSecret(String hex, String name) {
        if (hex == null || hex.isBlank() || "CHANGE_ME".equalsIgnoreCase(hex)) {
            return SecureTokens.randomBytes(32);
        }
        try {
            String value = hex.trim().toLowerCase(Locale.ROOT);
            if ((value.length() & 1) == 0 && value.matches("[0-9a-f]+")) {
                return HexFormat.of().parseHex(value);
            }
        } catch (RuntimeException ignored) {
            // fall through
        }
        return hex.getBytes(StandardCharsets.UTF_8);
    }
}
