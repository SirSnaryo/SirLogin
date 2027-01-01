package xyz.sirsnaryo.sirlogin.bungee;

import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.event.PreLoginEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.event.EventHandler;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public final class SirLoginBungee extends Plugin implements Listener {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Override
    public void onEnable() {
        getProxy().getPluginManager().registerListener(this, this);
    }

    @Override
    public void onDisable() {
        getProxy().getPluginManager().unregisterListeners(this);
    }

    @EventHandler
    public void onPreLogin(PreLoginEvent event) {
        String name = event.getConnection().getName();
        if (event.isCancelled() || !name.matches("[A-Za-z0-9_]{1,16}")) return;
        event.registerIntent(this);
        getProxy().getScheduler().runAsync(this, () -> {
            try {
                int status = status(name);
                if (status == 200) {
                    event.getConnection().setOnlineMode(true);
                } else if (status == 404 || status == 204) {
                    event.getConnection().setOnlineMode(false);
                } else {
                    event.setCancelled(true);
                    event.setReason(new TextComponent("Mojang could not be reached. Try again."));
                }
            } finally {
                event.completeIntent(this);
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
