package xyz.sirsnaryo.sirlogin.listener;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.Bukkit;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import xyz.sirsnaryo.sirlogin.auth.AuthService;

final class PremiumProfiles {
    private PremiumProfiles() {
    }

    static void apply(AsyncPlayerPreLoginEvent event, AuthService.Premium proof, java.util.UUID id) {
        PlayerProfile profile = Bukkit.createProfile(id, event.getName());
        if (proof.textures() != null) {
            profile.setProperty(new ProfileProperty("textures", proof.textures(), proof.signature()));
        }
        event.setPlayerProfile(profile);
    }
}
