package cz.wylvarion.extras;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;

/**
 * Propisuje eventy z webu (api/events.php) do Discordu jako „Události serveru“
 * (Guild Scheduled Events) a nový event ohlásí odkazem v kanálu.
 * Token bota se bere z plugins/DiscordSRV/config.yml (BotToken), nikam se nekopíruje.
 * Mapování web id → discord id je v plugins/WylExtras/discord-events.yml.
 */
public class DiscordEvents {
    private static final String API = "https://discord.com/api/v10";
    private static final ZoneId PRAGUE = ZoneId.of("Europe/Prague");
    private static final DateTimeFormatter WEB = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final WylExtras pl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private int taskId = -1;
    private volatile boolean running;

    public DiscordEvents(WylExtras pl) { this.pl = pl; }

    public void start() {
        stop();
        if (!pl.getConfig().getBoolean("discord-events.enabled", true)) return;
        long period = Math.max(2, pl.getConfig().getInt("discord-events.sync-minutes", 5)) * 60L * 20L;
        taskId = Bukkit.getScheduler().runTaskTimerAsynchronously(pl, this::sync, 20L * 60, period).getTaskId();
    }

    public void stop() {
        if (taskId != -1) Bukkit.getScheduler().cancelTask(taskId);
        taskId = -1;
    }

    /** Ruční spuštění (/wx discordevents). */
    public void syncNow() { Bukkit.getScheduler().runTaskAsynchronously(pl, this::sync); }

    private String token() {
        File f = new File(pl.getDataFolder().getParentFile(), "DiscordSRV/config.yml");
        if (!f.exists()) return null;
        String t = YamlConfiguration.loadConfiguration(f).getString("BotToken", "");
        return t == null || t.length() < 50 ? null : t.trim();
    }

    private synchronized void sync() {
        if (running) return;
        running = true;
        try { doSync(); }
        catch (Exception e) { pl.getLogger().warning("Discord eventy: " + e.getMessage()); }
        finally { running = false; }
    }

    private void doSync() throws Exception {
        var cfg = pl.getConfig();
        String guild = cfg.getString("discord-events.guild-id", "");
        String token = token();
        if (guild == null || guild.isBlank() || token == null) return;
        String location = cfg.getString("discord-events.location", "play.wylvarion.cz");
        int defHours = Math.max(1, cfg.getInt("discord-events.default-hours", 2));
        String channel = cfg.getString("discord-events.announce-channel-id", "");
        String site = cfg.getString("discord-events.site", "https://wylvarion.cz/#eventy");

        HttpResponse<String> wr = http.send(HttpRequest.newBuilder(URI.create(cfg.getString("discord-events.events-url", "https://wylvarion.cz/api/events.php")))
                .timeout(Duration.ofSeconds(15)).header("User-Agent", "WylExtras").GET().build(), HttpResponse.BodyHandlers.ofString());
        if (wr.statusCode() != 200) return;
        JsonObject root = JsonParser.parseString(wr.body()).getAsJsonObject();
        JsonArray up = root.has("upcoming") && root.get("upcoming").isJsonArray() ? root.getAsJsonArray("upcoming") : new JsonArray();

        File df = new File(pl.getDataFolder(), "discord-events.yml");
        YamlConfiguration data = YamlConfiguration.loadConfiguration(df);
        boolean dirty = false;
        ZonedDateTime now = ZonedDateTime.now(PRAGUE);
        Set<String> seen = new HashSet<>();

        for (JsonElement el : up) {
            JsonObject e = el.getAsJsonObject();
            String id = str(e, "id");
            if (id.isEmpty()) continue;
            seen.add(id);
            ZonedDateTime start = parse(str(e, "event_date"));
            if (start == null) continue;
            ZonedDateTime end = parse(str(e, "end_date"));
            if (end == null || !end.isAfter(start)) end = start.plusHours(defHours);
            if (!end.isAfter(now)) continue;

            String emoji = str(e, "emoji");
            String title = str(e, "title").replaceAll("[\\u200B-\\u200F\\uFEFF\\u2060]", "").trim();
            String name = (emoji.isEmpty() || emoji.startsWith("img:") || emoji.length() > 8 ? "" : emoji + " ") + title;
            if (name.length() > 100) name = name.substring(0, 99) + "…";
            StringBuilder desc = new StringBuilder(str(e, "description"));
            JsonArray rewards = e.has("rewards") && e.get("rewards").isJsonArray() ? e.getAsJsonArray("rewards") : new JsonArray();
            if (!rewards.isEmpty()) {
                desc.append("\n\n🎁 Odměny: ");
                for (int i = 0; i < rewards.size(); i++) { if (i > 0) desc.append(", "); desc.append(rewards.get(i).getAsString()); }
            }
            desc.append("\n\n🌐 ").append(site).append("\n🎮 ").append(location);
            String d = desc.length() > 1000 ? desc.substring(0, 999) + "…" : desc.toString();

            String img = emoji.startsWith("img:") ? emoji.substring(4).replaceAll("[^A-Za-z0-9._-]", "") : "";
            String hash = sha(name + "|" + start + "|" + end + "|" + d + "|" + img);
            String path = "events." + id;
            String dId = data.getString(path + ".discord", "");
            boolean live = !start.isAfter(now);

            if (dId.isEmpty()) {
                if (live) continue; // Discord nedovolí vytvořit událost se začátkem v minulosti
                JsonObject body = body(name, d, start, end, location, true);
                addImage(body, img, cfg.getString("discord-events.image-base", "https://wylvarion.cz/assets/events/"));
                HttpResponse<String> r = call("POST", "/guilds/" + guild + "/scheduled-events", body.toString(), token);
                if (r.statusCode() / 100 == 2) {
                    String newId = JsonParser.parseString(r.body()).getAsJsonObject().get("id").getAsString();
                    data.set(path + ".discord", newId);
                    data.set(path + ".hash", hash);
                    dirty = true;
                    pl.getLogger().info("Discord eventy: vytvořena událost „" + title + "“");
                    if (channel != null && !channel.isBlank()) {
                        JsonObject msg = new JsonObject();
                        msg.addProperty("content", "📅 **Nový event:** " + name + "\n🕒 " + human(start) + " – " + human(end) + "\nhttps://discord.com/events/" + guild + "/" + newId);
                        JsonObject am = new JsonObject(); am.add("parse", new JsonArray()); msg.add("allowed_mentions", am);
                        call("POST", "/channels/" + channel + "/messages", msg.toString(), token);
                    }
                } else {
                    pl.getLogger().warning("Discord eventy: nepodařilo se vytvořit „" + title + "“ (" + r.statusCode() + ") " + shorten(r.body()));
                }
            } else if (!hash.equals(data.getString(path + ".hash", ""))) {
                // probíhající událost: začátek už měnit nejde, pošle se jen zbytek
                JsonObject body = body(name, d, start, end, location, !live);
                addImage(body, img, cfg.getString("discord-events.image-base", "https://wylvarion.cz/assets/events/"));
                HttpResponse<String> r = call("PATCH", "/guilds/" + guild + "/scheduled-events/" + dId, body.toString(), token);
                if (r.statusCode() / 100 == 2) { data.set(path + ".hash", hash); dirty = true; }
                else if (r.statusCode() == 404) { data.set(path, null); dirty = true; }
                else pl.getLogger().warning("Discord eventy: úprava „" + title + "“ selhala (" + r.statusCode() + ") " + shorten(r.body()));
            }
        }

        // event smazaný na webu → smazat i na Discordu (jen ty, které jsme sami vytvořili)
        ConfigurationSection ev = data.getConfigurationSection("events");
        if (ev != null && root.has("upcoming")) {
            for (String id : ev.getKeys(false)) {
                if (seen.contains(id)) continue;
                String dId = ev.getString(id + ".discord", "");
                if (!dId.isEmpty() && !isDone(root, id)) call("DELETE", "/guilds/" + guild + "/scheduled-events/" + dId, null, token);
                data.set("events." + id, null);
                dirty = true;
            }
        }
        if (dirty) data.save(df);
    }

    /** Event, který už proběhl, je v „done“ – ten na Discordu skončí sám, nemazat. */
    private static boolean isDone(JsonObject root, String id) {
        for (String k : new String[]{"done", "past"}) {
            if (!root.has(k) || !root.get(k).isJsonArray()) continue;
            for (JsonElement el : root.getAsJsonArray(k)) if (id.equals(str(el.getAsJsonObject(), "id"))) return true;
        }
        return false;
    }

    private static JsonObject body(String name, String desc, ZonedDateTime start, ZonedDateTime end, String location, boolean withStart) {
        JsonObject b = new JsonObject();
        b.addProperty("name", name);
        b.addProperty("description", desc);
        b.addProperty("privacy_level", 2);
        b.addProperty("entity_type", 3);
        JsonObject meta = new JsonObject(); meta.addProperty("location", location);
        b.add("entity_metadata", meta);
        if (withStart) b.addProperty("scheduled_start_time", start.toInstant().toString());
        b.addProperty("scheduled_end_time", end.toInstant().toString());
        return b;
    }

    private void addImage(JsonObject body, String img, String base) {
        if (img.isEmpty()) return;
        try {
            HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(base + img)).timeout(Duration.ofSeconds(15))
                    .header("User-Agent", "WylExtras").GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            if (r.statusCode() != 200 || r.body().length == 0 || r.body().length > 8_000_000) return;
            String l = img.toLowerCase();
            String mime = l.endsWith(".png") ? "image/png" : l.endsWith(".gif") ? "image/gif" : l.endsWith(".webp") ? "image/webp" : "image/jpeg";
            body.addProperty("image", "data:" + mime + ";base64," + java.util.Base64.getEncoder().encodeToString(r.body()));
        } catch (Exception ignored) { /* bez obrázku */ }
    }

    private HttpResponse<String> call(String method, String path, String json, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(API + path)).timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bot " + token)
                .header("User-Agent", "DiscordBot (https://wylvarion.cz, 1.0)");
        if (json != null) b.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        else b.method(method, HttpRequest.BodyPublishers.noBody());
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() == 429) { Thread.sleep(3000); r = http.send(b.build(), HttpResponse.BodyHandlers.ofString()); }
        return r;
    }

    private static ZonedDateTime parse(String s) {
        if (s == null || s.isBlank()) return null;
        try { return LocalDateTime.parse(s.trim().replace('T', ' ').substring(0, 19), WEB).atZone(PRAGUE); }
        catch (Exception e) {
            try { return LocalDateTime.parse(s.trim().replace('T', ' ').substring(0, 16) + ":00", WEB).atZone(PRAGUE); } catch (Exception e2) { return null; }
        }
    }

    private static String human(ZonedDateTime t) { return t.getDayOfMonth() + ". " + t.getMonthValue() + ". " + String.format("%02d:%02d", t.getHour(), t.getMinute()); }
    private static String str(JsonObject o, String k) { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; }
    private static String shorten(String s) { return s == null ? "" : s.length() > 200 ? s.substring(0, 200) : s; }
    private static String sha(String s) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { return Integer.toHexString(s.hashCode()); }
    }
}
