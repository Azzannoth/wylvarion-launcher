package cz.wylvarion.utils;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.io.File;
import java.lang.reflect.Method;
import java.util.*;

/**
 * Neviditelné rámečky (místo InvisibleItemFrames):
 *  /itf toggle – rámeček, na který koukáš, zneviditelní / zviditelní
 *  /itf glow   – zapne / vypne zvýraznění rámečku
 *  /itf mode   – režim „klikni na rámeček = přepni viditelnost“ (znovu /itf mode = vypnout)
 *  Pravý klik na NEVIDITELNÝ rámeček (bez shiftu) otevře truhlu/sud za ním.
 * Ochrana: v cizí residenci (bez práva build / container) ani ve světech ze seznamu protected-worlds to nejde.
 */
public class Frames implements Listener {
    private final WylUtils pl;
    private final Set<UUID> mode = new HashSet<>();
    private boolean passthrough = true;
    private final Set<String> protectedWorlds = new HashSet<>();
    private final Set<Material> blacklist = EnumSet.noneOf(Material.class);

    public Frames(WylUtils pl) { this.pl = pl; }

    public void load() {
        File f = new File(pl.getDataFolder(), "frames.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        if (!f.exists()) {
            // převzít nastavení z InvisibleItemFrames, pokud existuje
            File old = new File(pl.getDataFolder().getParentFile(), "InvisibleItemFrames/config.yml");
            YamlConfiguration o = YamlConfiguration.loadConfiguration(old);
            y.set("container-passthrough", o.getBoolean("Container Passthrough.Enabled", true));
            y.set("passthrough-blacklist", o.getStringList("Container Passthrough.Blacklist"));
            y.set("protected-worlds", List.of("worlds_spawn", "server_spawn"));
            try { y.save(f); } catch (Exception ignored) { }
        }
        passthrough = y.getBoolean("container-passthrough", true);
        protectedWorlds.clear();
        for (String w : y.getStringList("protected-worlds")) protectedWorlds.add(w.toLowerCase(Locale.ROOT));
        blacklist.clear();
        for (String m : y.getStringList("passthrough-blacklist")) { Material mat = Material.matchMaterial(m); if (mat != null) blacklist.add(mat); }
    }

    public boolean command(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) { s.sendMessage("Jen ve hře."); return true; }
        if (!p.hasPermission("wylutils.frames.use")) { p.sendMessage(Text.legacy("&cNa tohle nemáš oprávnění.")); return true; }
        String sub = a.length > 0 ? a[0].toLowerCase(Locale.ROOT) : "toggle";
        if (sub.equals("mode")) {
            boolean on = mode.add(p.getUniqueId());
            if (!on) mode.remove(p.getUniqueId());
            p.sendMessage(Text.legacy(on ? "&a✔ Režim rámečků zapnut – &fklikni na rámeček&a a přepneš jeho viditelnost. &7(/itf mode = vypnout)"
                    : "&e✖ Režim rámečků vypnut."));
            return true;
        }
        ItemFrame f = target(p);
        if (f == null) { p.sendMessage(Text.legacy("&cNekoukáš na rámeček.")); return true; }
        if (!canEdit(p, f.getLocation(), "build")) { p.sendMessage(Text.legacy("&cTenhle rámeček měnit nemůžeš.")); return true; }
        if (sub.equals("glow")) {
            f.setGlowing(!f.isGlowing());
            p.sendMessage(Text.legacy("&aZvýraznění rámečku: " + (f.isGlowing() ? "&2&lZAPNUTO" : "&c&lVYPNUTO")));
        } else {
            toggle(p, f);
        }
        return true;
    }

    private void toggle(Player p, ItemFrame f) {
        f.setVisible(!f.isVisible());
        p.sendMessage(Text.legacy("&aRámeček je teď " + (f.isVisible() ? "&f&lviditelný" : "&b&lneviditelný") + "&a."));
    }

    private static ItemFrame target(Player p) {
        Entity e = p.getTargetEntity(5);
        return e instanceof ItemFrame f ? f : null;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onClick(PlayerInteractEntityEvent e) {
        if (!(e.getRightClicked() instanceof ItemFrame f) || e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        if (mode.contains(p.getUniqueId())) {
            e.setCancelled(true);
            if (!canEdit(p, f.getLocation(), "build")) { p.sendMessage(Text.legacy("&cTenhle rámeček měnit nemůžeš.")); return; }
            toggle(p, f);
            return;
        }
        if (!passthrough || f.isVisible() || p.isSneaking() || !p.hasPermission("wylutils.frames.use")) return;
        Block behind = f.getLocation().getBlock().getRelative(f.getAttachedFace());
        if (blacklist.contains(behind.getType())) return;
        BlockState st = behind.getState(false);
        if (!(st instanceof Container c)) return;
        if (!canEdit(p, behind.getLocation(), "container")) return; // cizí truhla – nech vanilla chování (otočení itemu)
        e.setCancelled(true);
        p.openInventory(c.getInventory());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { mode.remove(e.getPlayer().getUniqueId()); }

    /** Smí hráč na tomhle místě měnit rámeček / otevírat truhlu? (Residence flag build / container, chráněné světy) */
    private boolean canEdit(Player p, Location loc, String flag) {
        if (p.hasPermission("wylutils.frames.bypass")) return true;
        if (loc.getWorld() != null && protectedWorlds.contains(loc.getWorld().getName().toLowerCase(Locale.ROOT))) return false;
        Boolean r = residence(p, loc, flag);
        return r == null || r;
    }

    private Method getInstance, getResMgr, getByLoc, getPerms, playerHas;
    private Class<?> flagsClass;
    private boolean resInit, resOk;

    /** null = Residence není / nejde zjistit (mimo residenci = povoleno). */
    private Boolean residence(Player p, Location loc, String flag) {
        try {
            if (!resInit) {
                resInit = true;
                if (pl.getServer().getPluginManager().getPlugin("Residence") == null) return null;
                ClassLoader cl = pl.getServer().getPluginManager().getPlugin("Residence").getClass().getClassLoader();
                Class<?> res = cl.loadClass("com.bekvon.bukkit.residence.Residence");
                getInstance = res.getMethod("getInstance");
                Object inst = getInstance.invoke(null);
                getResMgr = inst.getClass().getMethod("getResidenceManager");
                Object mgr = getResMgr.invoke(inst);
                getByLoc = mgr.getClass().getMethod("getByLoc", Location.class);
                Class<?> claimed = cl.loadClass("com.bekvon.bukkit.residence.protection.ClaimedResidence");
                getPerms = claimed.getMethod("getPermissions");
                flagsClass = cl.loadClass("com.bekvon.bukkit.residence.containers.Flags");
                Class<?> perms = cl.loadClass("com.bekvon.bukkit.residence.protection.ResidencePermissions");
                playerHas = perms.getMethod("playerHas", Player.class, flagsClass, boolean.class);
                resOk = true;
            }
            if (!resOk) return null;
            Object mgr = getResMgr.invoke(getInstance.invoke(null));
            Object claimed = getByLoc.invoke(mgr, loc);
            if (claimed == null) return null;
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object fl = Enum.valueOf((Class<Enum>) flagsClass, flag);
            return (Boolean) playerHas.invoke(getPerms.invoke(claimed), p, fl, false);
        } catch (Throwable t) {
            if (!resOk) return null;
            return false; // když ověření selže uvnitř residence, radši nepovolit
        }
    }
}
