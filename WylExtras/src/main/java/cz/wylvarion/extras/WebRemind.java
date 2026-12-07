package cz.wylvarion.extras;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Připomínka v chatu: kdo dnes ještě netočil kolo štěstí na webu, tomu to občas připomene
 * (seznam „už točil“ si bere z webu přes mc-sync.php?action=wheelspun).
 */
public class WebRemind {
    private final WylExtras pl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private int taskId = -1;

    public WebRemind(WylExtras pl) { this.pl = pl; }

    public void start() {
        stop();
        if (!pl.getConfig().getBoolean("web-remind.wheel.enabled", true)) return;
        long period = Math.max(5, pl.getConfig().getInt("web-remind.wheel.minutes", 30)) * 60L * 20L;
        taskId = Bukkit.getScheduler().runTaskTimerAsynchronously(pl, this::check, 20L * 120, period).getTaskId();
    }

    public void stop() {
        if (taskId != -1) Bukkit.getScheduler().cancelTask(taskId);
        taskId = -1;
    }

    private void check() {
        File f = new File(pl.getDataFolder().getParentFile(), "WylWeb/config.yml");
        if (!f.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        String url = y.getString("url", "https://wylvarion.cz/api/mc-sync.php");
        String secret = y.getString("secret", "");
        if (secret == null || secret.length() < 24) return;
        Set<String> spun = new HashSet<>();
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url + (url.contains("?") ? "&" : "?") + "action=wheelspun"))
                    .timeout(Duration.ofSeconds(10)).header("X-Wyl-Secret", secret).header("User-Agent", "WylExtras")
                    .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
            HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200) return;
            JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
            JsonArray a = o.getAsJsonArray("spun");
            if (a != null) for (JsonElement e : a) spun.add(e.getAsString().toLowerCase(Locale.ROOT));
        } catch (Exception e) {
            return; // web nedostupný – tentokrát nic
        }
        String link = pl.getConfig().getString("web-remind.wheel.url", "https://wylvarion.cz/#akce");
        Bukkit.getScheduler().runTask(pl, () -> {
            Component msg = pl.msg("<#ffd54a>🎡 Dnes jsi ještě netočil <b>kolo štěstí</b> na webu! <white><u>Klikni a zatoč</u></white> <gray>– každý den zdarma.")
                    .clickEvent(ClickEvent.openUrl(link))
                    .hoverEvent(HoverEvent.showText(Component.text(link)));
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (spun.contains(p.getName().toLowerCase(Locale.ROOT))) continue;
                if (p.getTicksLived() < 20 * 120) continue; // čerstvě připojeným dáme chvíli klid
                p.sendMessage(msg);
            }
        });
    }
}
