package cz.wylvarion.pets;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/** Expedice přes web: cache vlastněných petů, sync na web a příkazy z webu (RCON). */
final class Web implements Listener {
    private final WylPets pl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private String url, secret;
    volatile boolean dirty = true;

    Web(WylPets pl) { this.pl = pl; }

    void start() {
        load();
        Bukkit.getScheduler().runTaskTimer(pl, () -> { for (Player p : Bukkit.getOnlinePlayers()) cache(p); }, 20L * 30, 20L * 300);
        Bukkit.getScheduler().runTaskTimer(pl, () -> { if (dirty) push(); }, 20L * 20, 20L * 30);
        Bukkit.getScheduler().runTaskTimer(pl, () -> dirty = true, 20L * 300, 20L * 300);
        Bukkit.getScheduler().runTaskTimer(pl, this::seed, 20L * 15, 20L * 1800);
    }

    /** Načte z LuckPerms, kdo má jaké pety (i offline hráči). */
    void seed() {
        net.luckperms.api.LuckPerms lp;
        try { lp = net.luckperms.api.LuckPermsProvider.get(); } catch (Throwable t) { return; }
        Map<String, String> permToId = new HashMap<>();
        for (WylPets.PetDef d : pl.defs()) if (!d.mount()) permToId.put(d.perm().toLowerCase(Locale.ROOT), d.id());
        Map<UUID, Set<String>> found = new HashMap<>();
        List<java.util.concurrent.CompletableFuture<?>> fs = new ArrayList<>();
        for (Map.Entry<String, String> e : permToId.entrySet()) {
            fs.add(lp.getUserManager().searchAll(net.luckperms.api.node.matcher.NodeMatcher.key(e.getKey())).thenAccept(m -> {
                synchronized (found) {
                    for (Map.Entry<UUID, ? extends Collection<? extends net.luckperms.api.node.Node>> x : m.entrySet())
                        for (net.luckperms.api.node.Node n : x.getValue()) if (n.getValue()) { found.computeIfAbsent(x.getKey(), k -> new TreeSet<>()).add(e.getValue()); break; }
                }
            }));
        }
        Set<UUID> vip = Collections.synchronizedSet(new HashSet<>());
        fs.add(lp.getUserManager().searchAll(net.luckperms.api.node.matcher.NodeMatcher.key("wylpets.slots.3")).thenAccept(m -> vip.addAll(m.keySet())));
        java.util.concurrent.CompletableFuture.allOf(fs.toArray(new java.util.concurrent.CompletableFuture[0])).thenRun(() -> {
            Map<UUID, String> names = new HashMap<>();
            for (UUID u : found.keySet()) {
                try { String n = lp.getUserManager().lookupUsername(u).get(); if (n != null) names.put(u, n); } catch (Exception ignored) { }
            }
            Bukkit.getScheduler().runTask(pl, () -> {
                YamlConfiguration data = pl.data();
                int n = 0;
                for (Map.Entry<UUID, Set<String>> e : found.entrySet()) {
                    if (Bukkit.getPlayer(e.getKey()) != null) continue; // online hráče řeší cache()
                    String b = "own." + e.getKey();
                    String name = data.getString(b + ".name", names.get(e.getKey()));
                    if (name == null) continue;
                    data.set(b + ".name", name);
                    data.set(b + ".pets", new ArrayList<>(e.getValue()));
                    if (!data.contains(b + ".max")) data.set(b + ".max", pl.getConfig().getInt("expedition.max-active", 2) + (vip.contains(e.getKey()) ? 1 : 0));
                    n++;
                }
                pl.save();
                dirty = true;
                pl.getLogger().info("Expedice web: z LuckPerms načteno " + n + " hráčů s mazlíčky.");
            });
        });
    }

    void load() {
        File f = new File(pl.getDataFolder().getParentFile(), "WylWeb/config.yml");
        if (!f.exists()) { url = null; return; }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        url = y.getString("url", "https://wylvarion.cz/api/mc-sync.php");
        secret = y.getString("secret", "");
        if (secret == null || secret.length() < 24) url = null;
    }

    /** Uloží, které pety hráč vlastní (aby šel poslat na výpravu i když je offline). */
    void cache(Player p) {
        String b = "own." + p.getUniqueId();
        List<String> ids = new ArrayList<>();
        for (WylPets.PetDef d : pl.owned(p)) ids.add(d.id());
        YamlConfiguration data = pl.data();
        boolean changed = !ids.equals(data.getStringList(b + ".pets")) || !p.getName().equals(data.getString(b + ".name")) || data.getInt(b + ".max") != pl.maxExp(p);
        if (!changed) return;
        data.set(b + ".name", p.getName());
        data.set(b + ".pets", ids);
        data.set(b + ".max", pl.maxExp(p));
        pl.save();
        dirty = true;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            if (!p.isOnline()) return;
            cache(p);
            // výpravy vyzvednuté na webu, když byl hráč offline
            ConfigurationSection run = pl.data().getConfigurationSection("exp." + p.getUniqueId());
            if (run == null) return;
            for (String k : new ArrayList<>(run.getKeys(false)))
                if (run.getBoolean(k + ".webclaim") && run.getLong(k + ".until") <= System.currentTimeMillis() / 1000) pl.claim(p, k);
        }, 100L);
    }

    UUID findUuid(String nick) {
        Player on = Bukkit.getPlayerExact(nick);
        if (on != null) return on.getUniqueId();
        ConfigurationSection own = pl.data().getConfigurationSection("own");
        if (own != null) for (String u : own.getKeys(false))
            if (nick.equalsIgnoreCase(own.getString(u + ".name"))) { try { return UUID.fromString(u); } catch (Exception ignored) { } }
        return null;
    }

    /** /wylpets websend <nick> <petId> <délka> → "OK websend ..." nebo "ERR ..." */
    String send(String nick, String petId, String durKey) {
        UUID u = findUuid(nick);
        if (u == null) return "ERR Hráč ještě nebyl na serveru od spuštění expedic – připoj se jednou do hry.";
        Player on = Bukkit.getPlayer(u);
        if (on != null) cache(on);
        List<String> pets = pl.data().getStringList("own." + u + ".pets");
        if (!pets.contains(petId)) return "ERR Tohoto mazlíčka nemáš.";
        int max = pl.data().getInt("own." + u + ".max", pl.getConfig().getInt("expedition.max-active", 2));
        String err = pl.startRun(u, petId, durKey, max);
        if (err != null) return "ERR " + err;
        if (on != null) pl.msgPublic(on, "<white>Poslal jsi mazlíčka na výpravu přes web.");
        dirty = true;
        return "OK websend " + petId;
    }

    /** /wylpets webclaim <nick> <petId> → hráč online dostane kořist hned, offline po připojení. */
    String claim(String nick, String petId) {
        UUID u = findUuid(nick);
        if (u == null) return "ERR Neznámý hráč.";
        String k = WylPets.key(petId);
        String b = "exp." + u + "." + k;
        if (!pl.data().contains(b)) return "ERR Tahle výprava neexistuje.";
        if (pl.data().getLong(b + ".until") > System.currentTimeMillis() / 1000) return "ERR Mazlíček ještě není zpět.";
        Player on = Bukkit.getPlayer(u);
        if (on != null) {
            List<String> got = pl.claim(on, k);
            dirty = true;
            return "OK claim online " + String.join(" | ", got);
        }
        pl.data().set(b + ".webclaim", true);
        pl.save();
        dirty = true;
        return "OK claim queued";
    }

    void push() {
        if (url == null) return;
        dirty = false;
        YamlConfiguration data = pl.data();
        JsonObject o = new JsonObject();
        JsonArray durs = new JsonArray();
        ConfigurationSection du = pl.getConfig().getConfigurationSection("expedition.durations");
        if (du != null) for (String k : du.getKeys(false)) {
            JsonObject j = new JsonObject();
            j.addProperty("k", k); j.addProperty("h", du.getInt(k + ".hours", 8));
            j.addProperty("n", du.getString(k + ".name", k)); j.addProperty("r", du.getInt(k + ".rolls", 1));
            durs.add(j);
        }
        o.add("durs", durs);
        Set<String> used = new HashSet<>();
        JsonObject players = new JsonObject();
        ConfigurationSection own = data.getConfigurationSection("own");
        Set<String> uuids = new HashSet<>();
        if (own != null) uuids.addAll(own.getKeys(false));
        ConfigurationSection ex = data.getConfigurationSection("exp");
        if (ex != null) uuids.addAll(ex.getKeys(false));
        for (String u : uuids) {
            String name = data.getString("own." + u + ".name");
            if (name == null) { try { name = Bukkit.getOfflinePlayer(UUID.fromString(u)).getName(); } catch (Exception ignored) { } }
            if (name == null) continue;
            JsonObject p = new JsonObject();
            p.addProperty("nick", name);
            p.addProperty("max", data.getInt("own." + u + ".max", pl.getConfig().getInt("expedition.max-active", 2)));
            JsonArray pets = new JsonArray();
            for (String id : data.getStringList("own." + u + ".pets")) { pets.add(id); used.add(id); }
            p.add("pets", pets);
            JsonArray runs = new JsonArray();
            ConfigurationSection run = data.getConfigurationSection("exp." + u);
            if (run != null) for (String k : run.getKeys(false)) {
                JsonObject r = new JsonObject();
                String id = run.getString(k + ".id", k);
                used.add(id);
                r.addProperty("id", id); r.addProperty("n", run.getString(k + ".name", k));
                r.addProperty("h", run.getInt(k + ".hours")); r.addProperty("u", run.getLong(k + ".until"));
                r.addProperty("r", run.getInt(k + ".rolls")); r.addProperty("q", run.getBoolean(k + ".webclaim"));
                runs.add(r);
            }
            p.add("runs", runs);
            players.add(name.toLowerCase(Locale.ROOT), p);
        }
        o.add("players", players);
        JsonObject defs = new JsonObject();
        for (WylPets.PetDef d : pl.defs()) {
            if (!used.contains(d.id()) || d.mount()) continue;
            JsonObject j = new JsonObject();
            j.addProperty("n", d.name()); j.addProperty("t", d.tier());
            j.addProperty("m", d.mat().name().toLowerCase(Locale.ROOT)); j.addProperty("c", d.cmd());
            defs.add(d.id(), j);
        }
        o.add("defs", defs);
        String json = new Gson().toJson(o);
        String target = url + "?action=pets";
        Bukkit.getScheduler().runTaskAsynchronously(pl, () -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(target)).timeout(Duration.ofSeconds(20))
                        .header("Content-Type", "application/json").header("X-Wyl-Secret", secret).header("User-Agent", "WylPets/1.2")
                        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8)).build();
                HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() != 200) { dirty = true; pl.getLogger().warning("Web sync: HTTP " + r.statusCode()); }
            } catch (Exception e) { dirty = true; }
        });
    }
}
