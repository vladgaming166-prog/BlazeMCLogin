package net.blazemc.login.premium;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Looks up whether a username currently belongs to a Mojang/Microsoft profile.
 * A 200 means Premium (and includes the Mojang UUID). 204/404 means cracked.
 * Transport or HTTP errors are {@link ProfileStatus#UNAVAILABLE}.
 */
public final class MojangProfileClient implements MinecraftProfileLookup {

    private static final String ENDPOINT = "https://api.mojang.com/users/profiles/minecraft/";
    private static final Pattern ID_PATTERN = Pattern.compile("\"id\"\\s*:\\s*\"([0-9a-fA-F]{32})\"");
    private final int connectTimeoutMillis;
    private final int readTimeoutMillis;
    private final long cacheTtlMillis;
    private final ConcurrentHashMap<String, Cached> cache = new ConcurrentHashMap<>();

    public MojangProfileClient() {
        this(3_000, 3_000, 60_000);
    }

    public MojangProfileClient(int connectTimeoutMillis, int readTimeoutMillis, long cacheTtlMillis) {
        this.connectTimeoutMillis = connectTimeoutMillis;
        this.readTimeoutMillis = readTimeoutMillis;
        this.cacheTtlMillis = cacheTtlMillis;
    }

    @Override
    public LookupResult lookup(String username) {
        if (username == null || username.isBlank() || username.length() > 16 || !username.matches("[A-Za-z0-9_]+")) {
            return LookupResult.cracked();
        }
        String key = username.toLowerCase(Locale.ROOT);
        Cached cached = cache.get(key);
        long now = System.currentTimeMillis();
        if (cached != null && now - cached.at < cacheTtlMillis && cached.result.status() != ProfileStatus.UNAVAILABLE) {
            return cached.result;
        }
        LookupResult live = fetch(username);
        if (live.status() != ProfileStatus.UNAVAILABLE) {
            cache.put(key, new Cached(live, now));
            return live;
        }
        if (cached != null && cached.result.premium()) {
            return cached.result;
        }
        return LookupResult.unavailable();
    }

    LookupResult fetch(String username) {
        HttpURLConnection connection = null;
        try {
            String encoded = URLEncoder.encode(username, StandardCharsets.UTF_8);
            URI uri = URI.create(ENDPOINT + encoded);
            connection = (HttpURLConnection) uri.toURL().openConnection();
            connection.setConnectTimeout(connectTimeoutMillis);
            connection.setReadTimeout(readTimeoutMillis);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("User-Agent", "BlazeMCLogin/" + net.blazemc.login.PluginConstants.VERSION);
            connection.setRequestProperty("Accept", "application/json");
            int code = connection.getResponseCode();
            if (code == 200) {
                String body = readBody(connection);
                UUID uuid = extractUuid(body);
                return uuid == null ? LookupResult.unavailable() : LookupResult.premium(uuid);
            }
            if (code == 204 || code == 404) {
                return LookupResult.cracked();
            }
            return LookupResult.unavailable();
        } catch (IOException | RuntimeException ex) {
            return LookupResult.unavailable();
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    public void putCache(String username, LookupResult result) {
        cache.put(username.toLowerCase(Locale.ROOT), new Cached(result, System.currentTimeMillis()));
    }

    static UUID extractUuid(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        Matcher matcher = ID_PATTERN.matcher(body);
        if (!matcher.find()) {
            return PlayerIdentities.parseMojangHex(body);
        }
        return PlayerIdentities.parseMojangHex(matcher.group(1));
    }

    private static String readBody(HttpURLConnection connection) throws IOException {
        try (InputStream in = connection.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public record Cached(LookupResult result, long at) {
    }
}
