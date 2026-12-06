package cz.wylvarion.market;

import com.google.gson.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.Duration;
import java.util.*;

public final class WylMarket extends JavaPlugin {
    private HttpClient http;
    private String webUrl, webSecret;
    private final Set<String> statuses = new TreeSet<>();
    private volatile String lastStatus = "zatím nic";

    @Override
    public void onEnable() {
        saveDefaultConfig();
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        loadWeb();
        try { Class.forName("org.sqlite.JDBC"); } catch (Throwable t) { getLogger().warning("SQLite ovladač nenalezen: " + t.getMessage()); }
        long iv = Math.max(60, getConfig().getInt("interval-seconds", 120));
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, this::sync, 20L * 15, 20L * iv);
        getLogger().info("WylMarket zapnut – aukce a burza na web.");
    }

    private void loadWeb() {
        File f = new File(getDataFolder().getParentFile(), "WylWeb/config.yml");
        if (!f.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        webUrl = y.getString("url", "https://wylvarion.cz/api/mc-sync.php");
        webSecret = y.getString("secret", "");
        if (webSecret == null || webSecret.length() < 24) webUrl = null;
    }

    private static final Set<String> DONE = Set.of("SOLD", "EXPIRED", "CANCELLED", "CANCELED", "CLAIMED", "RETURNED", "REMOVED");

    private void sync() {
        if (webUrl == null) { lastStatus = "bez propojení s webem"; return; }
        File db = new File(Bukkit.getWorldContainer(), getConfig().getString("database", "plugins/RealmCore/data.db"));
        if (!db.exists()) { lastStatus = "databáze RealmCore nenalezena"; return; }
        JsonArray auctions = new JsonArray();
        JsonArray prices = new JsonArray();
        long now = System.currentTimeMillis();
        Properties props = new Properties();
        props.setProperty("open_mode", "1"); // SQLITE_OPEN_READONLY
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db.getAbsolutePath(), props)) {
            try (Statement st = c.createStatement()) { st.execute("PRAGMA busy_timeout = 3000"); } catch (SQLException ignored) { }
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT id, seller, seller_name, item, price, created, expires, status FROM auctions")) {
                while (rs.next()) {
                    String status = String.valueOf(rs.getString("status")).toUpperCase(Locale.ROOT);
                    statuses.add(status);
                    long expires = rs.getLong("expires");
                    long expMs = expires < 100000000000L ? expires * 1000 : expires;
                    if (DONE.contains(status) || expMs < now) continue;
                    JsonObject o = new JsonObject();
                    o.addProperty("id", rs.getLong("id"));
                    o.addProperty("seller", rs.getString("seller_name"));
                    o.addProperty("price", rs.getLong("price"));
                    long created = rs.getLong("created");
                    o.addProperty("created", created < 100000000000L ? created : created / 1000);
                    o.addProperty("expires", expMs / 1000);
                    describe(o, rs.getBytes("item"));
                    auctions.add(o);
                }
            }
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT id, price, updated FROM investment_prices")) {
                while (rs.next()) {
                    JsonObject o = new JsonObject();
                    o.addProperty("id", rs.getString("id"));
                    o.addProperty("price", Math.round(rs.getDouble("price") * 100) / 100.0);
                    long u = rs.getLong("updated");
                    o.addProperty("updated", u < 100000000000L ? u : u / 1000);
                    prices.add(o);
                }
            } catch (SQLException e) { getLogger().fine("investment_prices: " + e.getMessage()); }
        } catch (Throwable e) {
            lastStatus = "chyba DB: " + e.getMessage();
            getLogger().warning("WylMarket DB: " + e.getMessage());
            return;
        }
        // názvy a rozsahy surovin z configu RealmCore
        JsonObject res = new JsonObject();
        try {
            YamlConfiguration rc = YamlConfiguration.loadConfiguration(new File(getDataFolder().getParentFile(), "RealmCore/config.yml"));
            var sec = rc.getConfigurationSection("investments.resources");
            if (sec != null) for (String k : sec.getKeys(false)) {
                JsonObject r = new JsonObject();
                r.addProperty("name", PlainTextComponentSerializer.plainText().serialize(MiniMessage.miniMessage().deserialize(sec.getString(k + ".display", k))));
                r.addProperty("material", sec.getString(k + ".material", "").toLowerCase(Locale.ROOT));
                r.addProperty("min", sec.getDouble(k + ".min-price")); r.addProperty("max", sec.getDouble(k + ".max-price"));
                res.add(k, r);
            }
        } catch (Throwable ignored) { }
        JsonArray buyback = buyback();
        JsonObject body = new JsonObject();
        body.add("buyback", buyback);
        body.add("auctions", auctions);
        body.add("prices", prices);
        body.add("resources", res);
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(webUrl + "?action=market")).timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json").header("X-Wyl-Secret", webSecret).header("User-Agent", "WylMarket/1.0")
                    .POST(HttpRequest.BodyPublishers.ofString(new Gson().toJson(body), StandardCharsets.UTF_8)).build();
            HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            lastStatus = "OK " + auctions.size() + " aukcí, " + buyback.size() + " výkupů, " + prices.size() + " surovin (HTTP " + r.statusCode() + ")";
            if (r.statusCode() == 200 && r.body().startsWith("{")) notifyPlayers(JsonParser.parseString(r.body()).getAsJsonObject());
        } catch (Exception e) { lastStatus = "web: " + e.getMessage(); }
    }

    private void describe(JsonObject o, byte[] blob) {
        describeItem(o, toItem(blob));
    }

    private static ItemStack toItem(byte[] blob) {
        ItemStack it = null;
        try { it = ItemStack.deserializeBytes(blob); } catch (Throwable ignored) { }
        if (it == null) {
            try (org.bukkit.util.io.BukkitObjectInputStream in = new org.bukkit.util.io.BukkitObjectInputStream(new java.io.ByteArrayInputStream(blob))) {
                Object x = in.readObject(); if (x instanceof ItemStack s) it = s;
            } catch (Throwable ignored) { }
        }
        return it;
    }

    private void describeItem(JsonObject o, ItemStack it) {
        if (it == null) { o.addProperty("material", "unknown"); o.addProperty("name", "Předmět"); o.addProperty("amount", 1); return; }
        o.addProperty("material", it.getType().getKey().getKey());
        o.addProperty("amount", it.getAmount());
        String name;
        try { name = PlainTextComponentSerializer.plainText().serialize(it.effectiveName()); } catch (Throwable t) { name = it.getType().name(); }
        o.addProperty("name", name.length() > 60 ? name.substring(0, 60) : name);
        ItemMeta m = it.getItemMeta();
        if (m != null) {
            boolean custom = m.hasDisplayName() || m.hasCustomModelData() || m.hasItemModel();
            o.addProperty("custom", custom);
            try {   // skin z ItemsAdderu – web podle toho najde texturu v resource packu
                if (m.hasCustomModelDataComponent()) {
                    var f = m.getCustomModelDataComponent().getFloats();
                    if (!f.isEmpty()) o.addProperty("cmd", Math.round(f.get(0)));
                }
            } catch (Throwable ignored) { }
            JsonArray en = new JsonArray();
            Map<Enchantment, Integer> map = new LinkedHashMap<>(m.getEnchants());
            if (m instanceof org.bukkit.inventory.meta.EnchantmentStorageMeta es) map.putAll(es.getStoredEnchants());
            for (Map.Entry<Enchantment, Integer> e : map.entrySet()) en.add(e.getKey().getKey().getKey() + " " + e.getValue());
            if (!en.isEmpty()) o.add("ench", en);
        }
    }

    /** Výkupy z hráčských shopů (PlayerShops): co majitelé shopů vykupují a za kolik. */
    private JsonArray buyback() {
        JsonArray out = new JsonArray();
        File dir = new File(getDataFolder().getParentFile(), "PlayerShops/shops");
        File[] files = dir.listFiles((d, n) -> n.endsWith(".yml"));
        if (files == null) return out;
        for (File f : files) {
            try {
                YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
                if (!y.getBoolean("purchased", true)) continue;
                String owner = y.getString("owner-name", "?");
                var secs = y.getConfigurationSection("sections");
                if (secs != null) for (String sk : secs.getKeys(false)) {
                    var items = secs.getConfigurationSection(sk + ".items");
                    if (items == null) continue;
                    String secName = PlainTextComponentSerializer.plainText().serialize(
                            net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacyAmpersand().deserialize(secs.getString(sk + ".display-name", sk)));
                    for (String slot : items.getKeys(false)) {
                        double bp = items.getDouble(slot + ".buy-price", -1);
                        if (bp <= 0) continue;
                        ItemStack it = items.getItemStack(slot + ".item");
                        if (it == null) continue;
                        JsonObject o = new JsonObject();
                        o.addProperty("owner", owner);
                        o.addProperty("price", Math.round(bp * 100) / 100.0);
                        o.addProperty("qty", 1);
                        o.addProperty("where", "shop");
                        o.addProperty("section", secName);
                        o.addProperty("sk", java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(sk.getBytes(StandardCharsets.UTF_8)));
                        try { o.addProperty("slot", Integer.parseInt(slot)); } catch (NumberFormatException ignored) { }
                        describeItem(o, it);
                        o.addProperty("amount", 1);
                        out.add(o);
                    }
                }
                var chests = y.getConfigurationSection("chest-shops");
                if (chests != null) for (String ck : chests.getKeys(false)) {
                    if (ck.startsWith("orphan")) continue;
                    double bp = chests.getDouble(ck + ".buy-price", -1);
                    if (bp <= 0) continue;
                    ItemStack it = chests.getItemStack(ck + ".item");
                    if (it == null) continue;
                    JsonObject o = new JsonObject();
                    o.addProperty("owner", owner);
                    int q = Math.max(1, chests.getInt(ck + ".quantity", 1));
                    o.addProperty("price", Math.round(bp * 100) / 100.0);
                    o.addProperty("qty", q);
                    o.addProperty("where", "chest");
                    describeItem(o, it);
                    o.addProperty("amount", q);
                    out.add(o);
                }
            } catch (Throwable e) { getLogger().fine("PlayerShops " + f.getName() + ": " + e.getMessage()); }
            if (out.size() >= 500) break;
        }
        return out;
    }

    private void notifyPlayers(JsonObject resp) {
        if (!resp.has("notify")) return;
        JsonArray arr = resp.getAsJsonArray("notify");
        List<String[]> list = new ArrayList<>();
        for (JsonElement e : arr) {
            JsonObject o = e.getAsJsonObject();
            list.add(new String[]{o.get("nick").getAsString(), o.get("text").getAsString()});
        }
        Bukkit.getScheduler().runTask(this, () -> {
            for (String[] n : list) {
                Player p = Bukkit.getPlayerExact(n[0]);
                if (p == null) continue;
                String txt = n[1].replace("<", "‹");
                p.sendMessage(MiniMessage.miniMessage().deserialize("<gradient:#ffd54a:#e8902a><b>Aukce</b></gradient> <dark_gray>»</dark_gray> <white>🔔 " + txt
                        + " <click:run_command:'/ah'><hover:show_text:'<gray>Otevřít aukce'><#ffd54a><u>Otevřít /ah</u></#ffd54a></hover></click>"));
            }
        });
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (!s.hasPermission("wylmarket.admin")) return true;
        if (a.length > 0 && a[0].equalsIgnoreCase("sync")) { Bukkit.getScheduler().runTaskAsynchronously(this, this::sync); s.sendMessage("Synchronizuji…"); return true; }
        s.sendMessage("WylMarket: " + lastStatus + " | stavy aukcí v DB: " + statuses);
        return true;
    }
}
