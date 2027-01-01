package xyz.sirsnaryo.sirlogin.premium;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Whether a name belongs to a paid account, cached to stay under Mojang's rate limit. */
public final class Mojang {
    private record Known(boolean premium, long time) {
    }

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private static final Map<String, Known> CACHE = new ConcurrentHashMap<>();

    private Mojang() {
    }

    /** Blocking. Returns null if Mojang could not answer. */
    public static Boolean exists(String name) {
        if (!name.matches("[A-Za-z0-9_]{1,16}")) return false;
        String key = name.toLowerCase(Locale.ROOT);
        Known known = CACHE.get(key);
        if (known != null && System.currentTimeMillis() - known.time() < 600_000) return known.premium();
        try {
            HttpRequest request = HttpRequest
                    .newBuilder(URI.create("https://api.mojang.com/users/profiles/minecraft/" + name))
                    .timeout(Duration.ofSeconds(5)).build();
            int status = HTTP.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status != 200 && status != 404 && status != 204) return null;
            if (CACHE.size() > 10_000) CACHE.clear();
            CACHE.put(key, new Known(status == 200, System.currentTimeMillis()));
            return status == 200;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }
}
