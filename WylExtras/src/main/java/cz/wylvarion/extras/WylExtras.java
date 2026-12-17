package cz.wylvarion.extras;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneId;
import java.util.*;

public final class WylExtras extends JavaPlugin implements Listener {
    public static final ZoneId PRAGUE = ZoneId.of("Europe/Prague");
    public static final MiniMessage MM = MiniMessage.miniMessage();

    private YamlConfiguration data;
    private File dataFile;
    Treasure treasure;
    WorldBoss boss;
    CursedMoon moon;

    private HttpClient http;
    private String webUrl, webSecret;
    private volatile boolean webDirty = true;
    private Spawners spawners;
    private SetFix setFix;
    private AirFly airFly;
    private KeyCraft keyCraft;
    private WebRemind webRemind;
    private VoteRemind voteRemind;
    private DiscordEvents discordEvents;
    private DiscordLeaves discordLeaves;
    private Compat compat;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        loadWeb();
        treasure = new Treasure(this);
        boss = new WorldBoss(this);
        moon = new CursedMoon(this);
        spawners = new Spawners(this);
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(treasure, this);
        Bukkit.getPluginManager().registerEvents(boss, this);
        Bukkit.getPluginManager().registerEvents(moon, this);
        Bukkit.getPluginManager().registerEvents(spawners, this);
        Bukkit.getScheduler().runTaskLater(this, spawners::boostLoaded, 40L);
        setFix = new SetFix(this);
        setFix.start();
        webRemind = new WebRemind(this);
        webRemind.start();
        voteRemind = new VoteRemind(this);
        voteRemind.start();
        discordEvents = new DiscordEvents(this);
        discordEvents.start();
        discordLeaves = new DiscordLeaves(this);
        discordLeaves.start();
        compat = new Compat(this);
        compat.start();
        keyCraft = new KeyCraft(this);
        Bukkit.getPluginManager().registerEvents(keyCraft, this);
        keyCraft.load();
        airFly = new AirFly(this);
        Bukkit.getPluginManager().registerEvents(airFly, this);
        Bukkit.getPluginManager().registerEvents(new KeepXp(), this);
        airFly.start();
        treasure.start();
        boss.start();
        moon.start();
        int iv = Math.max(20, getConfig().getInt("web.interval-seconds", 60));
        Bukkit.getScheduler().runTaskTimer(this, () -> { webDirty = true; }, 20L * iv, 20L * iv);
        Bukkit.getScheduler().runTaskTimer(this, this::flushWeb, 100L, 100L);
        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) { try { new WylUi(this).register(); } catch (Throwable t) { getLogger().warning("WylUi: " + t.getMessage()); } }
        getLogger().info("WylExtras zapnut (poklad, světoví bossové, Prokletý měsíc, kolo štěstí).");
    }

    @Override
    public void onDisable() {
        if (airFly != null) airFly.save();
        if (keyCraft != null) keyCraft.unload();
        if (webRemind != null) webRemind.stop();
        if (voteRemind != null) voteRemind.stop();
        if (discordEvents != null) discordEvents.stop();
        if (discordLeaves != null) discordLeaves.stop();
        if (compat != null) compat.stop();
        if (boss != null) boss.shutdown();
        if (moon != null) moon.shutdown();
        if (treasure != null) treasure.shutdown();
        saveData();
    }

    // ---------- helpers ----------
    public World world() {
        World w = Bukkit.getWorld(getConfig().getString("world", "world"));
        return w != null ? w : Bukkit.getWorlds().get(0);
    }

    public YamlConfiguration data() { return data; }

    public void saveData() {
        try { data.save(dataFile); } catch (Exception e) { getLogger().warning("data.yml: " + e.getMessage()); }
    }

    public Component msg(String mini) {
        return MM.deserialize(getConfig().getString("prefix", "") + mini);
    }

    public void broadcast(String mini) {
        Component c = msg(mini);
        for (Player p : Bukkit.getOnlinePlayers()) p.sendMessage(c);
        Bukkit.getConsoleSender().sendMessage(c);
    }

    public void runRewards(List<String> cmds, String player) {
        if (cmds == null) return;
        for (String c : cmds) {
            // "chance:<procenta>:<příkaz>[|<zpráva pro celý server>]" – příkaz jen s danou šancí
            String announce = null;
            if (c.startsWith("chance:")) {
                int sep = c.indexOf(':', 7);
                if (sep < 0) continue;
                double pct;
                try { pct = Double.parseDouble(c.substring(7, sep).trim().replace(',', '.')); } catch (NumberFormatException e) { continue; }
                if (java.util.concurrent.ThreadLocalRandom.current().nextDouble(100.0) >= pct) continue;
                c = c.substring(sep + 1);
                int bar = c.indexOf('|');
                if (bar >= 0) { announce = c.substring(bar + 1); c = c.substring(0, bar); }
            }
            String cmd = c.trim().replace("%player%", player);
            if (announce != null && !announce.isBlank()) broadcast(announce.replace("%player%", player));
            try { Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd); }
            catch (Exception e) { getLogger().warning("Příkaz odměny selhal: " + cmd + " – " + e.getMessage()); }
        }
    }

    public int onlineIn(World w) {
        int n = 0;
        for (Player p : w.getPlayers()) if (!p.isDead() && p.getGameMode() != org.bukkit.GameMode.SPECTATOR) n++;
        return n;
    }

    public void markWeb() { webDirty = true; }

    // ---------- web ----------
    private void loadWeb() {
        webUrl = null; webSecret = null;
        if (!getConfig().getBoolean("web.enabled", true)) return;
        File f = new File(getDataFolder().getParentFile(), "WylWeb/config.yml");
        if (!f.exists()) { getLogger().warning("WylWeb/config.yml nenalezen – web bez živých dat."); return; }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        webUrl = y.getString("url", "https://wylvarion.cz/api/mc-sync.php");
        webSecret = y.getString("secret", "");
        if (webSecret == null || webSecret.length() < 24) { webUrl = null; getLogger().warning("WylWeb secret chybí – web bez živých dat."); }
    }

    private void flushWeb() {
        if (!webDirty || webUrl == null) return;
        webDirty = false;
        JsonObject o = new JsonObject();
        o.add("treasure", treasure.toJson());
        o.add("boss", boss.toJson());
        o.add("moon", moon.toJson());
        o.addProperty("at", System.currentTimeMillis() / 1000);
        String json = new Gson().toJson(o);
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(webUrl + "?action=extras"))
                        .timeout(Duration.ofSeconds(15))
                        .header("Content-Type", "application/json")
                        .header("X-Wyl-Secret", webSecret)
                        .header("User-Agent", "WylExtras/1.0")
                        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8)).build();
                HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() != 200) getLogger().fine("web extras HTTP " + r.statusCode());
            } catch (Exception e) { getLogger().fine("web extras: " + e.getMessage()); }
        });
    }

    // ---------- kolo štěstí: výdej (i offline) ----------
    private void deliverWheel(String nick, String id) {
        List<String> cmds = getConfig().getStringList("wheel." + id);
        Player p = Bukkit.getPlayerExact(nick);
        if (p != null) {
            runRewards(cmds, p.getName());
            p.sendMessage(msg(getConfig().getString("reward-msg." + id, "<#ffd54a>🎡 Výhra z kola štěstí na webu ti byla připsána!")));
        } else {
            List<String> q = new ArrayList<>(data.getStringList("pending." + nick.toLowerCase(Locale.ROOT)));
            q.add(id);
            data.set("pending." + nick.toLowerCase(Locale.ROOT), q);
            saveData();
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        String key = "pending." + p.getName().toLowerCase(Locale.ROOT);
        List<String> q = data.getStringList(key);
        if (q.isEmpty()) return;
        data.set(key, null);
        saveData();
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!p.isOnline()) { data.set(key, q); saveData(); return; }
            int wheel = 0, shop = 0;
            for (String id : q) {
                if (id.startsWith("cmd:")) { Bukkit.dispatchCommand(Bukkit.getConsoleSender(), id.substring(4)); shop++; continue; }
                runRewards(getConfig().getStringList("wheel." + id), p.getName());
                String m = getConfig().getString("reward-msg." + id);
                if (m != null) p.sendMessage(msg(m)); else wheel++;
            }
            if (wheel > 0) p.sendMessage(msg("<#ffd54a>🎡 Připsali jsme ti výhry z kola štěstí na webu (" + wheel + "×)."));
            if (shop > 0) p.sendMessage(msg("<#36f397>🛒 Připsali jsme ti nákup z webového obchodu. Díky za podporu ❤"));
        }, 60L);
    }

    // ---------- příkazy ----------
    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String n = cmd.getName().toLowerCase(Locale.ROOT);
        boolean admin = s.hasPermission("wylextras.admin");
        switch (n) {
            case "poklad": return treasure.command(s, a, admin);
            case "bossi": return boss.command(s, a, admin);
            case "mesic": return moon.command(s, a, admin);
            case "letani": return airFly.command(s, a);
            case "wx": {
                if (!admin) { s.sendMessage(msg("<red>Na tohle nemáš oprávnění.")); return true; }
                if (a.length >= 3 && a[0].equalsIgnoreCase("run")) {
                    // /wx run <hráč> <příkaz…> – provede hned, nebo až se hráč připojí (nákupy z webu)
                    String c = String.join(" ", Arrays.copyOfRange(a, 2, a.length));
                    if (Bukkit.getPlayerExact(a[1]) != null) {
                        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c);
                        s.sendMessage("OK run now " + a[1]);
                    } else {
                        String k = "pending." + a[1].toLowerCase(Locale.ROOT);
                        List<String> q = new ArrayList<>(data.getStringList(k));
                        q.add("cmd:" + c);
                        data.set(k, q);
                        saveData();
                        s.sendMessage("OK run queued " + a[1]);
                    }
                    return true;
                }
                if (a.length >= 3 && a[0].equalsIgnoreCase("fly")) {
                    // /wx fly <hráč> <minuty> – čas létání (ubývá jen ve vzduchu)
                    long min;
                    try { min = Long.parseLong(a[2]); } catch (NumberFormatException ex) { s.sendMessage("Špatný počet minut"); return true; }
                    airFly.give(a[1], min * 60L);
                    s.sendMessage("OK fly " + a[1] + " " + min + " min");
                    return true;
                }
                if (a.length >= 3 && a[0].equalsIgnoreCase("deliver")) {
                    if (!getConfig().isList("wheel." + a[2])) { s.sendMessage("Neznámá výhra: " + a[2]); return true; }
                    deliverWheel(a[1], a[2]);
                    s.sendMessage("OK deliver " + a[1] + " " + a[2]);
                    return true;
                }
                if (a.length >= 3 && a[0].equalsIgnoreCase("spawner")) {
                    int amt = 1;
                    if (a.length >= 4) try { amt = Integer.parseInt(a[3]); } catch (NumberFormatException ignored) {}
                    if (Spawners.parse(a[2]) == null) { s.sendMessage("Neznámý mob: " + a[2]); return true; }
                    s.sendMessage(spawners.give(a[1], a[2], amt) ? "OK spawner " + a[1] + " " + a[2] + " x" + amt : "Hráč " + a[1] + " není online");
                    return true;
                }
                if (a.length >= 4 && a[0].equalsIgnoreCase("crateitem")) {
                    // /wx crateitem <hráč> <truhla> <klíč z internal-storage> [počet]
                    org.bukkit.entity.Player t = Bukkit.getPlayerExact(a[1]);
                    if (t == null) { s.sendMessage("Hráč " + a[1] + " není online"); return true; }
                    File cf = new File(getDataFolder().getParentFile(), "PhoenixCrates/crates/" + a[2].replaceAll("[^A-Za-z0-9_-]", "") + ".yml");
                    org.bukkit.inventory.ItemStack it = cf.exists() ? YamlConfiguration.loadConfiguration(cf).getItemStack("internal-storage.items." + a[3]) : null;
                    if (it == null) { s.sendMessage("Předmět " + a[3] + " v truhle " + a[2] + " nenalezen"); return true; }
                    int cnt = 1;
                    if (a.length >= 5) try { cnt = Math.max(1, Math.min(64, Integer.parseInt(a[4]))); } catch (NumberFormatException ignored) {}
                    it = it.clone(); it.setAmount(cnt);
                    for (org.bukkit.inventory.ItemStack left : t.getInventory().addItem(it).values()) t.getWorld().dropItemNaturally(t.getLocation(), left);
                    s.sendMessage("OK crateitem " + t.getName() + " " + a[3] + " x" + cnt);
                    return true;
                }
                if (a.length >= 2 && a[0].equalsIgnoreCase("setspawner")) {
                    if (!(s instanceof org.bukkit.entity.Player p)) { s.sendMessage("Jen ve hře."); return true; }
                    org.bukkit.entity.EntityType t = Spawners.parse(a[1]);
                    if (t == null) { s.sendMessage(msg("<red>Neznámý mob: " + a[1])); return true; }
                    org.bukkit.block.Block b = p.getTargetBlockExact(6);
                    s.sendMessage(msg(Spawners.setBlock(b, t) ? "<green>Spawner nastaven na " + Spawners.czName(t) + "." : "<red>Nedíváš se na spawner."));
                    return true;
                }
                if (a.length >= 1 && a[0].equalsIgnoreCase("cmdaudit")) {
                    List<String> gs = a.length >= 2 ? Arrays.asList(Arrays.copyOfRange(a, 1, a.length))
                            : List.of("default", "eventer", "builder", "hlbuilder", "helper", "hlhelper", "mod", "hlmod", "admin", "hladmin", "technik");
                    new CmdAudit(this).run(s, gs);
                    return true;
                }
                if (a.length >= 1 && a[0].equalsIgnoreCase("compat")) {
                    compat.runAsync(s, a.length >= 2 ? a[1] : null);
                    return true;
                }
                if (a.length >= 3 && a[0].equalsIgnoreCase("discordpurge")) {
                    discordLeaves.purge(s, a[1], String.join(" ", Arrays.copyOfRange(a, 2, a.length)));
                    s.sendMessage(msg("<yellow>Mažu zprávy obsahující „" + String.join(" ", Arrays.copyOfRange(a, 2, a.length)) + "“…"));
                    return true;
                }
                if (a.length >= 1 && a[0].equalsIgnoreCase("discordleaves")) {
                    discordLeaves.checkNow();
                    s.sendMessage(msg("<green>Kontroluji odchody z Discordu…"));
                    return true;
                }
                if (a.length >= 1 && a[0].equalsIgnoreCase("discordevents")) {
                    discordEvents.syncNow();
                    s.sendMessage(msg("<green>Synchronizuji eventy z webu do Discordu…"));
                    return true;
                }
                if (a.length >= 1 && a[0].equalsIgnoreCase("reload")) {
                    reloadConfig(); loadWeb(); boss.reload(); webDirty = true; spawners.boostLoaded(); setFix.load(); keyCraft.load(); webRemind.start(); voteRemind.start(); discordEvents.start(); discordLeaves.start(); compat.start();
                    s.sendMessage(msg("<green>WylExtras config načten."));
                    return true;
                }
                s.sendMessage(msg("<gray>Poklad: " + treasure.status() + " | Boss: " + boss.status() + " | Měsíc: " + moon.status()));
                return true;
            }
        }
        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String alias, String[] a) {
        if (!s.hasPermission("wylextras.admin") || a.length != 1) return Collections.emptyList();
        switch (cmd.getName().toLowerCase(Locale.ROOT)) {
            case "poklad": return List.of("start", "stop", "tp");
            case "bossi": return List.of("spawn", "stop");
            case "mesic": return List.of("start", "stop");
            case "letani": return List.of("info");
            case "wx": return List.of("reload", "fly", "deliver", "run", "spawner", "setspawner", "crateitem", "status");
        }
        return Collections.emptyList();
    }
}
