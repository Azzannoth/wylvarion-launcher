package cz.wylvarion.extras;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;

import java.time.ZonedDateTime;
import java.util.*;

/** Světoví bossové: náhodně se objeví ve světě, celý server se na ně vrhne, odměny podle poškození. */
public final class WorldBoss implements Listener {
    private final WylExtras pl;
    private final Random rnd = new Random();
    private List<Map<?, ?>> bosses = new ArrayList<>();

    private UUID bossId;
    private String bossName = "", bossMob = "";
    private long spawnedAt, nextAt;
    private int bx, bz;
    private final Map<UUID, Double> dmg = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private BossBar bar;
    private final Set<UUID> barViewers = new HashSet<>();
    private String lastName, lastWinner; private long lastAt;

    WorldBoss(WylExtras pl) { this.pl = pl; reload(); }

    void reload() { bosses = pl.getConfig().getMapList("worldboss.bosses"); }

    void start() {
        nextAt = pl.data().getLong("boss.nextAt", 0);
        lastName = pl.data().getString("boss.lastName"); lastWinner = pl.data().getString("boss.lastWinner"); lastAt = pl.data().getLong("boss.lastAt");
        if (nextAt < now()) scheduleNext(30 + rnd.nextInt(60));
        Bukkit.getScheduler().runTaskTimer(pl, this::tick, 100L, 20L);
    }

    void shutdown() {
        hideBar();
        Entity e = entity();
        if (e != null) e.remove();
        bossId = null;
    }

    private static long now() { return System.currentTimeMillis() / 1000; }

    private void scheduleNext(int minutes) {
        nextAt = now() + minutes * 60L;
        pl.data().set("boss.nextAt", nextAt);
        pl.saveData();
    }

    private void scheduleNormal() {
        int a = pl.getConfig().getInt("worldboss.interval-minutes-min", 150), b = pl.getConfig().getInt("worldboss.interval-minutes-max", 240);
        scheduleNext(a + rnd.nextInt(Math.max(1, b - a + 1)));
    }

    private LivingEntity entity() {
        if (bossId == null) return null;
        Entity e = Bukkit.getEntity(bossId);
        return e instanceof LivingEntity le && !le.isDead() ? le : null;
    }

    private int tickN;

    private void tick() {
        tickN++;
        if (bossId != null) {
            LivingEntity le = entity();
            if (le == null) {
                // entita zmizela bez smrti (despawn, unload…) – zkusíme chvíli počkat
                if (now() - spawnedAt > 15 && tickN % 5 == 0) { lost(); }
                return;
            }
            bx = le.getLocation().getBlockX(); bz = le.getLocation().getBlockZ();
            updateBar(le);
            long despawn = pl.getConfig().getInt("worldboss.despawn-minutes", 30) * 60L;
            if (now() - spawnedAt > despawn) {
                le.remove();
                end();
                pl.broadcast("<gray>☠ " + bossName + " <gray>se stáhl zpět do stínů. Nikdo ho nepřemohl…");
            }
            if (tickN % 30 == 0) pl.markWeb();
            return;
        }
        if (!pl.getConfig().getBoolean("worldboss.enabled", true) || tickN % 30 != 0 || now() < nextAt) return;
        List<Integer> hrs = pl.getConfig().getIntegerList("worldboss.active-hours");
        int h = ZonedDateTime.now(WylExtras.PRAGUE).getHour();
        if (hrs.size() == 2 && (h < hrs.get(0) || h > hrs.get(1))) { scheduleNext(15); return; }
        if (pl.onlineIn(pl.world()) < pl.getConfig().getInt("worldboss.min-players", 3)) { scheduleNext(10); return; }
        spawn(null, null);
    }

    // ---------- spawn ----------
    void spawn(CommandSender by, String forceMob) {
        if (bossId != null) { if (by != null) by.sendMessage(pl.msg("<red>Boss už běží.")); return; }
        if (bosses.isEmpty()) return;
        Map<?, ?> def = null;
        if (forceMob != null) for (Map<?, ?> m : bosses) if (String.valueOf(m.get("mob")).equalsIgnoreCase(forceMob)) def = m;
        if (def == null) def = bosses.get(rnd.nextInt(bosses.size()));
        World w = pl.world();
        List<Player> cand = new ArrayList<>();
        Location sp = w.getSpawnLocation();
        for (Player p : w.getPlayers()) if (p.getGameMode() == GameMode.SURVIVAL && p.getLocation().distanceSquared(sp) > 250 * 250) cand.add(p);
        if (cand.isEmpty()) for (Player p : w.getPlayers()) if (p.getGameMode() == GameMode.SURVIVAL) cand.add(p);
        if (cand.isEmpty() && by instanceof Player p) cand.add(p);
        if (cand.isEmpty()) { scheduleNext(10); if (by != null) by.sendMessage(pl.msg("<red>Ve světě není nikdo, u koho by se boss objevil.")); return; }
        Player near = cand.get(rnd.nextInt(cand.size()));
        trySpawn(def, near.getLocation(), 0, by);
    }

    private void trySpawn(Map<?, ?> def, Location around, int attempt, CommandSender by) {
        if (attempt >= 20) { scheduleNext(10); if (by != null) by.sendMessage(pl.msg("<red>Nenašel jsem místo pro bosse.")); return; }
        World w = around.getWorld();
        int dMin = pl.getConfig().getInt("worldboss.distance-min", 140), dMax = pl.getConfig().getInt("worldboss.distance-max", 240);
        double ang = rnd.nextDouble() * Math.PI * 2, r = dMin + rnd.nextDouble() * (dMax - dMin);
        int x = (int) (around.getX() + Math.cos(ang) * r), z = (int) (around.getZ() + Math.sin(ang) * r);
        w.getChunkAtAsync(x >> 4, z >> 4).thenAccept(c -> Bukkit.getScheduler().runTask(pl, () -> {
            Block top = w.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (top.isLiquid() || top.getY() < 50 || top.getType().name().contains("LEAVES")) { trySpawn(def, around, attempt + 1, by); return; }
            Location l = top.getLocation().add(0.5, 1, 0.5);
            String mob = String.valueOf(def.get("mob"));
            w.addPluginChunkTicket(x >> 4, z >> 4, pl);
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "mm mobs spawn " + mob + " 1 " + w.getName() + "," + l.getBlockX() + "," + l.getBlockY() + "," + l.getBlockZ());
            Bukkit.getScheduler().runTaskLater(pl, () -> attach(def, l, by), 4L);
        }));
    }

    private void attach(Map<?, ?> def, Location l, CommandSender by) {
        LivingEntity best = null; double bestHp = -1;
        for (Entity e : l.getWorld().getNearbyEntities(l, 6, 8, 6)) {
            if (!(e instanceof LivingEntity le) || e instanceof Player || e instanceof ArmorStand) continue;
            AttributeInstance a = le.getAttribute(Attribute.MAX_HEALTH);
            double hp = a != null ? a.getValue() : le.getHealth();
            if (hp > bestHp) { bestHp = hp; best = le; }
        }
        l.getWorld().removePluginChunkTicket(l.getBlockX() >> 4, l.getBlockZ() >> 4, pl);
        if (best == null) {
            pl.getLogger().warning("Světový boss " + def.get("mob") + " se nespawnul (MythicMobs?).");
            scheduleNext(20);
            if (by != null) by.sendMessage(pl.msg("<red>Boss se nespawnul – zkontroluj název moba."));
            return;
        }
        double hp = def.get("health") instanceof Number n ? n.doubleValue() : 0;
        AttributeInstance a = best.getAttribute(Attribute.MAX_HEALTH);
        if (hp > 0 && a != null) { a.setBaseValue(hp); best.setHealth(Math.min(hp, a.getValue())); }
        best.setRemoveWhenFarAway(false);
        best.setPersistent(false);
        try { best.setGlowing(true); } catch (Throwable ignored) { }
        bossId = best.getUniqueId();
        bossMob = String.valueOf(def.get("mob"));
        bossName = String.valueOf(def.get("name"));
        spawnedAt = now();
        dmg.clear(); names.clear();
        bx = l.getBlockX(); bz = l.getBlockZ();
        bar = BossBar.bossBar(WylExtras.MM.deserialize("☠ " + bossName), 1f, BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);
        scheduleNormal();
        pl.broadcast("<#ff5577><b>☠ SVĚTOVÝ BOSS!</b> <white>Ve světě se objevil " + bossName + "<white> u souřadnic <#ffd54a>X " + bx + ", Z " + bz
                + "</#ffd54a>! Nejlepší tři bojovníci dostanou odměny, ostatní za účast. <gray>(/bossi)");
        for (Player p : Bukkit.getOnlinePlayers()) p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.5f, 1f);
        pl.markWeb();
    }

    private void updateBar(LivingEntity le) {
        if (bar == null) return;
        AttributeInstance a = le.getAttribute(Attribute.MAX_HEALTH);
        double max = a != null ? a.getValue() : 1;
        bar.progress((float) Math.max(0, Math.min(1, le.getHealth() / max)));
        Location bl = le.getLocation();
        Set<UUID> now = new HashSet<>();
        for (Player p : bl.getWorld().getPlayers()) if (p.getLocation().distanceSquared(bl) < 400 * 400) now.add(p.getUniqueId());
        for (UUID u : new HashSet<>(barViewers)) if (!now.contains(u)) { Player p = Bukkit.getPlayer(u); if (p != null) p.hideBossBar(bar); barViewers.remove(u); }
        for (UUID u : now) if (barViewers.add(u)) { Player p = Bukkit.getPlayer(u); if (p != null) p.showBossBar(bar); }
        if (tickN % 3 == 0) {
            int hpLeft = (int) Math.ceil(le.getHealth());
            bar.name(WylExtras.MM.deserialize("☠ " + bossName + " <gray>– " + hpLeft + " ❤"));
        }
    }

    private void hideBar() {
        if (bar == null) return;
        for (UUID u : barViewers) { Player p = Bukkit.getPlayer(u); if (p != null) p.hideBossBar(bar); }
        barViewers.clear();
        bar = null;
    }

    private void end() {
        hideBar();
        bossId = null;
        pl.markWeb();
    }

    private void lost() {
        end();
        pl.getLogger().info("Světový boss zmizel (despawn/unload).");
    }

    // ---------- poškození a smrt ----------
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (bossId == null || !e.getEntity().getUniqueId().equals(bossId)) return;
        Player p = null;
        Entity d = e.getDamager();
        if (d instanceof Player pp) p = pp;
        else if (d instanceof Projectile pr && pr.getShooter() instanceof Player pp) p = pp;
        else if (d instanceof Tameable t && t.getOwner() instanceof Player pp) p = pp;
        if (p == null) return;
        double amt = Math.min(e.getFinalDamage(), ((LivingEntity) e.getEntity()).getHealth());
        dmg.merge(p.getUniqueId(), Math.max(0, amt), Double::sum);
        names.put(p.getUniqueId(), p.getName());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent e) {
        if (bossId == null || !e.getEntity().getUniqueId().equals(bossId)) return;
        AttributeInstance a = e.getEntity().getAttribute(Attribute.MAX_HEALTH);
        double max = a != null ? a.getValue() : 1;
        List<Map.Entry<UUID, Double>> rank = new ArrayList<>(dmg.entrySet());
        rank.sort((x, y) -> Double.compare(y.getValue(), x.getValue()));
        String name = bossName;
        end();
        double minPct = pl.getConfig().getDouble("worldboss.min-damage-percent", 3) / 100.0;
        StringBuilder top = new StringBuilder();
        for (int i = 0; i < rank.size(); i++) {
            UUID u = rank.get(i).getKey();
            String n = names.getOrDefault(u, "?");
            double pct = rank.get(i).getValue() / max;
            String key = i == 0 ? "top1" : i == 1 ? "top2" : i == 2 ? "top3" : (pct >= minPct ? "participant" : null);
            if (key == null) continue;
            pl.runRewards(pl.getConfig().getStringList("worldboss.rewards." + key), n);
            if (i < 3) top.append("\n<gray> ").append(i + 1).append(". <#5BC8FF>").append(n).append("</#5BC8FF> <dark_gray>(").append(Math.round(pct * 100)).append(" %)");
        }
        lastName = name.replaceAll("<[^>]+>", ""); lastWinner = rank.isEmpty() ? null : names.get(rank.get(0).getKey()); lastAt = now();
        pl.data().set("boss.lastName", lastName); pl.data().set("boss.lastWinner", lastWinner); pl.data().set("boss.lastAt", lastAt);
        pl.saveData();
        pl.broadcast("<#36f397><b>☠ BOSS PORAŽEN!</b> " + name + " <white>padl. Nejvíc poškození:" + (top.length() > 0 ? top : "\n<gray> nikdo z hráčů"));
        for (Player p : Bukkit.getOnlinePlayers()) p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1f);
        pl.markWeb();
    }

    // ---------- příkaz ----------
    boolean command(CommandSender s, String[] a, boolean admin) {
        if (admin && a.length > 0) {
            if (a[0].equalsIgnoreCase("spawn")) { spawn(s, a.length > 1 ? a[1] : null); return true; }
            if (a[0].equalsIgnoreCase("stop")) {
                LivingEntity le = entity();
                if (le != null) le.remove();
                end();
                s.sendMessage(pl.msg("<gray>Boss odstraněn."));
                return true;
            }
        }
        LivingEntity le = entity();
        if (le == null) {
            s.sendMessage(pl.msg("<gray>Teď žádný světový boss neřádí. Objevují se náhodně odpoledne a večer, sleduj chat."));
            if (lastName != null) s.sendMessage(pl.msg("<gray>Naposledy: <white>" + lastName + "</white>" + (lastWinner != null ? ", nejvíc poškození dal <#5BC8FF>" + lastWinner : "")));
            return true;
        }
        String where = "X " + le.getLocation().getBlockX() + ", Y " + le.getLocation().getBlockY() + ", Z " + le.getLocation().getBlockZ();
        String dist = "";
        if (s instanceof Player p && p.getWorld().equals(le.getWorld())) dist = " <gray>(" + (int) p.getLocation().distance(le.getLocation()) + " bloků od tebe)";
        s.sendMessage(pl.msg("<#ff5577>☠ " + bossName + " <white>je na <#ffd54a>" + where + "</#ffd54a>" + dist));
        List<Map.Entry<UUID, Double>> rank = new ArrayList<>(dmg.entrySet());
        rank.sort((x, y) -> Double.compare(y.getValue(), x.getValue()));
        for (int i = 0; i < Math.min(3, rank.size()); i++)
            s.sendMessage(WylExtras.MM.deserialize("<gray> " + (i + 1) + ". <#5BC8FF>" + names.get(rank.get(i).getKey()) + "</#5BC8FF> <dark_gray>" + Math.round(rank.get(i).getValue()) + " dmg"));
        return true;
    }

    String status() { return bossId != null ? bossMob + " @" + bx + "," + bz : "další za " + Math.max(0, (nextAt - now()) / 60) + " min"; }

    JsonObject toJson() {
        JsonObject o = new JsonObject();
        LivingEntity le = entity();
        o.addProperty("active", le != null);
        if (le != null) {
            AttributeInstance a = le.getAttribute(Attribute.MAX_HEALTH);
            o.addProperty("name", bossName.replaceAll("<[^>]+>", ""));
            o.addProperty("x", bx); o.addProperty("z", bz);
            o.addProperty("hp", Math.round(le.getHealth()));
            o.addProperty("max", Math.round(a != null ? a.getValue() : 0));
            o.addProperty("since", spawnedAt);
            JsonArray t = new JsonArray();
            List<Map.Entry<UUID, Double>> rank = new ArrayList<>(dmg.entrySet());
            rank.sort((x, y) -> Double.compare(y.getValue(), x.getValue()));
            for (int i = 0; i < Math.min(3, rank.size()); i++) {
                JsonObject j = new JsonObject();
                j.addProperty("n", names.get(rank.get(i).getKey()));
                j.addProperty("d", Math.round(rank.get(i).getValue()));
                t.add(j);
            }
            o.add("top", t);
        }
        if (lastName != null) {
            JsonObject l = new JsonObject();
            l.addProperty("name", lastName); l.addProperty("winner", lastWinner); l.addProperty("at", lastAt);
            o.add("last", l);
        }
        return o;
    }
}
