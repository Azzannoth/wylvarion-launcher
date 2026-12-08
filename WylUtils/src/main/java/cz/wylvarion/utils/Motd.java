package cz.wylvarion.utils;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Náhodné MOTD v seznamu serverů (MiniMessage). Při prvním startu převezme MOTD z MiniMOTD/main.conf. */
public class Motd implements Listener {
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private final WylUtils pl;
    private final List<String[]> motds = new ArrayList<>();
    private boolean enabled = true;
    private int maxPlayers = -1;

    public Motd(WylUtils pl) { this.pl = pl; }

    public void load() {
        File f = new File(pl.getDataFolder(), "motd.yml");
        if (!f.exists()) migrate(f);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        enabled = y.getBoolean("enabled", true);
        maxPlayers = y.getInt("max-players", -1);
        motds.clear();
        for (Map<?, ?> m : y.getMapList("motds")) {
            Object a = m.get("line1"), b = m.get("line2");
            motds.add(new String[]{a == null ? "" : a.toString(), b == null ? "" : b.toString()});
        }
    }

    private void migrate(File f) {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("MOTD v seznamu serverů (MiniMessage). Každý ping se vybere náhodně jedno.",
                "Převzato z MiniMOTD/main.conf (originál zůstal). /wylutils reload po úpravě."));
        y.set("enabled", true);
        y.set("max-players", 50);
        List<Map<String, String>> list = new ArrayList<>();
        File conf = new File(pl.getDataFolder().getParentFile(), "MiniMOTD/main.conf");
        try {
            if (conf.exists()) {
                String t = Files.readString(conf.toPath(), StandardCharsets.UTF_8);
                Matcher mm = Pattern.compile("max-players\\s*=\\s*(\\d+)").matcher(t);
                if (mm.find()) y.set("max-players", Integer.parseInt(mm.group(1)));
                Matcher m = Pattern.compile("line1\\s*=\\s*\"((?:[^\"\\\\]|\\\\.)*)\"\\s*\\n\\s*line2\\s*=\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(t);
                while (m.find()) {
                    Map<String, String> e = new LinkedHashMap<>();
                    e.put("line1", m.group(1).replace("\\\"", "\""));
                    e.put("line2", m.group(2).replace("\\\"", "\""));
                    list.add(e);
                }
            }
        } catch (Exception e) { pl.getLogger().warning("MiniMOTD config se nepodařilo převzít: " + e.getMessage()); }
        if (list.isEmpty()) list.add(Map.of("line1", "<gradient:#5BC8FF:#A855F7><bold>WYLVARION</bold></gradient>", "line2", "<gray>play.wylvarion.cz"));
        y.set("motds", list);
        try { y.save(f); pl.getLogger().info("motd.yml vytvořen (" + list.size() + " MOTD z MiniMOTD)."); } catch (Exception e) { pl.getLogger().warning(e.getMessage()); }
    }

    public int count() { return motds.size(); }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPing(PaperServerListPingEvent e) {
        if (!enabled || motds.isEmpty()) return;
        String[] m = motds.get(ThreadLocalRandom.current().nextInt(motds.size()));
        try { e.motd(MM.deserialize(m[0] + "<reset>\n" + m[1])); } catch (Exception ignored) { }
        if (maxPlayers > 0) e.setMaxPlayers(maxPlayers);
    }
}
