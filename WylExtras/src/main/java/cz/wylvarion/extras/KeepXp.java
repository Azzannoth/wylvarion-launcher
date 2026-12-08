package cz.wylvarion.extras;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

/** KeepXP pro VIP (Celestial a výš): s oprávněním wylextras.keepxp se po smrti neztrácí levely. */
public class KeepXp implements Listener {
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        if (!p.hasPermission("wylextras.keepxp")) return;
        e.setKeepLevel(true);
        e.setDroppedExp(0);
    }
}
