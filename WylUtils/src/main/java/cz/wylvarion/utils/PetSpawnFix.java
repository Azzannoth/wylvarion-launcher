package cz.wylvarion.utils;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntitySpawnEvent;

/**
 * Pety a mounty z MCPets se nesmí blokovat ochranou pozemků.
 * Residence (flagy monsters/animals) nebo WorldGuard zruší spawn moba, MCPets ho pak
 * spawnuje pořád dokola a nakonec peta odvolá ("opakované problémy s teleportací").
 * Tady se zrušený spawn znovu povolí – ale jen když ho vyvolal přímo MCPets.
 */
public class PetSpawnFix implements Listener {

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSpawn(EntitySpawnEvent e) {
        if (!e.isCancelled()) return;
        if (!(e instanceof CreatureSpawnEvent ce)) return;
        if (ce.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM) return;
        for (StackTraceElement el : Thread.currentThread().getStackTrace()) {
            if (el.getClassName().startsWith("fr.nocsy.mcpets")) {
                e.setCancelled(false);
                return;
            }
        }
    }
}
