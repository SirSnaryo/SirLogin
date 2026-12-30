package xyz.sirsnaryo.sirlogin.security;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWindowItems;
import org.bukkit.entity.Player;

import java.util.Collections;
import java.util.function.Predicate;

public final class InventoryHider implements PacketListener {
    private final Predicate<Player> locked;
    private final PacketListenerCommon registration;

    public InventoryHider(Predicate<Player> locked) {
        this.locked = locked;
        this.registration = PacketEvents.getAPI().getEventManager()
                .registerListener(this, PacketListenerPriority.NORMAL);
    }

    public void clear(Player player) {
        PacketEvents.getAPI().getPlayerManager().sendPacketSilently(player, new WrapperPlayServerWindowItems(
                0, 0, Collections.nCopies(46, ItemStack.EMPTY), ItemStack.EMPTY));
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        var type = event.getPacketType();
        if (type != PacketType.Play.Server.WINDOW_ITEMS && type != PacketType.Play.Server.SET_SLOT
                && type != PacketType.Play.Server.SET_PLAYER_INVENTORY) return;
        if (event.getPlayer() instanceof Player player && locked.test(player)) event.setCancelled(true);
    }

    public void stop() {
        PacketEvents.getAPI().getEventManager().unregisterListener(registration);
    }
}
