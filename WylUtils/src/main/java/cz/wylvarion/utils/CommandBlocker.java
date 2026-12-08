package cz.wylvarion.utils;

import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;

/**
 * Tab-complete podle skupin a blokované příkazy – stejný config jako EasyCommandBlocker.
 * tab.<skupina>: priority, extends, commands – hráč s easycommandblocker.tab.<skupina> vidí v tabu jen tyhle příkazy.
 * commands: blokované příkazy (use_commands_as_whitelist: true = jen tyhle povolené).
 */
public class CommandBlocker implements Listener {
    private final WylUtils pl;
    private record Group(String name, int priority, Set<String> cmds) {}
    private final List<Group> groups = new ArrayList<>();
    private Group def;
    private final Set<String> blocked = new HashSet<>();
    private boolean whitelist, blockColon;
    private List<String> actions = List.of();
    private final Map<String, List<String>> customActions = new HashMap<>();

    public CommandBlocker(WylUtils pl) { this.pl = pl; }

    public void load() {
        File f = new File(pl.getDataFolder(), "commandblocker.yml");
        if (!f.exists()) {
            File ecb = new File(pl.getDataFolder().getParentFile(), "EasyCommandBlocker/config.yml");
            try {
                if (ecb.exists()) Files.copy(ecb.toPath(), f.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
                else pl.saveResource("commandblocker.yml", false);
                pl.getLogger().info("commandblocker.yml převzat z " + (ecb.exists() ? "EasyCommandBlocker/config.yml (originál zůstal)" : "výchozího configu"));
            } catch (Exception e) { pl.getLogger().warning("Nepodařilo se převzít config EasyCommandBlockeru: " + e.getMessage()); }
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        groups.clear(); blocked.clear(); customActions.clear();
        ConfigurationSection tab = y.getConfigurationSection("tab");
        if (tab != null) for (String g : tab.getKeys(false))
            groups.add(new Group(g, tab.getInt(g + ".priority", 0), resolve(tab, g, new HashSet<>())));
        groups.sort(Comparator.comparingInt(Group::priority).reversed());
        def = groups.stream().filter(g -> g.name.equalsIgnoreCase("default")).findFirst().orElse(null);
        for (String c : y.getStringList("commands")) blocked.add(norm(c));
        whitelist = y.getBoolean("use_commands_as_whitelist", false);
        blockColon = y.getBoolean("block_colon_commands", false);
        actions = y.getStringList("blocked_command_default_actions");
        ConfigurationSection ca = y.getConfigurationSection("custom_commands_actions");
        if (ca != null) for (String k : ca.getKeys(false)) {
            List<String> act = ca.getStringList(k + ".actions");
            for (String c : ca.getStringList(k + ".commands")) customActions.put(norm(c), act);
        }
    }

    private static Set<String> resolve(ConfigurationSection tab, String g, Set<String> seen) {
        Set<String> r = new HashSet<>();
        if (!seen.add(g.toLowerCase(Locale.ROOT))) return r;
        for (String c : tab.getStringList(g + ".commands")) {
            String root = c.trim().toLowerCase(Locale.ROOT);
            if (root.startsWith("/")) root = root.substring(1);
            root = root.split(" ")[0];
            if (!root.isEmpty()) r.add(root);
        }
        String ext = tab.getString(g + ".extends");
        if (ext != null && !ext.isBlank()) r.addAll(resolve(tab, ext.trim(), seen));
        return r;
    }

    private static String norm(String c) {
        String s = c.trim().toLowerCase(Locale.ROOT);
        return s.startsWith("/") ? s.substring(1) : s;
    }

    private static boolean bypassTab(Player p) {
        return p.isOp() || p.hasPermission("easycommandblocker.bypass.tab") || p.hasPermission("easycommandblocker.bypass") || p.hasPermission("wylutils.bypass");
    }

    private static boolean bypassCommands(Player p) {
        return p.isOp() || p.hasPermission("easycommandblocker.bypass.commands") || p.hasPermission("easycommandblocker.bypass") || p.hasPermission("wylutils.bypass");
    }

    private Group groupOf(Player p) {
        for (Group g : groups) {
            if (g == def) continue;
            if (p.hasPermission("easycommandblocker.tab." + g.name)) return g;
        }
        return def;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSend(PlayerCommandSendEvent e) {
        Player p = e.getPlayer();
        if (bypassTab(p)) return;
        Group g = groupOf(p);
        if (g == null) return;
        Set<String> allowed = g.cmds;
        e.getCommands().removeIf(c -> !allowed.contains(c.toLowerCase(Locale.ROOT)));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (bypassCommands(p)) return;
        String msg = e.getMessage().length() > 1 ? e.getMessage().substring(1) : "";
        String lower = msg.toLowerCase(Locale.ROOT).trim();
        String root = lower.split(" ")[0];
        boolean listed = blocked.contains(root) || blocked.contains(lower) || blockedPrefix(lower);
        boolean block = whitelist ? !listed : listed;
        if (!block && blockColon && root.contains(":")) block = true;
        if (!block) return;
        e.setCancelled(true);
        List<String> act = customActions.getOrDefault(root, customActions.getOrDefault(lower, actions));
        run(p, act);
    }

    /** "/cmi echest" v seznamu blokuje i "/cmi echest něco". */
    private boolean blockedPrefix(String lower) {
        for (String b : blocked) if (b.contains(" ") && (lower.equals(b) || lower.startsWith(b + " "))) return true;
        return false;
    }

    private void run(Player p, List<String> act) {
        for (String a : act) {
            int i = a.indexOf(':');
            if (i < 0) continue;
            String type = a.substring(0, i).trim().toLowerCase(Locale.ROOT), val = a.substring(i + 1).trim();
            try {
                switch (type) {
                    case "message" -> p.sendMessage(Text.legacy(val.replace("%player%", p.getName())));
                    case "playsound" -> {
                        String[] s = val.split(";");
                        Sound snd = null;
                        try { snd = (Sound) Sound.class.getField(s[0].trim().toUpperCase(Locale.ROOT)).get(null); } catch (Exception ignored) { }
                        if (snd == null) snd = org.bukkit.Registry.SOUNDS.get(org.bukkit.NamespacedKey.minecraft(s[0].trim().toLowerCase(Locale.ROOT)));
                        if (snd != null) p.playSound(p.getLocation(), snd, s.length > 1 ? Float.parseFloat(s[1]) : 1f, s.length > 2 ? Float.parseFloat(s[2]) : 1f);
                    }
                    case "title" -> {
                        String[] s = val.split(";", 5);
                        if (s.length >= 5) p.showTitle(net.kyori.adventure.title.Title.title(Text.legacy(s[3]), Text.legacy(s[4]),
                                net.kyori.adventure.title.Title.Times.times(java.time.Duration.ofMillis(Integer.parseInt(s[0]) * 50L),
                                        java.time.Duration.ofMillis(Integer.parseInt(s[1]) * 50L), java.time.Duration.ofMillis(Integer.parseInt(s[2]) * 50L))));
                    }
                    case "console_command" -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), val.replace("%player%", p.getName()));
                    case "kick" -> p.kick(Text.legacy(val));
                    default -> { }
                }
            } catch (Exception ignored) { }
        }
    }

    public String summary() { return groups.size() + " skupin tabu, " + blocked.size() + " blokovaných příkazů"; }

    public String describe(Player p) {
        if (bypassTab(p)) return "obchází tab filtr (vidí vše)";
        Group g = groupOf(p);
        return "skupina tabu " + (g == null ? "-" : g.name + " (" + g.cmds.size() + " příkazů)") + (bypassCommands(p) ? ", obchází blokované příkazy" : "");
    }
}
