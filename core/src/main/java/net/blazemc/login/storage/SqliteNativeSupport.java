package net.blazemc.login.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Prepares sqlite-jdbc so Paper's plugin classloader can extract and load the
 * native library. {@code /tmp} is often {@code noexec} on production hosts, and
 * another plugin can already have loaded {@code org.sqlite} natives.
 */
final class SqliteNativeSupport {

    private SqliteNativeSupport() {
    }

    static void prepare(Path dataFolder, ClassLoader loader, Logger logger) {
        Path nativesDir = dataFolder.resolve("natives");
        try {
            Files.createDirectories(nativesDir);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to create SQLite natives directory: " + nativesDir, ex);
        }
        String tmp = nativesDir.toAbsolutePath().normalize().toString();
        System.setProperty("org.sqlite.tmpdir", tmp);
        logger.info("[db] sqlite native tmpdir=" + tmp
                + " parentExists=" + Files.isDirectory(nativesDir)
                + " parentWritable=" + Files.isWritable(nativesDir));
        extractNativeLibrary(nativesDir, loader, logger);
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        try {
            Thread.currentThread().setContextClassLoader(loader);
            Class.forName("org.sqlite.JDBC", true, loader);
            try {
                Class<?> jdbcLoader = Class.forName("org.sqlite.SQLiteJDBCLoader", true, loader);
                Object initialized = jdbcLoader.getMethod("initialize").invoke(null);
                logger.info("[db] SQLiteJDBCLoader.initialize=" + initialized);
            } catch (Throwable ex) {
                logger.log(Level.WARNING, "[db] SQLiteJDBCLoader.initialize did not complete; Driver.connect will retry. "
                        + JdbcExceptionFormatter.format(ex), ex);
            }
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException("SQLite JDBC driver class org.sqlite.JDBC is not in the plugin JAR", ex);
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    private static void extractNativeLibrary(Path nativesDir, ClassLoader loader, Logger logger) {
        try {
            Class<?> osInfo = Class.forName("org.sqlite.util.OSInfo", true, loader);
            String folder = String.valueOf(osInfo.getMethod("getNativeLibFolderPathForCurrentOS").invoke(null));
            String mapped = System.mapLibraryName("sqlitejdbc");
            List<String> folders = new ArrayList<>();
            folders.add(folder);
            if (folder.startsWith("Linux/") && !folder.startsWith("Linux-Musl")) {
                folders.add("Linux-Musl/" + folder.substring("Linux/".length()));
            }
            List<String> names = new ArrayList<>();
            names.add(mapped);
            if (mapped.endsWith(".dylib")) {
                names.add(mapped.replace(".dylib", ".jnilib"));
            }
            for (String nativeFolder : folders) {
                for (String libName : names) {
                    if (copyNative(nativesDir, loader, nativeFolder, libName, logger)) {
                        System.setProperty("org.sqlite.lib.path", nativesDir.toAbsolutePath().normalize().toString());
                        System.setProperty("org.sqlite.lib.name", libName);
                        logger.info("[db] sqlite native extracted folder=" + nativeFolder
                                + " name=" + libName
                                + " path=" + nativesDir.resolve(libName).toAbsolutePath());
                        return;
                    }
                }
            }
            logger.warning("[db] sqlite native was not found in the plugin JAR for OS folder=" + folder
                    + " mapped=" + mapped + "; sqlite-jdbc will try its own extractor");
        } catch (Throwable ex) {
            logger.log(Level.WARNING, "[db] sqlite native extract skipped; sqlite-jdbc will try its own extractor. "
                    + JdbcExceptionFormatter.format(ex), ex);
        }
    }

    private static boolean copyNative(Path nativesDir, ClassLoader loader, String folder, String libName, Logger logger) {
        String resource = "org/sqlite/native/" + folder + "/" + libName;
        try (InputStream in = openResource(loader, resource)) {
            if (in == null) {
                return false;
            }
            Path dest = nativesDir.resolve(libName);
            Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
            return Files.isRegularFile(dest) && Files.size(dest) > 0;
        } catch (IOException ex) {
            logger.log(Level.WARNING, "[db] unable to copy sqlite native " + resource, ex);
            return false;
        }
    }

    private static InputStream openResource(ClassLoader loader, String resource) {
        InputStream in = loader.getResourceAsStream(resource);
        if (in != null) {
            return in;
        }
        return SqliteNativeSupport.class.getResourceAsStream("/" + resource);
    }
}
