package xyz.sirsnaryo.sirlogin.velocity;

import com.velocitypowered.api.event.EventTask;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PreLoginEvent;
import net.kyori.adventure.text.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public final class SirLoginVelocity {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Subscribe
    public EventTask onPreLogin(PreLoginEvent event) {
        String name = event.getUsername();
        if (!name.matches("[A-Za-z0-9_]{1,16}") || !event.getResult().isAllowed()) return null;
        return EventTask.async(() -> {
            int status = status(name);
            if (status == 200) {
                event.setResult(PreLoginEvent.PreLoginComponentResult.forceOnlineMode());
            } else if (status == 404 || status == 204) {
                event.setResult(PreLoginEvent.PreLoginComponentResult.forceOfflineMode());
            } else {
                event.setResult(PreLoginEvent.PreLoginComponentResult.denied(
                        Component.text("Mojang could not be reached. Try again.")));
            }
        });
    }

    private record Known(int status, long time) {
    }

    private final java.util.Map<String, Known> known = new java.util.concurrent.ConcurrentHashMap<>();

    private int status(String name) {
        String key = name.toLowerCase(java.util.Locale.ROOT);
        Known cached = known.get(key);
        if (cached != null && System.currentTimeMillis() - cached.time() < 600_000) return cached.status();
        int status = fetch(name);
        if (status == 200 || status == 404 || status == 204) {
            if (known.size() > 10_000) known.clear();
            known.put(key, new Known(status, System.currentTimeMillis()));
        }
        return status;
    }

    private int fetch(String name) {
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.mojang.com/users/profiles/minecraft/" + name))
                .timeout(Duration.ofSeconds(5)).build();
        try {
            return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (IOException e) {
            return 0;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 0;
        }
    }
}
