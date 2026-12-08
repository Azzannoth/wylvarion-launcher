package cz.wylvarion.extras;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * /wx cmdaudit – projde všechny příkazy na serveru a pro skupiny LuckPerms zjistí,
 * kdo je smí použít, a porovná to s tab-completem v EasyCommandBlockeru.
 * Výsledek: plugins/WylExtras/cmd-audit.txt (nic nemění).
 */
public class CmdAudit {
    private final WylExtras pl;
    public CmdAudit(WylExtras pl) { this.pl = pl; }

    private Object lp; private Method getGroup, getCached, getPermData, check, asBoolean; private Object qo;

    private boolean initLp() {
        try {
            Plugin lpPl = Bukkit.getPluginManager().getPlugin("LuckPerms");
            if (lpPl == null) return false;
            ClassLoader cl = lpPl.getClass().getClassLoader();
            Class<?> lpC = cl.loadClass("net.luckperms.api.LuckPerms");
            lp = Bukkit.getServicesManager().load(lpC);
            Object gm = lpC.getMethod("getGroupManager").invoke(lp);
            Class<?> gmC = cl.loadClass("net.luckperms.api.model.group.GroupManager");
            getGroup = gmC.getMethod("getGroup", String.class);
            lp = gm;
            Class<?> grC = cl.loadClass("net.luckperms.api.model.group.Group");
            getCached = grC.getMethod("getCachedData");
            Class<?> cdC = cl.loadClass("net.luckperms.api.cacheddata.CachedDataManager");
            Class<?> qoC = cl.loadClass("net.luckperms.api.query.QueryOptions");
            qo = qoC.getMethod("nonContextual").invoke(null);
            getPermData = cdC.getMethod("getPermissionData", qoC);
            Class<?> pdC = cl.loadClass("net.luckperms.api.cacheddata.CachedPermissionData");
            check = pdC.getMethod("checkPermission", String.class);
            Class<?> triC = cl.loadClass("net.luckperms.api.util.Tristate");
            asBoolean = triC.getMethod("asBoolean");
            return true;
        } catch (Exception e) { pl.getLogger().warning("cmdaudit: LuckPerms API: " + e); return false; }
    }

    private Boolean has(String group, String perm) {
        try {
            Object g = getGroup.invoke(lp, group);
            if (g == null) return null;
            Object pd = getPermData.invoke(getCached.invoke(g), qo);
            Object tri = check.invoke(pd, perm);
            if (!"UNDEFINED".equals(String.valueOf(tri))) return (Boolean) asBoolean.invoke(tri);
            // nenastaveno v LuckPerms → platí výchozí hodnota oprávnění z pluginu (default: true / not op)
            org.bukkit.permissions.Permission bp = Bukkit.getPluginManager().getPermission(perm);
            if (bp == null) return false;
            var d = bp.getDefault();
            return d == org.bukkit.permissions.PermissionDefault.TRUE || d == org.bukkit.permissions.PermissionDefault.NOT_OP;
        } catch (Exception e) { return null; }
    }

    public void run(CommandSender s, List<String> groups) {
        if (!initLp()) { s.sendMessage(pl.msg("<red>LuckPerms API není dostupné.")); return; }
        // EasyCommandBlocker tab skupiny (s extends)
        Map<String, Set<String>> tab = new HashMap<>();
        File ecbF = new File(pl.getDataFolder().getParentFile(), "EasyCommandBlocker/config.yml");
        YamlConfiguration ecb = YamlConfiguration.loadConfiguration(ecbF);
        ConfigurationSection ts = ecb.getConfigurationSection("tab");
        if (ts != null) for (String g : ts.getKeys(false)) tab.put(g, resolveTab(ts, g, new HashSet<>()));

        Map<String, Command> known = Bukkit.getCommandMap().getKnownCommands();
        // jen hlavní názvy (bez prefixu plugin:), seskupit podle objektu příkazu
        Map<Command, Set<String>> labels = new LinkedHashMap<>();
        for (Map.Entry<String, Command> e : known.entrySet()) {
            if (e.getKey().contains(":")) continue;
            labels.computeIfAbsent(e.getValue(), k -> new TreeSet<>()).add(e.getKey());
        }
        List<String> out = new ArrayList<>();
        out.add("# cmd-audit " + new Date() + " | skupiny: " + groups);
        out.add("# formát: /label [aliasy] | plugin | permission | skupiny, které smí | v tabu ECB pro");
        List<String[]> rows = new ArrayList<>();
        for (Map.Entry<Command, Set<String>> e : labels.entrySet()) {
            Command c = e.getKey();
            String owner = c instanceof PluginIdentifiableCommand pic ? pic.getPlugin().getName() : (c.getClass().getName().contains("minecraft") || c.getClass().getName().contains("Vanilla") ? "minecraft" : "bukkit/paper");
            String perm = c.getPermission();
            String main = c.getName().toLowerCase(Locale.ROOT);
            List<String> can = new ArrayList<>();
            for (String g : groups) {
                if (perm == null || perm.isBlank()) { can.add(g + "?"); continue; }
                boolean ok = false;
                for (String p : perm.split(";")) { Boolean b = has(g, p.trim()); if (Boolean.TRUE.equals(b)) { ok = true; break; } }
                if (ok) can.add(g);
            }
            List<String> inTab = new ArrayList<>();
            for (Map.Entry<String, Set<String>> t : tab.entrySet()) {
                for (String l : e.getValue()) if (t.getValue().contains("/" + l)) { inTab.add(t.getKey()); break; }
            }
            Set<String> al = new TreeSet<>(e.getValue()); al.remove(main);
            rows.add(new String[]{"/" + main + (al.isEmpty() ? "" : " " + al), owner, perm == null ? "-" : perm, String.join(",", can), String.join(",", inTab)});
        }
        rows.sort(Comparator.comparing((String[] r) -> r[1].toLowerCase(Locale.ROOT)).thenComparing(r -> r[0]));
        for (String[] r : rows) out.add(String.join(" | ", r));
        try {
            Files.write(new File(pl.getDataFolder(), "cmd-audit.txt").toPath(), out, StandardCharsets.UTF_8);
            s.sendMessage(pl.msg("<green>Hotovo: " + rows.size() + " příkazů → plugins/WylExtras/cmd-audit.txt"));
        } catch (Exception ex) { s.sendMessage(pl.msg("<red>Zápis selhal: " + ex.getMessage())); }
    }

    private static Set<String> resolveTab(ConfigurationSection ts, String g, Set<String> seen) {
        Set<String> r = new HashSet<>();
        if (!seen.add(g)) return r;
        for (String c : ts.getStringList(g + ".commands")) r.add(c.trim().toLowerCase(Locale.ROOT).split(" ")[0]);
        String ext = ts.getString(g + ".extends");
        if (ext != null && !ext.isBlank()) r.addAll(resolveTab(ts, ext, seen));
        return r;
    }
}
