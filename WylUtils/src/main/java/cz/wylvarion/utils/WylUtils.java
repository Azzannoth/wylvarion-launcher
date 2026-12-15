package cz.wylvarion.utils;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

/**
 * WylUtils – vlastní náhrada malých cizích pluginů:
 *  - CommandBlocker (místo EasyCommandBlocker): tab-complete podle skupin + blokované příkazy,
 *    čte stejný formát configu (při prvním startu převezme plugins/EasyCommandBlocker/config.yml – originál zůstane).
 *  - Motd (místo MiniMOTD): náhodné MOTD z plugins/WylUtils/motd.yml (při prvním startu převezme MiniMOTD/main.conf).
 *  - Frames (místo InvisibleItemFrames): /itf toggle|glow|mode a otevírání truhel za neviditelným rámečkem.
 * Stejná oprávnění jako původní pluginy (easycommandblocker.tab.<skupina>), takže LuckPerms se měnit nemusí.
 */
public class WylUtils extends JavaPlugin {
    private CommandBlocker blocker;
    private Motd motd;
    private Frames frames;

    @Override
    public void onEnable() {
        getDataFolder().mkdirs();
        blocker = new CommandBlocker(this);
        motd = new Motd(this);
        frames = new Frames(this);
        blocker.load();
        motd.load();
        frames.load();
        Bukkit.getPluginManager().registerEvents(blocker, this);
        Bukkit.getPluginManager().registerEvents(motd, this);
        Bukkit.getPluginManager().registerEvents(frames, this);
        Bukkit.getPluginManager().registerEvents(new PetSpawnFix(), this);
        // hráčům, kteří už jsou online, pošli nový seznam příkazů (tab)
        for (Player p : Bukkit.getOnlinePlayers()) p.updateCommands();
        getLogger().info("WylUtils zapnut: command blocker (" + blocker.summary() + "), MOTD (" + motd.count() + "), rámečky.");
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (cmd.getName().equalsIgnoreCase("itf")) return frames.command(s, a);
        if (a.length >= 1 && a[0].equalsIgnoreCase("reload")) {
            blocker.load(); motd.load(); frames.load();
            for (Player p : Bukkit.getOnlinePlayers()) p.updateCommands();
            s.sendMessage("§aWylUtils načten: " + blocker.summary() + ", MOTD " + motd.count());
            return true;
        }
        if (a.length >= 2 && a[0].equalsIgnoreCase("tabtest")) {
            Player t = Bukkit.getPlayerExact(a[1]);
            if (t == null) { s.sendMessage("§cHráč není online."); return true; }
            s.sendMessage("§7" + t.getName() + ": " + blocker.describe(t));
            return true;
        }
        s.sendMessage("§7/wylutils reload | tabtest <hráč>");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String alias, String[] a) {
        if (cmd.getName().equalsIgnoreCase("itf") && a.length == 1) return List.of("toggle", "glow", "mode");
        if (cmd.getName().equalsIgnoreCase("wylutils") && a.length == 1) return List.of("reload", "tabtest");
        return null;
    }
}
