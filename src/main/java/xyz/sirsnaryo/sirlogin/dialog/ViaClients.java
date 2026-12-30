package xyz.sirsnaryo.sirlogin.dialog;

import com.viaversion.viaversion.api.Via;

import java.util.UUID;

final class ViaClients {
    private ViaClients() {
    }

    static boolean atLeast(UUID id, int protocol) {
        return Via.getAPI().getPlayerProtocolVersion(id).getVersion() >= protocol;
    }
}
