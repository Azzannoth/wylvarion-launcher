package cz.wylvarion.patpat;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.plugin.java.JavaPlugin;
import ru.nik51.patpat.plugin.api.event.PatPacketReceiveEvent;

import java.io.File;
import java.io.IOException;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Počítá pohlazení z modu PatPat: osobní počty (měsíc + celkem), serverový součet,
 * měsíční TOP 3 s odměnami a serverové cíle, za které dostanou odměnu všichni.
 */
public final class WylPatPat extends JavaPlugin implements Listener {

    private static final ZoneId TZ = ZoneId.of("Europe/Prague");
    private final MiniMessage mm = MiniMessage.miniMessage();

    // data
    private String period;                                   // "2026-11"
    private final Map<UUID, Integer> month = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> total = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> received = new ConcurrentHashMap<>();
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    private int server;                                       // součet za měsíc
    private final Set<Integer> goalsDone = ConcurrentHashMap.newKeySet();
    private final Map<Integer, Long> goalAt = new ConcurrentHashMap<>();         // cíl -> čas splnění
    private final Map<Integer, Set<UUID>> goalClaimed = new ConcurrentHashMap<>();

    // anti-spam (jen v paměti)
    private final Map<UUID, Long> lastPat = new ConcurrentHashMap<>();
    private final Map<String, Long> lastTarget = new ConcurrentHashMap<>();

    private File dataFile;
    private volatile boolean dirty;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        load();
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> { if (dirty) save(); }, 20L * 60, 20L * 120);
        Bukkit.getScheduler().runTaskTimer(this, this::checkPeriod, 20L * 30, 20L * 60 * 5);
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new Papi(this).register();
            getLogger().info("PlaceholderAPI: %patpat_...% placeholdery aktivní.");
        }
        getLogger().info("WylPatPat zapnutý – období " + period + ", server " + server + " pohlazení.");
    }

    @Override
    public void onDisable() { save(); }

    /* ================= počítání ================= */

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPat(PatPacketReceiveEvent e) {
        Player p = e.getWhoPatted();
        LivingEntity target = e.getPattedEntity();
        if (p == null || target == null || target.getUniqueId().equals(p.getUniqueId())) return;
        if (!(target instanceof Player) && !getConfig().getBoolean("count-mobs", true)) return;
        long now = System.currentTimeMillis();
        Long last = lastPat.get(p.getUniqueId());
        if (last != null && now - last < getConfig().getLong("min-interval-ms", 1500)) return;
        String tk = p.getUniqueId() + ">" + target.getUniqueId();
        Long lt = lastTarget.get(tk);
        if (lt != null && now - lt < getConfig().getLong("same-target-cooldown-seconds", 10) * 1000L) return;
        lastPat.put(p.getUniqueId(), now);
        lastTarget.put(tk, now);
        if (lastTarget.size() > 5000) lastTarget.entrySet().removeIf(en -> now - en.getValue() > 60_000);

        Bukkit.getScheduler().runTask(this, () -> {
            checkPeriod();
            UUID u = p.getUniqueId();
            names.put(u, p.getName());
            int c = month.merge(u, 1, Integer::sum);
            total.merge(u, 1, Integer::sum);
            if (target instanceof Player tp) { received.merge(tp.getUniqueId(), 1, Integer::sum); names.put(tp.getUniqueId(), tp.getName()); }
            server++;
            dirty = true;
            String ab = getConfig().getString("actionbar", "");
            if (!ab.isEmpty()) p.sendActionBar(mm.deserialize(ab,
                    Placeholder.unparsed("count", String.valueOf(c)),
                    Placeholder.unparsed("server", String.valueOf(server)),
                    Placeholder.unparsed("goal", nextGoal() == null ? "✔" : String.valueOf(nextGoal()))));
            checkGoals();
        });
    }

    /* ================= serverové cíle ================= */

    private List<Integer> goals() {
        ConfigurationSection s = getConfig().getConfigurationSection("server-goals");
        List<Integer> out = new ArrayList<>();
        if (s != null) for (String k : s.getKeys(false)) try { out.add(Integer.parseInt(k)); } catch (NumberFormatException ignored) { }
        Collections.sort(out);
        return out;
    }
    Integer nextGoal() {
        for (int g : goals()) if (!goalsDone.contains(g)) return g;
        return null;
    }
    private void checkGoals() {
        for (int g : goals()) {
            if (goalsDone.contains(g) || server < g) continue;
            goalsDone.add(g);
            goalAt.put(g, System.currentTimeMillis());
            Set<UUID> claimed = goalClaimed.computeIfAbsent(g, k -> ConcurrentHashMap.newKeySet());
            Bukkit.broadcast(msg("goal-reached", "goal", String.valueOf(g)));
            for (Player pl : Bukkit.getOnlinePlayers()) giveGoal(pl, g, claimed);
            dirty = true;
        }
    }
    private void giveGoal(Player pl, int g, Set<UUID> claimed) {
        if (!claimed.add(pl.getUniqueId())) return;
        for (String cmd : getConfig().getStringList("server-goals." + g)) run(cmd, pl.getName());
        pl.sendMessage(msg("goal-claimed", "goal", String.valueOf(g)));
        dirty = true;
    }
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        long limit = getConfig().getLong("goal-claim-hours", 24) * 3600_000L;
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!e.getPlayer().isOnline()) return;
            for (Map.Entry<Integer, Long> en : goalAt.entrySet())
                if (System.currentTimeMillis() - en.getValue() < limit)
                    giveGoal(e.getPlayer(), en.getKey(), goalClaimed.computeIfAbsent(en.getKey(), k -> ConcurrentHashMap.newKeySet()));
        }, 60L);
    }

    /* ================= konec měsíce ================= */

    private void checkPeriod() {
        String now = YearMonth.now(TZ).toString();
        if (now.equals(period)) return;
        List<Map.Entry<UUID, Integer>> top = top(3);
        String[] pn = {"–", "–", "–"}, pc = {"0", "0", "0"};
        for (int i = 0; i < top.size(); i++) {
            String name = name(top.get(i).getKey());
            pn[i] = name; pc[i] = String.valueOf(top.get(i).getValue());
            for (String cmd : getConfig().getStringList("top-rewards." + (i + 1))) run(cmd, name);
        }
        if (!top.isEmpty()) {
            Bukkit.broadcast(mm.deserialize(getConfig().getString("messages.prefix", "") + getConfig().getString("messages.winners", ""),
                    Placeholder.unparsed("p1", pn[0]), Placeholder.unparsed("c1", pc[0]),
                    Placeholder.unparsed("p2", pn[1]), Placeholder.unparsed("c2", pc[1]),
                    Placeholder.unparsed("p3", pn[2]), Placeholder.unparsed("c3", pc[2])));
            getLogger().info("Měsíc " + period + " uzavřen, odměny: " + Arrays.toString(pn));
        }
        // archiv vítězů
        if (period != null && !top.isEmpty()) {
            List<String> arch = new ArrayList<>();
            for (int i = 0; i < top.size(); i++) arch.add(pn[i] + ":" + pc[i]);
            archive.put(period, arch);
        }
        period = now;
        month.clear();
        server = 0;
        goalsDone.clear(); goalAt.clear(); goalClaimed.clear();
        dirty = true;
        save();
    }
    private final Map<String, List<String>> archive = new LinkedHashMap<>();

    List<Map.Entry<UUID, Integer>> top(int n) {
        List<Map.Entry<UUID, Integer>> l = new ArrayList<>(month.entrySet());
        l.sort((a, b) -> b.getValue() - a.getValue());
        return l.subList(0, Math.min(n, l.size()));
    }
    List<Map.Entry<UUID, Integer>> topTotal(int n) {
        List<Map.Entry<UUID, Integer>> l = new ArrayList<>(total.entrySet());
        l.sort((a, b) -> b.getValue() - a.getValue());
        return l.subList(0, Math.min(n, l.size()));
    }
    int totalRankOf(UUID u) {
        int v = total.getOrDefault(u, 0);
        if (v <= 0) return 0;
        int r = 1;
        for (int x : total.values()) if (x > v) r++;
        return r;
    }
    String name(UUID u) {
        String n = names.get(u);
        if (n != null) return n;
        OfflinePlayer op = Bukkit.getOfflinePlayer(u);
        return op.getName() != null ? op.getName() : "?";
    }
    int monthOf(UUID u) { return month.getOrDefault(u, 0); }
    int totalOf(UUID u) { return total.getOrDefault(u, 0); }
    int receivedOf(UUID u) { return received.getOrDefault(u, 0); }
    int server() { return server; }
    int rankOf(UUID u) {
        int c = monthOf(u);
        if (c == 0) return 0;
        int r = 1;
        for (int v : month.values()) if (v > c) r++;
        return r;
    }

    private void run(String cmd, String player) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("%player%", player));
    }
    private Component msg(String key, String ph, String val) {
        return mm.deserialize(getConfig().getString("messages.prefix", "") + getConfig().getString("messages." + key, ""), Placeholder.unparsed(ph, val));
    }

    /* ================= /patpat ================= */
    // /patpat patří pluginu PatPat (admin podpříkazy). Hráčské /patpat, /patpat top a /patpat me obslouží tento plugin.
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCmd(PlayerCommandPreprocessEvent e) {
        String[] a = e.getMessage().trim().split("\\s+");
        String c = a[0].toLowerCase(Locale.ROOT);
        if (!c.equals("/patpat") && !c.equals("/patpatplugin:patpat")) return;
        if (a.length == 1 || a[1].equalsIgnoreCase("top") || a[1].equalsIgnoreCase("me") || a[1].equalsIgnoreCase("stats")) {
            e.setCancelled(true);
            onCommand(e.getPlayer(), null, "patpat", a.length > 1 && a[1].equalsIgnoreCase("top") ? new String[]{"top"} : new String[0]);
        }
    }

    /* ================= příkaz ================= */

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        String pre = getConfig().getString("messages.prefix", "");
        if (a.length > 0 && a[0].equalsIgnoreCase("admin") && s.hasPermission("wylpatpat.admin")) {
            if (a.length > 1 && a[1].equalsIgnoreCase("reload")) { reloadConfig(); s.sendMessage(mm.deserialize(pre + "<green>Config načten.")); return true; }
            if (a.length > 1 && a[1].equalsIgnoreCase("save")) { save(); s.sendMessage(mm.deserialize(pre + "<green>Uloženo.")); return true; }
            s.sendMessage(mm.deserialize(pre + "<gray>/patpatstats admin reload|save"));
            return true;
        }
        if (a.length > 0 && a[0].equalsIgnoreCase("top")) {
            s.sendMessage(mm.deserialize(pre + "<white>Nejvíc PatPatů tento měsíc:"));
            List<Map.Entry<UUID, Integer>> t = top(10);
            String[] col = {"<gold>", "<#c0c0c0>", "<#cd7f32>"};
            for (int i = 0; i < t.size(); i++)
                s.sendMessage(mm.deserialize((i < 3 ? col[i] : "<gray>") + (i + 1) + ". <white><n></white> <#ff6ec7>❤ <v></#ff6ec7>",
                        Placeholder.unparsed("n", name(t.get(i).getKey())), Placeholder.unparsed("v", String.valueOf(t.get(i).getValue()))));
            if (t.isEmpty()) s.sendMessage(mm.deserialize("<gray>Zatím nikdo nikoho nepatpatoval. Buď první! (Shift + pravé tlačítko)"));
            s.sendMessage(mm.deserialize("<gray>TOP 3 na konci měsíce dostanou odměnu."));
            return true;
        }
        Integer ng = nextGoal();
        if (s instanceof Player p) {
            UUID u = p.getUniqueId();
            int r = rankOf(u);
            s.sendMessage(mm.deserialize(pre + "<white>Tvoje PatPaty tento měsíc: <#ff6ec7><m></#ff6ec7>" + (r > 0 ? " <gray>(<r>. místo)</gray>" : "")
                    + " <dark_gray>|</dark_gray> celkem <#ff6ec7><t></#ff6ec7> <dark_gray>|</dark_gray> tebe patpatovali <#ff6ec7><g></#ff6ec7>×",
                    Placeholder.unparsed("m", String.valueOf(monthOf(u))), Placeholder.unparsed("r", String.valueOf(r)),
                    Placeholder.unparsed("t", String.valueOf(totalOf(u))), Placeholder.unparsed("g", String.valueOf(receivedOf(u)))));
        }
        s.sendMessage(mm.deserialize("<#5BC8FF>PatPaty serveru tento měsíc: <white><v></white>" + (ng != null ? "<gray>/<g> – při splnění dostanou odměnu všichni!</gray>" : " <green>✔ všechny cíle splněny!</green>"),
                Placeholder.unparsed("v", String.valueOf(server)), Placeholder.unparsed("g", ng == null ? "" : String.valueOf(ng))));
        s.sendMessage(mm.deserialize("<gray>PatPatuj hráče a mobky: <white>Shift + pravé tlačítko</white> s prázdnou rukou (mod PatPat v launcheru). <white>/patpat top</white> = žebříček"));
        return true;
    }

    /* ================= data ================= */

    private void load() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        period = y.getString("period", YearMonth.now(TZ).toString());
        server = y.getInt("server", 0);
        readMap(y.getConfigurationSection("month"), month);
        readMap(y.getConfigurationSection("total"), total);
        readMap(y.getConfigurationSection("received"), received);
        ConfigurationSection n = y.getConfigurationSection("names");
        if (n != null) for (String k : n.getKeys(false)) try { names.put(UUID.fromString(k), n.getString(k)); } catch (Exception ignored) { }
        for (int g : y.getIntegerList("goals-done")) goalsDone.add(g);
        ConfigurationSection ga = y.getConfigurationSection("goal-at");
        if (ga != null) for (String k : ga.getKeys(false)) try {
            int g = Integer.parseInt(k);
            goalAt.put(g, ga.getLong(k + ".at"));
            Set<UUID> set = ConcurrentHashMap.newKeySet();
            for (String us : ga.getStringList(k + ".claimed")) try { set.add(UUID.fromString(us)); } catch (Exception ignored) { }
            goalClaimed.put(g, set);
        } catch (NumberFormatException ignored) { }
        ConfigurationSection ar = y.getConfigurationSection("archive");
        if (ar != null) for (String k : ar.getKeys(false)) archive.put(k, ar.getStringList(k));
    }
    private void readMap(ConfigurationSection s, Map<UUID, Integer> m) {
        if (s == null) return;
        for (String k : s.getKeys(false)) try { m.put(UUID.fromString(k), s.getInt(k)); } catch (Exception ignored) { }
    }
    synchronized void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("period", period);
        y.set("server", server);
        month.forEach((k, v) -> y.set("month." + k, v));
        total.forEach((k, v) -> y.set("total." + k, v));
        received.forEach((k, v) -> y.set("received." + k, v));
        names.forEach((k, v) -> y.set("names." + k, v));
        y.set("goals-done", new ArrayList<>(goalsDone));
        goalAt.forEach((g, at) -> {
            y.set("goal-at." + g + ".at", at);
            List<String> cl = new ArrayList<>();
            for (UUID u : goalClaimed.getOrDefault(g, Set.of())) cl.add(u.toString());
            y.set("goal-at." + g + ".claimed", cl);
        });
        archive.forEach((k, v) -> y.set("archive." + k, v));
        try { y.save(dataFile); dirty = false; } catch (IOException ex) { getLogger().warning("Uložení data.yml selhalo: " + ex.getMessage()); }
    }
}
