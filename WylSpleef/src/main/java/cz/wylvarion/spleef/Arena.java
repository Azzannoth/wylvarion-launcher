package cz.wylvarion.spleef;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;

import java.util.*;

/** Aréna: lobby, spawny a podlaha = přesný seznam bloků (libovolný tvar, třeba kruh) s jejich původním stavem. */
final class Arena {
    final String id;
    String world;
    Location lobby;
    final List<Location> spawns = new ArrayList<>();
    /** klíč pozice -> původní block data (např. minecraft:snow_block) */
    final Map<Long, String> floor = new LinkedHashMap<>();
    Integer deathY;

    Arena(String id) { this.id = id; }

    World world() { return world == null ? null : Bukkit.getWorld(world); }

    static long key(int x, int y, int z) { return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF); }
    static int kx(long k) { return (int) (k >> 38) << 6 >> 6; }
    static int kz(long k) { return (int) ((k >> 12) & 0x3FFFFFF) << 6 >> 6; }
    static int ky(long k) { int y = (int) (k & 0xFFF); return y >= 2048 ? y - 4096 : y; }

    boolean isFloor(Block b) { return b.getWorld().getName().equals(world) && floor.containsKey(key(b.getX(), b.getY(), b.getZ())); }

    int minFloorY() { int m = Integer.MAX_VALUE; for (long k : floor.keySet()) m = Math.min(m, ky(k)); return m == Integer.MAX_VALUE ? 0 : m; }
    int maxFloorY() { int m = Integer.MIN_VALUE; for (long k : floor.keySet()) m = Math.max(m, ky(k)); return m == Integer.MIN_VALUE ? 0 : m; }

    double deathLine(int depth) { return deathY != null ? deathY : minFloorY() - depth; }

    /** vrátí podlahu do původního stavu; vrací počet obnovených bloků */
    int restore() {
        World w = world();
        if (w == null) return 0;
        int n = 0;
        Map<String, BlockData> cache = new HashMap<>();
        for (Map.Entry<Long, String> e : floor.entrySet()) {
            long k = e.getKey();
            int x = kx(k), y = ky(k), z = kz(k);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) w.getChunkAt(x >> 4, z >> 4);
            Block b = w.getBlockAt(x, y, z);
            BlockData d = cache.computeIfAbsent(e.getValue(), Bukkit::createBlockData);
            if (!b.getBlockData().matches(d)) { b.setBlockData(d, false); n++; }
        }
        return n;
    }

    void save(ConfigurationSection s) {
        s.set("world", world);
        s.set("death-y", deathY);
        if (lobby != null) s.set("lobby", loc(lobby)); else s.set("lobby", null);
        List<String> sp = new ArrayList<>();
        for (Location l : spawns) sp.add(loc(l));
        s.set("spawns", sp);
        Map<String, List<String>> byData = new LinkedHashMap<>();
        for (Map.Entry<Long, String> e : floor.entrySet()) {
            long k = e.getKey();
            byData.computeIfAbsent(e.getValue(), x -> new ArrayList<>()).add(kx(k) + "," + ky(k) + "," + kz(k));
        }
        s.set("floor", null);
        List<Map<String, Object>> fl = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : byData.entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("data", e.getKey());
            m.put("blocks", String.join(";", e.getValue()));
            fl.add(m);
        }
        s.set("floor", fl);
    }

    static Arena load(String id, ConfigurationSection s) {
        Arena a = new Arena(id);
        a.world = s.getString("world");
        a.deathY = s.contains("death-y") && s.get("death-y") != null ? s.getInt("death-y") : null;
        if (s.isString("lobby")) a.lobby = parse(a.world, s.getString("lobby"));
        for (String x : s.getStringList("spawns")) { Location l = parse(a.world, x); if (l != null) a.spawns.add(l); }
        for (Map<?, ?> m : s.getMapList("floor")) {
            String data = String.valueOf(m.get("data"));
            String blocks = String.valueOf(m.get("blocks"));
            if (blocks.isEmpty()) continue;
            for (String b : blocks.split(";")) {
                String[] p = b.split(",");
                if (p.length != 3) continue;
                try { a.floor.put(key(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])), data); } catch (Exception ignored) { }
            }
        }
        return a;
    }

    private static String loc(Location l) {
        return String.format(Locale.ROOT, "%.3f,%.3f,%.3f,%.1f,%.1f", l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch());
    }

    private static Location parse(String world, String s) {
        try {
            String[] p = s.split(",");
            return new Location(Bukkit.getWorld(world), Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]),
                    Float.parseFloat(p[3]), Float.parseFloat(p[4]));
        } catch (Exception e) { return null; }
    }
}
