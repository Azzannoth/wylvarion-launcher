package cz.wylvarion.extras;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Hlídá odchody členů z Discordu (porovnává seznam členů každých pár minut) a hlásí je
 * do soukromého kanálu, který vidí jen majitel serveru. Kanál si při prvním spuštění sám vytvoří.
 * Token bota se bere z plugins/DiscordSRV/config.yml, nikam se nekopíruje.
 */
public class DiscordLeaves {
    private static final String API = "https://discord.com/api/v10";
    private static final ZoneId PRAGUE = ZoneId.of("Europe/Prague");
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("d. M. yyyy HH:mm").withZone(PRAGUE);
    private static final long DISCORD_EPOCH = 1420070400000L;

    private final WylExtras pl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private final Gson gson = new Gson();
    private int taskId = -1;
    private volatile boolean running;

    public DiscordLeaves(WylExtras pl) { this.pl = pl; }

    public void start() {
        stop();
        if (!pl.getConfig().getBoolean("discord-leaves.enabled", true)) return;
        long period = Math.max(1, pl.getConfig().getInt("discord-leaves.check-minutes", 2)) * 60L * 20L;
        taskId = Bukkit.getScheduler().runTaskTimerAsynchronously(pl, this::check, 20L * 30, period).getTaskId();
    }

    public void stop() {
        if (taskId != -1) Bukkit.getScheduler().cancelTask(taskId);
        taskId = -1;
    }

    public void checkNow() { Bukkit.getScheduler().runTaskAsynchronously(pl, this::check); }

    private String token() {
        File f = new File(pl.getDataFolder().getParentFile(), "DiscordSRV/config.yml");
        if (!f.exists()) return null;
        String t = YamlConfiguration.loadConfiguration(f).getString("BotToken", "");
        return t == null || t.length() < 50 ? null : t.trim();
    }

    private synchronized void check() {
        if (running) return;
        running = true;
        try { doCheck(); }
        catch (Exception e) { pl.getLogger().warning("Discord odchody: " + e.getMessage()); }
        finally { running = false; }
    }

    private void doCheck() throws Exception {
        String guild = pl.getConfig().getString("discord-leaves.guild-id", pl.getConfig().getString("discord-events.guild-id", ""));
        String token = token();
        if (guild == null || guild.isBlank() || token == null) return;

        File df = new File(pl.getDataFolder(), "discord-leaves.yml");
        YamlConfiguration data = YamlConfiguration.loadConfiguration(df);
        String channel = pl.getConfig().getString("discord-leaves.channel-id", "");
        if (channel == null || channel.isBlank()) channel = data.getString("channel", "");
        if (channel.isBlank()) {
            channel = createChannel(guild, token);
            if (channel == null) return;
            data.set("channel", channel);
            data.save(df);
        }

        // aktuální členové
        Map<String, JsonObject> now = new HashMap<>();
        String after = "0";
        for (int page = 0; page < 50; page++) {
            HttpResponse<String> r = call("GET", "/guilds/" + guild + "/members?limit=1000&after=" + after, null, token);
            if (r.statusCode() != 200) {
                pl.getLogger().warning("Discord odchody: nejde načíst členy (HTTP " + r.statusCode() + "). Zapni u bota „Server Members Intent“ v Discord Developer Portalu.");
                return;
            }
            JsonArray arr = JsonParser.parseString(r.body()).getAsJsonArray();
            for (JsonElement el : arr) {
                JsonObject m = el.getAsJsonObject();
                JsonObject u = m.getAsJsonObject("user");
                if (u == null) continue;
                String id = str(u, "id");
                JsonObject s = new JsonObject();
                s.addProperty("u", str(u, "username"));
                String nick = str(m, "nick");
                if (nick.isEmpty()) nick = str(u, "global_name");
                s.addProperty("n", nick.isEmpty() ? str(u, "username") : nick);
                s.addProperty("j", str(m, "joined_at"));
                s.addProperty("b", u.has("bot") && !u.get("bot").isJsonNull() && u.get("bot").getAsBoolean());
                s.add("r", m.has("roles") ? m.getAsJsonArray("roles") : new JsonArray());
                now.put(id, s);
                after = id;
            }
            if (arr.size() < 1000) break;
        }
        if (now.isEmpty()) return;

        File sf = new File(pl.getDataFolder(), "discord-members.json");
        Map<String, JsonObject> prev = new HashMap<>();
        boolean first = !sf.exists();
        if (!first) {
            JsonObject o = JsonParser.parseString(Files.readString(sf.toPath(), StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : o.entrySet()) prev.put(e.getKey(), e.getValue().getAsJsonObject());
        }
        // ochrana proti chybné odpovědi API (nikdy neodejde přes polovinu serveru najednou)
        if (!first && now.size() < prev.size() / 2) return;

        JsonObject save = new JsonObject();
        for (Map.Entry<String, JsonObject> e : now.entrySet()) save.add(e.getKey(), e.getValue());
        Files.writeString(sf.toPath(), gson.toJson(save), StandardCharsets.UTF_8);

        if (first) {
            post(channel, token, embed("🛰️ Sledování odchodů je zapnuté",
                    "Odteď sem budu psát každého, kdo opustí Discord – kdy, jak dlouho byl členem, jaké měl role a jestli odešel sám, nebo byl vyhozen či zabanován.\n\nAktuálně členů: **" + now.size() + "**", 0x7c5cff, List.of()));
            return;
        }

        List<String> left = new ArrayList<>();
        for (String id : prev.keySet()) if (!now.containsKey(id)) left.add(id);
        List<String> joined = new ArrayList<>();
        for (String id : now.keySet()) if (!prev.containsKey(id)) joined.add(id);
        if (left.isEmpty() && (joined.isEmpty() || !pl.getConfig().getBoolean("discord-leaves.show-joins", false))) return;

        Map<String, String> roleNames = roles(guild, token);
        Map<String, String[]> audit = left.isEmpty() ? Map.of() : audit(guild, token);

        for (String id : left) {
            JsonObject s = prev.get(id);
            List<String[]> fields = new ArrayList<>();
            String joinedAt = str(s, "j");
            if (!joinedAt.isEmpty()) {
                try {
                    Instant j = Instant.parse(joinedAt);
                    long days = Duration.between(j, Instant.now()).toDays();
                    fields.add(new String[]{"Členem od", FMT.format(j) + " (" + days + " " + (days == 1 ? "den" : days >= 2 && days <= 4 ? "dny" : "dní") + ")"});
                } catch (Exception ignored) { }
            }
            StringBuilder rs = new StringBuilder();
            if (s.has("r")) for (JsonElement r : s.getAsJsonArray("r")) {
                String n = roleNames.get(r.getAsString());
                if (n != null) { if (rs.length() > 0) rs.append(", "); rs.append(n); }
            }
            fields.add(new String[]{"Role", rs.length() == 0 ? "žádné" : rs.length() > 900 ? rs.substring(0, 900) + "…" : rs.toString()});
            String[] a = audit.get(id);
            String how = a == null ? "🚶 Odešel sám" : a[0].equals("ban") ? "🔨 Zabanován – " + a[1] : "👢 Vyhozen – " + a[1];
            fields.add(new String[]{"Jak", how});
            fields.add(new String[]{"Kdy", FMT.format(Instant.now()) + " (zjištěno do " + pl.getConfig().getInt("discord-leaves.check-minutes", 2) + " min)"});
            String desc = "**" + esc(str(s, "n")) + "** (`" + esc(str(s, "u")) + "`)\n<@" + id + "> · ID `" + id + "`" + (s.has("b") && s.get("b").getAsBoolean() ? "\n🤖 bot" : "");
            post(channel, token, embed("📤 Odešel z Discordu", desc, a == null ? 0xe67e22 : 0xe74c3c, fields));
        }
        if (pl.getConfig().getBoolean("discord-leaves.show-joins", false)) {
            for (String id : joined) {
                JsonObject s = now.get(id);
                post(channel, token, embed("📥 Přišel na Discord", "**" + esc(str(s, "n")) + "** (`" + esc(str(s, "u")) + "`)\n<@" + id + ">", 0x2ecc71, List.of()));
            }
        }
    }

    private String createChannel(String guild, String token) throws Exception {
        HttpResponse<String> g = call("GET", "/guilds/" + guild, null, token);
        HttpResponse<String> me = call("GET", "/users/@me", null, token);
        if (g.statusCode() != 200 || me.statusCode() != 200) return null;
        String owner = str(JsonParser.parseString(g.body()).getAsJsonObject(), "owner_id");
        String bot = str(JsonParser.parseString(me.body()).getAsJsonObject(), "id");
        JsonObject body = new JsonObject();
        body.addProperty("name", pl.getConfig().getString("discord-leaves.channel-name", "🚪・odchody"));
        body.addProperty("type", 0);
        body.addProperty("topic", "Kdo a kdy opustil Discord Wylvarionu. Vidí jen majitel.");
        JsonArray ow = new JsonArray();
        ow.add(overwrite(guild, 0, "0", "1024"));                       // @everyone – nevidí
        ow.add(overwrite(owner, 1, String.valueOf(1024 | 65536), "0")); // majitel – vidí a čte historii
        ow.add(overwrite(bot, 1, String.valueOf(1024 | 2048 | 16384 | 65536), "0")); // bot – píše embedy
        body.add("permission_overwrites", ow);
        HttpResponse<String> r = call("POST", "/guilds/" + guild + "/channels", body.toString(), token);
        if (r.statusCode() / 100 != 2) {
            pl.getLogger().warning("Discord odchody: nejde vytvořit kanál (HTTP " + r.statusCode() + "): " + shorten(r.body()));
            return null;
        }
        String id = str(JsonParser.parseString(r.body()).getAsJsonObject(), "id");
        pl.getLogger().info("Discord odchody: vytvořen soukromý kanál " + id);
        return id;
    }

    private JsonObject overwrite(String id, int type, String allow, String deny) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id); o.addProperty("type", type); o.addProperty("allow", allow); o.addProperty("deny", deny);
        return o;
    }

    private Map<String, String> roles(String guild, String token) {
        Map<String, String> m = new HashMap<>();
        try {
            HttpResponse<String> r = call("GET", "/guilds/" + guild + "/roles", null, token);
            if (r.statusCode() == 200) for (JsonElement el : JsonParser.parseString(r.body()).getAsJsonArray()) {
                JsonObject o = el.getAsJsonObject();
                if (!"@everyone".equals(str(o, "name"))) m.put(str(o, "id"), str(o, "name"));
            }
        } catch (Exception ignored) { }
        return m;
    }

    /** Vyhození (20) a bany (22) za posledních 20 minut: target -> [typ, kdo + důvod]. */
    private Map<String, String[]> audit(String guild, String token) {
        Map<String, String[]> m = new HashMap<>();
        try {
            HttpResponse<String> r = call("GET", "/guilds/" + guild + "/audit-logs?limit=50", null, token);
            if (r.statusCode() != 200) return m;
            JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
            Map<String, String> users = new HashMap<>();
            if (o.has("users")) for (JsonElement u : o.getAsJsonArray("users")) users.put(str(u.getAsJsonObject(), "id"), str(u.getAsJsonObject(), "username"));
            long limit = System.currentTimeMillis() - 20 * 60_000L;
            for (JsonElement el : o.getAsJsonArray("audit_log_entries")) {
                JsonObject e = el.getAsJsonObject();
                int t = e.get("action_type").getAsInt();
                if (t != 20 && t != 22) continue;
                long ts = (Long.parseLong(str(e, "id")) >> 22) + DISCORD_EPOCH;
                if (ts < limit) continue;
                String target = str(e, "target_id");
                if (m.containsKey(target)) continue;
                String by = users.getOrDefault(str(e, "user_id"), "?");
                String reason = str(e, "reason");
                m.put(target, new String[]{t == 22 ? "ban" : "kick", by + (reason.isEmpty() ? "" : " (" + shorten(reason) + ")")});
            }
        } catch (Exception ignored) { }
        return m;
    }

    private JsonObject embed(String title, String desc, int color, List<String[]> fields) {
        JsonObject e = new JsonObject();
        e.addProperty("title", title);
        e.addProperty("description", desc);
        e.addProperty("color", color);
        e.addProperty("timestamp", Instant.now().toString());
        JsonArray fs = new JsonArray();
        for (String[] f : fields) {
            JsonObject o = new JsonObject();
            o.addProperty("name", f[0]); o.addProperty("value", f[1]); o.addProperty("inline", !f[0].equals("Role"));
            fs.add(o);
        }
        if (!fs.isEmpty()) e.add("fields", fs);
        return e;
    }

    private void post(String channel, String token, JsonObject embed) throws Exception {
        JsonObject msg = new JsonObject();
        JsonArray es = new JsonArray(); es.add(embed);
        msg.add("embeds", es);
        JsonObject am = new JsonObject(); am.add("parse", new JsonArray());
        msg.add("allowed_mentions", am);
        HttpResponse<String> r = call("POST", "/channels/" + channel + "/messages", msg.toString(), token);
        if (r.statusCode() / 100 != 2) pl.getLogger().warning("Discord odchody: zpráva neodešla (HTTP " + r.statusCode() + "): " + shorten(r.body()));
    }

    private HttpResponse<String> call(String method, String path, String json, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(API + path)).timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bot " + token)
                .header("User-Agent", "DiscordBot (https://wylvarion.cz, 1.0)");
        if (json != null) b.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        else b.method(method, HttpRequest.BodyPublishers.noBody());
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() == 429) { Thread.sleep(3000); r = http.send(b.build(), HttpResponse.BodyHandlers.ofString()); }
        return r;
    }


    /** Smaže v kanálu všechny zprávy (i embedy botů), které obsahují daný text. */
    public void purge(org.bukkit.command.CommandSender s, String channel, String needle) {
        Bukkit.getScheduler().runTaskAsynchronously(pl, () -> {
            String token = token();
            if (token == null) { s.sendMessage("§cChybí token bota."); return; }
            String n = needle.toLowerCase(Locale.ROOT);
            int found = 0, deleted = 0, scanned = 0;
            String before = null;
            try {
                for (int page = 0; page < 100; page++) {
                    HttpResponse<String> r = call("GET", "/channels/" + channel + "/messages?limit=100" + (before == null ? "" : "&before=" + before), null, token);
                    if (r.statusCode() != 200) { s.sendMessage("§cDiscord: HTTP " + r.statusCode() + " " + shorten(r.body())); break; }
                    JsonArray arr = JsonParser.parseString(r.body()).getAsJsonArray();
                    if (arr.isEmpty()) break;
                    for (JsonElement el : arr) {
                        JsonObject m = el.getAsJsonObject();
                        scanned++;
                        before = str(m, "id");
                        if (!m.toString().toLowerCase(Locale.ROOT).contains(n)) continue;
                        found++;
                        HttpResponse<String> d = call("DELETE", "/channels/" + channel + "/messages/" + str(m, "id"), null, token);
                        if (d.statusCode() / 100 == 2) deleted++;
                        Thread.sleep(400);
                    }
                    if (arr.size() < 100) break;
                }
            } catch (Exception e) { s.sendMessage("§cChyba: " + e.getMessage()); }
            s.sendMessage("§aProhledáno " + scanned + " zpráv, nalezeno " + found + ", smazáno " + deleted + ".");
            pl.getLogger().info("Discord purge '" + needle + "' v " + channel + ": prohledáno " + scanned + ", smazáno " + deleted + "/" + found);
        });
    }

    private static String str(JsonObject o, String k) { return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; }
    private static String shorten(String s) { return s == null ? "" : s.length() > 200 ? s.substring(0, 200) : s; }
    private static String esc(String s) { return s.replaceAll("([*_`~|>])", "\\\\$1"); }
}
