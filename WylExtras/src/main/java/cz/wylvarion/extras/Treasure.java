package cz.wylvarion.extras;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.meta.FireworkMeta;

import java.time.DayOfWeek;
import java.time.ZonedDateTime;
import java.util.*;

/** Lov na poklad: zakopaná truhla, postupné nápovědy v chatu i na webu, kdo dřív najde, vyhraje. */
public final class Treasure implements Listener {
    private final WylExtras pl;
    private final Random rnd = new Random();
    private boolean active;
    private int x, y, z;
    private long started, endsAt;
    private final List<String> plan = new ArrayList<>();   // připravené nápovědy
    private final List<String[]> shown = new ArrayList<>(); // [epochSec, text]
    private String lastWinner; private long lastWonAt; private int lastX, lastZ;
    private String lastFired = "";
    private boolean searching;

    Treasure(WylExtras pl) { this.pl = pl; }

    void start() {
        ConfigurationSection d = pl.data().getConfigurationSection("treasure");
        if (d != null) {
            lastWinner = d.getString("lastWinner"); lastWonAt = d.getLong("lastWonAt");
            lastX = d.getInt("lastX"); lastZ = d.getInt("lastZ");
            lastFired = d.getString("lastFired", "");
            if (d.getBoolean("active")) {
                active = true; x = d.getInt("x"); y = d.getInt("y"); z = d.getInt("z");
                started = d.getLong("started"); endsAt = d.getLong("endsAt");
                plan.addAll(d.getStringList("plan"));
                for (String s : d.getStringList("shown")) { int i = s.indexOf('|'); shown.add(new String[]{s.substring(0, i), s.substring(i + 1)}); }
            }
        }
        Bukkit.getScheduler().runTaskTimer(pl, this::tick, 200L, 200L);
    }

    void shutdown() { save(); }

    private void save() {
        String b = "treasure.";
        pl.data().set(b + "active", active);
        pl.data().set(b + "x", x); pl.data().set(b + "y", y); pl.data().set(b + "z", z);
        pl.data().set(b + "started", started); pl.data().set(b + "endsAt", endsAt);
        pl.data().set(b + "plan", plan);
        List<String> sh = new ArrayList<>();
        for (String[] s : shown) sh.add(s[0] + "|" + s[1]);
        pl.data().set(b + "shown", sh);
        pl.data().set(b + "lastWinner", lastWinner); pl.data().set(b + "lastWonAt", lastWonAt);
        pl.data().set(b + "lastX", lastX); pl.data().set(b + "lastZ", lastZ);
        pl.data().set(b + "lastFired", lastFired);
        pl.saveData();
    }

    private static long now() { return System.currentTimeMillis() / 1000; }

    // ---------- plánovač ----------
    private void tick() {
        if (!pl.getConfig().getBoolean("treasure.enabled", true)) return;
        long t = now();
        if (active) {
            if (t >= endsAt) { expire(); return; }
            int every = Math.max(1, pl.getConfig().getInt("treasure.hint-every-minutes", 6)) * 60;
            int due = (int) Math.min(plan.size(), (t - started) / every + 1);
            while (shown.size() < due) showHint(shown.size());
            return;
        }
        ZonedDateTime z0 = ZonedDateTime.now(WylExtras.PRAGUE);
        String key = dayCode(z0.getDayOfWeek()) + " " + String.format("%02d:%02d", z0.getHour(), z0.getMinute());
        String stamp = z0.toLocalDate() + " " + key;
        if (stamp.equals(lastFired)) return;
        for (String s : pl.getConfig().getStringList("treasure.schedule")) {
            if (s.trim().equalsIgnoreCase(key)) {
                lastFired = stamp; save();
                if (pl.onlineIn(pl.world()) + Bukkit.getOnlinePlayers().size() / 2 >= pl.getConfig().getInt("treasure.min-players", 3)) begin(null);
                break;
            }
        }
    }

    private static String dayCode(DayOfWeek d) { return d.name().substring(0, 3); }

    // ---------- start ----------
    void begin(CommandSender by) {
        if (active || searching) { if (by != null) by.sendMessage(pl.msg("<red>Poklad už je zakopaný.")); return; }
        searching = true;
        findSpot(0, by);
    }

    private void findSpot(int attempt, CommandSender by) {
        if (attempt >= 40) { searching = false; if (by != null) by.sendMessage(pl.msg("<red>Nenašel jsem vhodné místo, zkus to znovu.")); return; }
        World w = pl.world();
        Location sp = w.getSpawnLocation();
        int rMin = pl.getConfig().getInt("treasure.min-radius", 700), rMax = pl.getConfig().getInt("treasure.max-radius", 2600);
        double ang = rnd.nextDouble() * Math.PI * 2, r = rMin + rnd.nextDouble() * (rMax - rMin);
        int cx = (int) Math.round(sp.getX() + Math.cos(ang) * r), cz = (int) Math.round(sp.getZ() + Math.sin(ang) * r);
        w.getChunkAtAsync(cx >> 4, cz >> 4).thenAccept(ch -> Bukkit.getScheduler().runTask(pl, () -> {
            Block top = w.getHighestBlockAt(cx, cz, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (!okSurface(top) || inClaim(top.getLocation())) { findSpot(attempt + 1, by); return; }
            Block chest = top.getRelative(0, -2, 0);
            Block mid = top.getRelative(0, -1, 0);
            if (!chest.getType().isSolid() || !mid.getType().isSolid() || chest.getState() instanceof org.bukkit.block.Container) { findSpot(attempt + 1, by); return; }
            chest.setType(Material.CHEST, false);
            x = chest.getX(); y = chest.getY(); z = chest.getZ();
            w.addPluginChunkTicket(x >> 4, z >> 4, pl);
            active = true; searching = false;
            started = now();
            endsAt = started + 60L * pl.getConfig().getInt("treasure.max-minutes", 120);
            shown.clear();
            buildPlan(w, top);
            save();
            pl.broadcast("<#ffd54a><b>⛏ LOV NA POKLAD!</b> <white>Někde ve světě je zakopaná truhla s odměnou <#ffd54a>"
                    + pl.getConfig().getString("treasure.reward-text", "") + "<white>. Nápovědy chodí do chatu a na web, kdo ji první vykope, vyhraje! <gray>(/poklad)");
            for (Player p : Bukkit.getOnlinePlayers()) p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.2f);
            showHint(0);
            if (by != null) by.sendMessage(pl.msg("<gray>Poklad zakopán na " + x + " " + y + " " + z));
            pl.getLogger().info("Poklad zakopán na " + x + " " + y + " " + z);
        }));
    }

    private static final Set<Material> NATURAL = EnumSet.of(Material.GRASS_BLOCK, Material.DIRT, Material.COARSE_DIRT, Material.PODZOL,
            Material.SAND, Material.RED_SAND, Material.SNOW_BLOCK, Material.GRAVEL, Material.MYCELIUM, Material.STONE, Material.ROOTED_DIRT,
            Material.MOSS_BLOCK, Material.TERRACOTTA, Material.SANDSTONE, Material.RED_SANDSTONE, Material.DIORITE, Material.ANDESITE,
            Material.GRANITE, Material.CALCITE, Material.MUD, Material.CLAY, Material.PACKED_MUD, Material.ORANGE_TERRACOTTA, Material.WHITE_TERRACOTTA);

    private boolean okSurface(Block top) {
        if (top.getY() < 55 || top.getY() > 200) return false;
        Material m = top.getType();
        if (!NATURAL.contains(m)) return false;
        Block above = top.getRelative(0, 1, 0);
        return !above.isLiquid();
    }

    /** Residence: nezakopávat do cizích pozemků (reflexe, plugin je volitelný). */
    private boolean inClaim(Location l) {
        try {
            org.bukkit.plugin.Plugin r = Bukkit.getPluginManager().getPlugin("Residence");
            if (r == null || !r.isEnabled()) return false;
            Object inst = r.getClass().getMethod("getInstance").invoke(null);
            Object mgr = inst.getClass().getMethod("getResidenceManager").invoke(inst);
            for (int dx = -16; dx <= 16; dx += 16) for (int dz = -16; dz <= 16; dz += 16) {
                Object res = mgr.getClass().getMethod("getByLoc", Location.class).invoke(mgr, l.clone().add(dx, 0, dz));
                if (res != null) return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    private void buildPlan(World w, Block top) {
        plan.clear();
        Location sp = w.getSpawnLocation();
        double dx = x - sp.getX(), dz = z - sp.getZ();
        String dir = direction(dx, dz);
        String biome = biomeCz(top.getBiome().getKey().getKey());
        int dist = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
        int dLo = Math.max(0, (dist - 50 - rnd.nextInt(250)) / 50 * 50), dHi = dLo + 350;
        plan.add("Truhla je zakopaná na <#ffd54a>" + dir + "</#ffd54a> od spawnu, v biomu <#ffd54a>" + biome + "</#ffd54a>.");
        plan.add("Je zhruba <#ffd54a>" + fmt(dLo) + "–" + fmt(dHi) + "</#ffd54a> bloků od spawnu.");
        plan.add("Souřadnice X je mezi <#ffd54a>" + range(x, 500) + "</#ffd54a>.");
        plan.add("Souřadnice Z je mezi <#ffd54a>" + range(z, 500) + "</#ffd54a>.");
        plan.add("Zužujeme: X <#ffd54a>" + range(x, 200) + "</#ffd54a>, Z <#ffd54a>" + range(z, 200) + "</#ffd54a>.");
        plan.add("Ještě blíž: X <#ffd54a>" + range(x, 80) + "</#ffd54a>, Z <#ffd54a>" + range(z, 80) + "</#ffd54a>.");
        plan.add("Truhla leží <#ffd54a>2 bloky pod povrchem</#ffd54a> (Y ≈ " + y + "). X <#ffd54a>" + range(x, 40) + "</#ffd54a>, Z <#ffd54a>" + range(z, 40) + "</#ffd54a>.");
        plan.add("Poslední nápověda: X <#ffd54a>" + range(x, 14) + "</#ffd54a>, Z <#ffd54a>" + range(z, 14) + "</#ffd54a>, Y " + y + ". Kopejte!");
    }

    private String range(int v, int width) {
        int off = rnd.nextInt(Math.max(1, width - width / 5)) + width / 10;
        int lo = v - off, hi = lo + width;
        return fmt(lo) + " až " + fmt(hi);
    }

    private static String fmt(int n) {
        String s = String.valueOf(Math.abs(n));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) { if (i > 0 && (s.length() - i) % 3 == 0) b.append(' '); b.append(s.charAt(i)); }
        return (n < 0 ? "-" : "") + b;
    }

    private static String direction(double dx, double dz) {
        double a = Math.toDegrees(Math.atan2(dx, -dz)); // 0 = sever (−Z), 90 = východ (+X)
        if (a < 0) a += 360;
        String[] d = {"sever", "severovýchod", "východ", "jihovýchod", "jih", "jihozápad", "západ", "severozápad"};
        return d[(int) Math.round(a / 45) % 8];
    }

    static String biomeCz(String k) {
        switch (k) {
            case "plains": return "Pláně";
            case "sunflower_plains": return "Slunečnicové pláně";
            case "forest": return "Les";
            case "flower_forest": return "Květinový les";
            case "birch_forest": case "old_growth_birch_forest": return "Březový les";
            case "dark_forest": return "Temný les";
            case "taiga": case "old_growth_pine_taiga": case "old_growth_spruce_taiga": return "Tajga";
            case "snowy_taiga": return "Zasněžená tajga";
            case "snowy_plains": return "Zasněžené pláně";
            case "desert": return "Poušť";
            case "savanna": case "savanna_plateau": case "windswept_savanna": return "Savana";
            case "jungle": case "sparse_jungle": case "bamboo_jungle": return "Džungle";
            case "swamp": return "Bažina";
            case "mangrove_swamp": return "Mangrovová bažina";
            case "badlands": case "eroded_badlands": case "wooded_badlands": return "Badlands";
            case "meadow": return "Louka";
            case "cherry_grove": return "Třešňový háj";
            case "grove": return "Háj";
            case "beach": return "Pláž";
            case "snowy_beach": return "Zasněžená pláž";
            case "stony_shore": return "Kamenité pobřeží";
            case "windswept_hills": case "windswept_gravelly_hills": case "windswept_forest": return "Větrné kopce";
            case "mushroom_fields": return "Houbová pole";
            case "pale_garden": return "Bledá zahrada";
            case "river": return "Řeka";
            default:
                String s = k.replace('_', ' ');
                return Character.toUpperCase(s.charAt(0)) + s.substring(1);
        }
    }

    private void showHint(int i) {
        if (i >= plan.size()) return;
        shown.add(new String[]{String.valueOf(now()), plan.get(i)});
        save();
        pl.broadcast("<#ffd54a>⛏ Nápověda " + (i + 1) + "/" + plan.size() + ":</#ffd54a> <white>" + plan.get(i));
        pl.markWeb();
    }

    // ---------- konec ----------
    private Location loc() { return new Location(pl.world(), x, y, z); }

    private void clearChest() {
        World w = pl.world();
        Block b = w.getBlockAt(x, y, z);
        if (b.getType() == Material.CHEST) b.setType(Material.DIRT, false);
        w.removePluginChunkTicket(x >> 4, z >> 4, pl);
    }

    private void expire() {
        clearChest();
        active = false; plan.clear(); shown.clear();
        save(); pl.markWeb();
        pl.broadcast("<gray>⛏ Poklad nikdo nenašel a zmizel pod zemí. Příště víc štěstí!");
    }

    void stop(CommandSender s) {
        if (!active) { s.sendMessage(pl.msg("<gray>Žádný poklad není zakopaný.")); return; }
        clearChest(); active = false; plan.clear(); shown.clear(); save(); pl.markWeb();
        s.sendMessage(pl.msg("<gray>Lov na poklad zrušen."));
    }

    private boolean isTreasure(Block b) {
        return active && b != null && b.getX() == x && b.getY() == y && b.getZ() == z && b.getWorld().equals(pl.world());
    }

    private void win(Player p) {
        clearChest();
        active = false;
        lastWinner = p.getName(); lastWonAt = now(); lastX = x; lastZ = z;
        plan.clear(); shown.clear();
        save(); pl.markWeb();
        pl.runRewards(pl.getConfig().getStringList("treasure.rewards"), p.getName());
        pl.broadcast("<#ffd54a><b>⛏ POKLAD NALEZEN!</b> <white><#5BC8FF>" + p.getName() + "</#5BC8FF> vykopal truhlu na <gray>" + x + ", " + y + ", " + z
                + "</gray> a získává <#ffd54a>" + pl.getConfig().getString("treasure.reward-text", "") + "</#ffd54a>!");
        Location l = p.getLocation();
        for (Player o : Bukkit.getOnlinePlayers()) o.playSound(o.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        try {
            Firework fw = l.getWorld().spawn(l.clone().add(0, 1, 0), Firework.class);
            FireworkMeta m = fw.getFireworkMeta();
            m.addEffect(FireworkEffect.builder().withColor(Color.YELLOW, Color.ORANGE).withFade(Color.WHITE).with(FireworkEffect.Type.STAR).trail(true).build());
            m.setPower(1); fw.setFireworkMeta(m);
        } catch (Throwable ignored) { }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK && e.getAction() != Action.LEFT_CLICK_BLOCK) return;
        if (!isTreasure(e.getClickedBlock())) return;
        e.setCancelled(true);
        win(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBreak(BlockBreakEvent e) {
        if (!isTreasure(e.getBlock())) return;
        e.setCancelled(true);
        win(e.getPlayer());
    }

    @EventHandler
    public void onExplode(EntityExplodeEvent e) { e.blockList().removeIf(this::isTreasure); }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent e) { e.blockList().removeIf(this::isTreasure); }

    // ---------- příkaz ----------
    boolean command(CommandSender s, String[] a, boolean admin) {
        if (admin && a.length > 0) {
            switch (a[0].toLowerCase(Locale.ROOT)) {
                case "start": begin(s); return true;
                case "stop": stop(s); return true;
                case "tp":
                    if (active && s instanceof Player p) p.teleport(loc().add(0.5, 3, 0.5));
                    else s.sendMessage(pl.msg("<gray>Žádný aktivní poklad."));
                    return true;
            }
        }
        if (!active) {
            s.sendMessage(pl.msg("<gray>Teď žádný poklad zakopaný není. Lov začíná <white>v neděli v 18:30</white> a <white>v úterý v 19:00</white> – sleduj chat a web."));
            if (lastWinner != null) s.sendMessage(pl.msg("<gray>Naposledy ho našel <#5BC8FF>" + lastWinner + "</#5BC8FF>."));
            return true;
        }
        s.sendMessage(pl.msg("<#ffd54a><b>⛏ Lov na poklad</b> <gray>– zbývá " + Math.max(0, (endsAt - now()) / 60) + " min"));
        int i = 1;
        for (String[] h : shown) s.sendMessage(WylExtras.MM.deserialize("<gray> " + (i++) + ". <white>" + h[1]));
        if (shown.size() < plan.size()) s.sendMessage(WylExtras.MM.deserialize("<dark_gray> Další nápověda přijde za chvíli…"));
        return true;
    }

    String status() { return active ? ("aktivní " + x + "," + y + "," + z + " nápovědy " + shown.size() + "/" + plan.size()) : "neaktivní"; }

    JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("active", active);
        if (active) {
            o.addProperty("started", started); o.addProperty("endsAt", endsAt); o.addProperty("total", plan.size());
            o.addProperty("reward", pl.getConfig().getString("treasure.reward-text", ""));
            JsonArray arr = new JsonArray();
            for (String[] h : shown) {
                JsonObject j = new JsonObject();
                j.addProperty("at", Long.parseLong(h[0]));
                j.addProperty("text", h[1].replaceAll("<[^>]+>", ""));
                arr.add(j);
            }
            o.add("hints", arr);
        }
        if (lastWinner != null) {
            JsonObject l = new JsonObject();
            l.addProperty("name", lastWinner); l.addProperty("at", lastWonAt); l.addProperty("x", lastX); l.addProperty("z", lastZ);
            o.add("last", l);
        }
        o.addProperty("schedule", String.join(", ", pl.getConfig().getStringList("treasure.schedule")));
        return o;
    }
}
