package net.blazemc.login.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.YAMLException;

public final class YamlSupport {

    private YamlSupport() {
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> load(Path path) {
        if (!Files.exists(path)) {
            return new LinkedHashMap<>();
        }
        String name = path.getFileName() == null ? path.toString() : path.getFileName().toString();
        Path parent = path.getParent();
        if (parent != null && "lang".equals(parent.getFileName() == null ? "" : parent.getFileName().toString())) {
            name = "lang/" + name;
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return asMap(new Yaml().load(reader));
        } catch (YAMLException ex) {
            throw YamlSyntaxException.from(name, ex);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to read " + name, ex);
        }
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> loadResource(ClassLoader loader, String name) {
        try (InputStream in = loader.getResourceAsStream(name)) {
            if (in == null) {
                return new LinkedHashMap<>();
            }
            return asMap(new Yaml().load(in));
        } catch (YAMLException ex) {
            throw YamlSyntaxException.from(name, ex);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to read resource " + name, ex);
        }
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> loadString(String yaml, String sourceName) {
        try {
            return asMap(new Yaml().load(yaml == null ? "" : yaml));
        } catch (YAMLException ex) {
            throw YamlSyntaxException.from(sourceName == null ? "unknown.yml" : sourceName, ex);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object loaded) {
        if (loaded instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return new LinkedHashMap<>();
    }

    public static Object value(Map<String, Object> root, String path, Object fallback) {
        String[] parts = path.split("\\.");
        Object current = root;
        for (String part : parts) {
            if (!(current instanceof Map<?, ?> map)) {
                return fallback;
            }
            current = map.get(part);
            if (current == null) {
                return fallback;
            }
        }
        return current;
    }

    public static String string(Map<String, Object> root, String path, String fallback) {
        Object value = value(root, path, fallback);
        return value == null ? fallback : String.valueOf(value);
    }

    public static int integer(Map<String, Object> root, String path, int fallback) {
        Object value = value(root, path, fallback);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    public static double decimal(Map<String, Object> root, String path, double fallback) {
        Object value = value(root, path, fallback);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text) {
            try {
                return Double.parseDouble(text.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    public static boolean bool(Map<String, Object> root, String path, boolean fallback) {
        Object value = value(root, path, fallback);
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof String text) {
            return Boolean.parseBoolean(text.trim());
        }
        return fallback;
    }

    @SuppressWarnings("unchecked")
    public static List<String> stringList(Map<String, Object> root, String path, List<String> fallback) {
        Object value = value(root, path, fallback);
        if (value instanceof List<?> list) {
            List<String> out = new ArrayList<>();
            for (Object item : list) {
                if (item != null) {
                    out.add(String.valueOf(item));
                }
            }
            return List.copyOf(out);
        }
        return fallback;
    }
}
