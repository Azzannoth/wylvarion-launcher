package cz.wylvarion.elytra;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;

import java.util.*;

/** Trať: svět, start a kruhy v pořadí + nejlepší výsledky hráčů. */
public final class Track {
    public final String id;
    public String displayName;
    public String world;
    public Location start;
    public final List<Ring> rings = new ArrayList<>();
    public boolean enabled = true;
    /** uuid -> nejlepší výsledek */
    public final Map<UUID, Result> best = new HashMap<>();

    public Track(String id) { this.id = id; this.displayName = id; }

    public World world() { return world == null ? null : Bukkit.getWorld(world); }

    public static final class Result implements Comparable<Result> {
        public final UUID uuid; public final String name; public final int points; public final long millis; public final boolean finished; public final long when;
        public Result(UUID uuid, String name, int points, long millis, boolean finished, long when) {
            this.uuid = uuid; this.name = name; this.points = points; this.millis = millis; this.finished = finished; this.when = when;
        }
        /** lepší = víc bodů, při shodě rychlejší čas */
        @Override public int compareTo(Result o) {
            if (points != o.points) return Integer.compare(o.points, points);
            return Long.compare(millis, o.millis);
        }
    }

    public List<Result> top(int n) {
        List<Result> l = new ArrayList<>(best.values());
        Collections.sort(l);
        return l.subList(0, Math.min(n, l.size()));
    }

    public void save(ConfigurationSection s) {
        s.set("name", displayName); s.set("world", world); s.set("enabled", enabled);
        if (start != null) {
            s.set("start.x", start.getX()); s.set("start.y", start.getY()); s.set("start.z", start.getZ());
            s.set("start.yaw", start.getYaw()); s.set("start.pitch", start.getPitch());
        } else s.set("start", null);
        s.set("rings", null);
        for (int i = 0; i < rings.size(); i++) rings.get(i).save(s.createSection("rings." + i));
        s.set("best", null);
        for (Result r : best.values()) {
            ConfigurationSection b = s.createSection("best." + r.uuid);
            b.set("name", r.name); b.set("points", r.points); b.set("millis", r.millis); b.set("finished", r.finished); b.set("when", r.when);
        }
    }

    public static Track load(String id, ConfigurationSection s) {
        Track t = new Track(id);
        t.displayName = s.getString("name", id);
        t.world = s.getString("world");
        t.enabled = s.getBoolean("enabled", true);
        if (s.isConfigurationSection("start")) {
            t.start = new Location(t.world(), s.getDouble("start.x"), s.getDouble("start.y"), s.getDouble("start.z"),
                    (float) s.getDouble("start.yaw"), (float) s.getDouble("start.pitch"));
        }
        ConfigurationSection rs = s.getConfigurationSection("rings");
        if (rs != null) {
            List<String> keys = new ArrayList<>(rs.getKeys(false));
            keys.sort(Comparator.comparingInt(k -> { try { return Integer.parseInt(k); } catch (Exception e) { return 9999; } }));
            for (String k : keys) t.rings.add(Ring.load(rs.getConfigurationSection(k)));
        }
        ConfigurationSection bs = s.getConfigurationSection("best");
        if (bs != null) for (String k : bs.getKeys(false)) {
            try {
                ConfigurationSection b = bs.getConfigurationSection(k);
                UUID u = UUID.fromString(k);
                t.best.put(u, new Result(u, b.getString("name", "?"), b.getInt("points"), b.getLong("millis"), b.getBoolean("finished"), b.getLong("when")));
            } catch (Exception ignored) { }
        }
        return t;
    }
}
