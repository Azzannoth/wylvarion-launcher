package cz.wylvarion.extras;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Spawnery s pevně daným mobem (z truhel). Mob se nastaví při položení – hráč si ho nevybírá. */
public class Spawners implements Listener {
    private final WylExtras pl;
    private final NamespacedKey key;
    static final Map<String, String> NAMES = new HashMap<>();
    static {
        NAMES.put("pig", "Prase"); NAMES.put("cow", "Kráva"); NAMES.put("sheep", "Ovce");
        NAMES.put("chicken", "Slepice"); NAMES.put("zombie", "Zombie"); NAMES.put("skeleton", "Kostlivec");
        NAMES.put("spider", "Pavouk"); NAMES.put("cave_spider", "Jeskynní pavouk"); NAMES.put("creeper", "Creeper");
        NAMES.put("slime", "Sliz"); NAMES.put("magma_cube", "Magma kostka"); NAMES.put("blaze", "Blaze");
        NAMES.put("iron_golem", "Železný golem"); NAMES.put("witch", "Čarodějnice"); NAMES.put("enderman", "Enderman");
        NAMES.put("zombified_piglin", "Zombie piglin"); NAMES.put("rabbit", "Králík"); NAMES.put("mooshroom", "Mooshroom");
        NAMES.put("squid", "Chobotnice"); NAMES.put("glow_squid", "Svítící chobotnice"); NAMES.put("husk", "Husk");
        NAMES.put("drowned", "Utopenec"); NAMES.put("stray", "Stray"); NAMES.put("wither_skeleton", "Wither kostlivec");
        NAMES.put("guardian", "Guardian"); NAMES.put("villager", "Vesničan"); NAMES.put("goat", "Koza");
    }

    public Spawners(WylExtras pl) {
        this.pl = pl;
        this.key = new NamespacedKey(pl, "spawner_mob");
    }

    public static EntityType parse(String s) {
        try {
            EntityType t = EntityType.valueOf(s.toUpperCase(Locale.ROOT));
            return t.isSpawnable() && t.isAlive() ? t : null;
        } catch (Exception e) { return null; }
    }

    public static String czName(EntityType t) {
        String id = t.name().toLowerCase(Locale.ROOT);
        return NAMES.getOrDefault(id, id.replace('_', ' '));
    }

    public ItemStack item(EntityType t, int amount) {
        ItemStack it = new ItemStack(Material.SPAWNER, Math.max(1, Math.min(64, amount)));
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text("Spawner – " + czName(t), TextColor.fromHexString("#ffd54a"))
                .decoration(TextDecoration.ITALIC, false).decoration(TextDecoration.BOLD, true));
        m.lore(List.of(
                Component.text("Mob: ", NamedTextColor.GRAY).append(Component.text(czName(t), NamedTextColor.WHITE)).decoration(TextDecoration.ITALIC, false),
                Component.text("Polož ho a hned začne spawnovat.", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false)));
        m.getPersistentDataContainer().set(key, PersistentDataType.STRING, t.name());
        it.setItemMeta(m);
        return it;
    }

    /** /wx spawner <hráč> <mob> [počet] – hráč musí být online (offline přes wx deliver). */
    public boolean give(String nick, String mob, int amount) {
        Player p = Bukkit.getPlayerExact(nick);
        EntityType t = parse(mob);
        if (p == null || t == null) return false;
        for (ItemStack left : p.getInventory().addItem(item(t, amount)).values())
            p.getWorld().dropItemNaturally(p.getLocation(), left);
        return true;
    }

    static int maxNearby = 16;

    public static boolean setBlock(Block b, EntityType t) {
        if (b == null || b.getType() != Material.SPAWNER) return false;
        BlockState st = b.getState();
        if (!(st instanceof CreatureSpawner cs)) return false;
        cs.setSpawnedType(t);
        if (cs.getMaxNearbyEntities() < maxNearby) cs.setMaxNearbyEntities(maxNearby);
        cs.update(true, false);
        return true;
    }

    /** Víc zvířat/mobů kolem spawneru, než se zastaví (vanilla 6). */
    void boost(org.bukkit.Chunk c) {
        for (BlockState st : c.getTileEntities()) {
            if (st instanceof CreatureSpawner cs && cs.getMaxNearbyEntities() < maxNearby) {
                cs.setMaxNearbyEntities(maxNearby);
                cs.update(true, false);
            }
        }
    }

    void boostLoaded() {
        maxNearby = Math.max(6, pl.getConfig().getInt("spawners.max-nearby", 16));
        for (org.bukkit.World w : Bukkit.getWorlds()) for (org.bukkit.Chunk c : w.getLoadedChunks()) boost(c);
    }

    @EventHandler
    public void onChunk(ChunkLoadEvent e) { boost(e.getChunk()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        ItemStack it = e.getItemInHand();
        if (it.getType() != Material.SPAWNER || !it.hasItemMeta()) return;
        String mob = it.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (mob == null) return;
        EntityType t = parse(mob);
        if (t == null) return;
        Block b = e.getBlockPlaced();
        Bukkit.getScheduler().runTask(pl, () -> setBlock(b, t));
    }
}
