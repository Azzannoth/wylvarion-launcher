package cz.wylvarion.extras;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Připravenost pluginů na novou verzi MC (/wx compat [verze]).
 * Na rozdíl od UpdateGuardu nekouká jen na štítek verze u autora, ale i do bajtkódu:
 *  ✔ autor už vydal verzi pro cílovou verzi (Modrinth, podle otisku souboru)
 *  🟡 štítek nemá, ale používá jen Paper/Bukkit API → nejspíš poběží bez updatu
 *  ✘ sahá na vnitřek serveru (NMS/CraftBukkit) nebo stojí na ProtocolLib/packetevents → čekat na update
 */
public class Compat {
    private static final Set<String> PROTOCOL = Set.of("geyser-spigot", "geyser", "floodgate", "viaversion", "viabackwards", "viarewind", "protocollib", "packetevents");
    // skládá se za běhu, aby tyhle řetězce nebyly v bajtkódu samotného WylExtras (jinak by sám sebe označil)
    private static final String NMS = String.join("/", "net", "minecraft", "");
    private static final String CB = String.join("/", "org", "bukkit", "craftbukkit");
    private static final String PLIB = String.join("/", "com", "comphenix", "protocol");
    private static final String PEV = String.join("/", "retrooper", "packetevents");
    private final WylExtras pl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private volatile boolean running;
    private int taskId = -1;

    public Compat(WylExtras pl) { this.pl = pl; }

    record Row(String name, String state, String why) {}

    public void start() {
        stop();
        if (!pl.getConfig().getBoolean("compat.enabled", true)) return;
        long hours = Math.max(1, pl.getConfig().getInt("compat.check-hours", 6));
        taskId = Bukkit.getScheduler().runTaskTimerAsynchronously(pl, () -> run(null, null), 20L * 90, hours * 3600L * 20L).getTaskId();
    }

    public void stop() { if (taskId != -1) Bukkit.getScheduler().cancelTask(taskId); taskId = -1; }

    public void runAsync(CommandSender to, String target) {
        Bukkit.getScheduler().runTaskAsynchronously(pl, () -> run(to, target));
    }

    private void run(CommandSender to, String targetArg) {
        if (running) { send(to, "<gray>Kontrola už běží, chvilku strpení…"); return; }
        running = true;
        try {
            String target = targetArg != null ? targetArg : pl.getConfig().getString("compat.target", "26.4");
            send(to, "<gray>Kontroluji pluginy pro <white>" + target + "</white>… (může to trvat pár desítek sekund)");
            File dir = pl.getDataFolder().getParentFile();
            File[] jars = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".jar"));
            if (jars == null) return;
            Map<String, File> byName = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (Plugin p : Bukkit.getPluginManager().getPlugins()) {
                try {
                    File f = new File(p.getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
                    if (f.isFile()) byName.put(p.getName(), f);
                } catch (Exception ignored) {}
            }
            // otisky → Modrinth
            Map<String, String> sha = new HashMap<>();
            for (Map.Entry<String, File> e : byName.entrySet()) sha.put(e.getKey(), sha1(e.getValue()));
            Set<String> ready = modrinthReady(sha, target);

            List<Row> rows = new ArrayList<>();
            for (Map.Entry<String, File> e : byName.entrySet()) {
                String n = e.getKey();
                if (ready.contains(n)) { rows.add(new Row(n, "ok", "")); continue; }
                if (PROTOCOL.contains(n.toLowerCase(Locale.ROOT))) { rows.add(new Row(n, "bad", "síťový protokol")); continue; }
                String why = scan(e.getValue());
                rows.add(new Row(n, why == null ? "api" : "bad", why == null ? "" : why));
            }
            long ok = rows.stream().filter(r -> r.state.equals("ok")).count();
            long api = rows.stream().filter(r -> r.state.equals("api")).count();
            List<Row> bad = rows.stream().filter(r -> r.state.equals("bad")).toList();

            List<String> out = new ArrayList<>();
            out.add("<gradient:#5BC8FF:#c084fc><b>Připravenost na MC " + target + "</b></gradient> <gray>(" + rows.size() + " pluginů)");
            out.add("<green>✔ " + ok + "</green> <gray>má verzi pro " + target + " · <yellow>🟡 " + api + "</yellow> jen API, nejspíš poběží · <red>✘ " + bad.size() + "</red> čeká na update");
            if (!bad.isEmpty()) {
                StringBuilder sb = new StringBuilder("<red>✘ Čekat na update:</red> <white>");
                for (int i = 0; i < bad.size(); i++) { if (i > 0) sb.append("<gray>, </gray>"); sb.append(bad.get(i).name).append(" <dark_gray>(").append(bad.get(i).why).append(")</dark_gray>"); }
                out.add(sb.toString());
            }
            if (ok > 0) out.add("<green>✔ Hotové:</green> <gray>" + String.join(", ", rows.stream().filter(r -> r.state.equals("ok")).map(Row::name).toList()));
            out.add("<yellow>🟡 Jen API:</yellow> <gray>" + String.join(", ", rows.stream().filter(r -> r.state.equals("api")).map(Row::name).toList()));
            out.add(bad.isEmpty() ? "<green>➜ Na " + target + " se dá přejít – ještě to vyzkoušej na testovacím serveru."
                    : "<gold>➜ Zatím nepřecházej – rozhodují hlavně ty ✘. Pluginy 🟡 ověř na testovacím serveru.");
            for (String s : out) send(to, s);
            if (to != null && !(to instanceof org.bukkit.command.ConsoleCommandSender)) for (String s : out) Bukkit.getConsoleSender().sendMessage(pl.msg(s));
        } catch (Exception ex) {
            send(to, "<red>Kontrola selhala: " + ex.getMessage());
        } finally { running = false; }
    }

    private void send(CommandSender to, String mini) {
        Bukkit.getScheduler().runTask(pl, () -> (to != null ? to : Bukkit.getConsoleSender()).sendMessage(pl.msg(mini)));
    }

    /** null = jen API; jinak důvod, proč čekat. */
    private static String scan(File jar) {
        boolean nms = false, pl = false, pe = false;
        try (JarFile jf = new JarFile(jar)) {
            byte[] buf = new byte[1 << 16];
            for (Enumeration<JarEntry> en = jf.entries(); en.hasMoreElements(); ) {
                JarEntry e = en.nextElement();
                String n = e.getName();
                if (!n.endsWith(".class") || n.startsWith(NMS) || n.startsWith(CB + "/")) continue;
                byte[] b;
                try (InputStream in = jf.getInputStream(e)) { b = in.readAllBytes(); }
                String t = new String(b, StandardCharsets.ISO_8859_1);
                if (!nms && (t.contains(NMS) || t.contains(CB))) nms = true;
                if (!pl && t.contains(PLIB)) pl = true;
                if (!pe && t.contains(PEV)) pe = true;
                if (nms) break;
            }
        } catch (Exception e) { return null; }
        if (nms) return "NMS";
        if (pl) return "ProtocolLib";
        if (pe) return "packetevents";
        return null;
    }

    /** Jména pluginů, které mají na Modrinthu verzi pro cílovou verzi MC. */
    private Set<String> modrinthReady(Map<String, String> sha, String target) {
        Set<String> ready = new HashSet<>();
        try {
            JsonObject body = new JsonObject();
            JsonArray hs = new JsonArray();
            sha.values().stream().filter(Objects::nonNull).forEach(hs::add);
            body.add("hashes", hs);
            body.addProperty("algorithm", "sha1");
            HttpResponse<String> r = http.send(req("https://api.modrinth.com/v2/version_files").header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200) return ready;
            JsonObject m = JsonParser.parseString(r.body()).getAsJsonObject();
            Map<String, String> projectToName = new HashMap<>();
            for (Map.Entry<String, String> e : sha.entrySet()) {
                if (e.getValue() == null || !m.has(e.getValue())) continue;
                projectToName.put(m.getAsJsonObject(e.getValue()).get("project_id").getAsString(), e.getKey());
            }
            String gv = URLEncoder.encode("[\"" + target + "\"]", StandardCharsets.UTF_8);
            String ld = URLEncoder.encode("[\"paper\",\"spigot\",\"bukkit\",\"purpur\",\"folia\"]", StandardCharsets.UTF_8);
            for (Map.Entry<String, String> e : projectToName.entrySet()) {
                try {
                    HttpResponse<String> v = http.send(req("https://api.modrinth.com/v2/project/" + e.getKey() + "/version?game_versions=" + gv + "&loaders=" + ld).GET().build(),
                            HttpResponse.BodyHandlers.ofString());
                    if (v.statusCode() == 200) {
                        JsonElement a = JsonParser.parseString(v.body());
                        if (a.isJsonArray() && !a.getAsJsonArray().isEmpty()) ready.add(e.getValue());
                    }
                    Thread.sleep(120);
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return ready;
    }

    private static HttpRequest.Builder req(String url) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).header("User-Agent", "wylvarion/WylExtras (wylvarion.cz)");
    }

    private static String sha1(File f) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(f.toPath()))); }
        catch (Exception e) { return null; }
    }
}
