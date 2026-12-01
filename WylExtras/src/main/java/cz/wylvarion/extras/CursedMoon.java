package cz.wylvarion.extras;

import com.google.gson.JsonObject;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.time.Duration;
import java.util.*;

/** Prokletý měsíc: krvavá noc se silnějšími mobky, dvojnásobným lootem a speciálními úkoly. */
public final class CursedMoon implements Listener {
    private final WylExtras pl;
    private final Random rnd = new Random();
    private final NamespacedKey TAG, HP, DMG;
    private boolean active;
    private long startedAt, lastDay = -1, lastMoonDay = -100;
    private int nightsWithout;
    private final Map<UUID, Integer> kills = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final Set<UUID> died = new HashSet<>();
    private final Map<UUID, Set<Integer>> claimed = new HashMap<>();
    private BossBar bar;
    private boolean spawningExtra;
    private long lastAt; private String lastBest; private int lastBestKills;

    CursedMoon(WylExtras pl) {
        this.pl = pl;
        TAG = new NamespacedKey(pl, "cursed");
        HP = new NamespacedKey(pl, "cursed_hp");
        DMG = new NamespacedKey(pl, "cursed_dmg");
    }

    void start() {
        lastMoonDay = pl.data().getLong("moon.lastMoonDay", -100);
        nightsWithout = pl.data().getInt("moon.nightsWithout", 0);
        lastAt = pl.data().getLong("moon.lastAt"); lastBest = pl.data().getString("moon.lastBest"); lastBestKills = pl.data().getInt("moon.lastBestKills");
        Bukkit.getScheduler().runTaskTimer(pl, this::tick, 100L, 40L);
    }

    void shutdown() { if (active) finish(false); }

    private static long now() { return System.currentTimeMillis() / 1000; }

    private void tick() {
        World w = pl.world();
        long time = w.getTime();
        long day = w.getFullTime() / 24000;
        if (active) {
            if (time < 12900 || time >= 23000) { finish(true); return; }
            if (bar != null) bar.progress((float) Math.max(0, Math.min(1, (23000 - time) / 10000.0)));
            return;
        }
        if (!pl.getConfig().getBoolean("moon.enabled", true)) return;
        if (time >= 13000 && time < 13600 && day != lastDay) {
            lastDay = day;
            if (pl.onlineIn(w) < pl.getConfig().getInt("moon.min-players", 2)) return;
            // jednou týdně (reálný čas): první herní noc v nastaveném dni a okně hodin
            java.time.ZonedDateTime z = java.time.ZonedDateTime.now(WylExtras.PRAGUE);
            String week = z.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR) + "-" + z.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR);
            if (week.equals(pl.data().getString("moon.lastWeek", ""))) return;
            String dayCfg = pl.getConfig().getString("moon.weekly.day", "FRI").toUpperCase(java.util.Locale.ROOT);
            int from = pl.getConfig().getInt("moon.weekly.from-hour", 19), to = pl.getConfig().getInt("moon.weekly.to-hour", 23);
            if (!z.getDayOfWeek().name().startsWith(dayCfg) || z.getHour() < from || z.getHour() > to) return;
            pl.data().set("moon.lastWeek", week); pl.saveData();
            begin();
        }
    }

    void begin() {
        if (active) return;
        World w = pl.world();
        active = true;
        startedAt = now();
        lastMoonDay = w.getFullTime() / 24000;
        nightsWithout = 0;
        pl.data().set("moon.lastMoonDay", lastMoonDay); pl.data().set("moon.nightsWithout", 0); pl.saveData();
        kills.clear(); died.clear(); claimed.clear(); names.clear();
        bar = BossBar.bossBar(WylExtras.MM.deserialize("<#d81f35><b>☾ PROKLETÝ MĚSÍC</b> <gray>– silnější mobové, dvojnásobný loot"), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
        Title t = Title.title(WylExtras.MM.deserialize("<#d81f35><b>☾ Prokletý měsíc</b>"),
                WylExtras.MM.deserialize("<gray>Mobové sílí… a padá z nich dvojnásobek"),
                Title.Times.times(Duration.ofMillis(600), Duration.ofSeconds(4), Duration.ofSeconds(1)));
        for (Player p : w.getPlayers()) { p.showTitle(t); p.playSound(p.getLocation(), Sound.AMBIENT_CAVE, 0.1f, 0.6f); p.playSound(p.getLocation(), Sound.ENTITY_WITHER_AMBIENT, 0.04f, 0.5f); }
        StringBuilder q = new StringBuilder();
        for (int n : thresholds()) q.append(q.length() > 0 ? ", " : "").append(n);
        pl.broadcast("<#d81f35><b>☾ PROKLETÝ MĚSÍC!</b> <white>Nad světem vychází krvavý měsíc. Mobové mají víc životů a síly, ale padá z nich <#ffd54a>dvojnásobný loot a XP</#ffd54a>. "
                + "Úkoly noci: zabij <#ffd54a>" + q + "</#ffd54a> prokletých mobů a přežij do rána! <gray>(/mesic)");
        pl.markWeb();
    }

    private List<Integer> thresholds() {
        List<Integer> l = new ArrayList<>();
        ConfigurationSection s = pl.getConfig().getConfigurationSection("moon.quests");
        if (s != null) for (String k : s.getKeys(false)) try { l.add(Integer.parseInt(k)); } catch (NumberFormatException ignored) { }
        Collections.sort(l);
        return l;
    }

    private void finish(boolean natural) {
        active = false;
        if (bar != null) for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
        bar = null;
        int minKills = pl.getConfig().getInt("moon.survive.min-kills", 15);
        List<String> surv = pl.getConfig().getStringList("moon.survive.rewards");
        int survivors = 0;
        String best = null; int bestK = 0;
        for (Map.Entry<UUID, Integer> e : kills.entrySet()) {
            if (e.getValue() > bestK) { bestK = e.getValue(); best = names.get(e.getKey()); }
            if (!natural || e.getValue() < minKills || died.contains(e.getKey())) continue;
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null) continue;
            pl.runRewards(surv, p.getName());
            p.sendMessage(pl.msg("<#36f397>☀ Přežil jsi Prokletý měsíc bez jediné smrti! Bonus připsán."));
            survivors++;
        }
        lastAt = now(); lastBest = best; lastBestKills = bestK;
        pl.data().set("moon.lastAt", lastAt); pl.data().set("moon.lastBest", lastBest); pl.data().set("moon.lastBestKills", lastBestKills);
        pl.saveData();
        if (natural) pl.broadcast("<#ffd54a>☀ Prokletý měsíc zapadl.</#ffd54a> <white>" + (best != null ? "Nejvíc prokletých mobů zabil <#5BC8FF>" + best + "</#5BC8FF> (" + bestK + "). " : "")
                + (survivors > 0 ? "Bez smrti noc přežilo " + survivors + " hráčů." : ""));
        // oslabení zbylých prokletých mobů
        for (LivingEntity le : pl.world().getLivingEntities()) if (le.getPersistentDataContainer().has(TAG)) uncurse(le);
        pl.markWeb();
    }

    private void ambient(World w) {
        for (Player p : w.getPlayers()) {
            Location l = p.getLocation().add(rnd.nextGaussian() * 6, 2 + rnd.nextDouble() * 4, rnd.nextGaussian() * 6);
            p.spawnParticle(Particle.DUST, l, 3, 0.4, 0.4, 0.4, 0, new Particle.DustOptions(Color.fromRGB(170, 20, 35), 1.4f));
        }
    }

    private void curse(LivingEntity le) {
        double hm = pl.getConfig().getDouble("moon.health-multiplier", 1.6), dm = pl.getConfig().getDouble("moon.damage-multiplier", 1.4);
        AttributeInstance h = le.getAttribute(Attribute.MAX_HEALTH);
        if (h != null && h.getModifier(HP) == null) {
            h.addModifier(new AttributeModifier(HP, hm - 1, AttributeModifier.Operation.MULTIPLY_SCALAR_1, EquipmentSlotGroup.ANY));
            le.setHealth(h.getValue());
        }
        AttributeInstance d = le.getAttribute(Attribute.ATTACK_DAMAGE);
        if (d != null && d.getModifier(DMG) == null) d.addModifier(new AttributeModifier(DMG, dm - 1, AttributeModifier.Operation.MULTIPLY_SCALAR_1, EquipmentSlotGroup.ANY));
        le.getPersistentDataContainer().set(TAG, PersistentDataType.BYTE, (byte) 1);
    }

    private void uncurse(LivingEntity le) {
        AttributeInstance h = le.getAttribute(Attribute.MAX_HEALTH);
        if (h != null && h.getModifier(HP) != null) { h.removeModifier(HP); if (le.getHealth() > h.getValue()) le.setHealth(h.getValue()); }
        AttributeInstance d = le.getAttribute(Attribute.ATTACK_DAMAGE);
        if (d != null && d.getModifier(DMG) != null) d.removeModifier(DMG);
    }

    // ---------- události ----------
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (!active || !(e.getEntity() instanceof Monster) || !e.getEntity().getWorld().equals(pl.world())) return;
        CreatureSpawnEvent.SpawnReason r = e.getSpawnReason();
        if (r != CreatureSpawnEvent.SpawnReason.NATURAL && r != CreatureSpawnEvent.SpawnReason.REINFORCEMENTS && r != CreatureSpawnEvent.SpawnReason.CUSTOM) return;
        if (r == CreatureSpawnEvent.SpawnReason.CUSTOM && !spawningExtra) return;
        LivingEntity le = e.getEntity();
        curse(le);
        if (!spawningExtra && r == CreatureSpawnEvent.SpawnReason.NATURAL && rnd.nextInt(100) < pl.getConfig().getInt("moon.extra-spawn-percent", 35)) {
            Location l = le.getLocation();
            EntityType type = le.getType();
            Bukkit.getScheduler().runTask(pl, () -> {
                if (!active) return;
                spawningExtra = true;
                try { l.getWorld().spawnEntity(l, type, CreatureSpawnEvent.SpawnReason.CUSTOM); } catch (Throwable ignored) { }
                finally { spawningExtra = false; }
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onKill(EntityDeathEvent e) {
        LivingEntity le = e.getEntity();
        if (!le.getPersistentDataContainer().has(TAG)) return;
        Player k = le.getKiller();
        if (!active || k == null) return;
        List<ItemStack> extra = new ArrayList<>();
        for (ItemStack it : e.getDrops()) if (it != null) extra.add(it.clone());
        e.getDrops().addAll(extra);
        e.setDroppedExp(e.getDroppedExp() * 2);
        int n = kills.merge(k.getUniqueId(), 1, Integer::sum);
        names.put(k.getUniqueId(), k.getName());
        Set<Integer> got = claimed.computeIfAbsent(k.getUniqueId(), x -> new HashSet<>());
        Integer next = null;
        for (int t : thresholds()) {
            if (n >= t && got.add(t)) {
                pl.runRewards(pl.getConfig().getStringList("moon.quests." + t), k.getName());
                k.sendMessage(pl.msg("<#d81f35>☾ Úkol Prokletého měsíce splněn: <white>" + t + " prokletých mobů</white>! Odměna připsána."));
                k.playSound(k.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.3f, 0.8f);
            }
            if (next == null && n < t) next = t;
        }
        k.sendActionBar(WylExtras.MM.deserialize("<#d81f35>☾ Prokletí mobové: <white>" + n + (next != null ? "<gray>/" + next : " <#36f397>✔")));
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        if (active && e.getEntity().getWorld().equals(pl.world())) died.add(e.getEntity().getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        /* bez bossbaru: resource pack ho přebarvuje */
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) {
        if (!active || bar == null) return;
        e.getPlayer().hideBossBar(bar);
    }

    // ---------- příkaz ----------
    boolean command(CommandSender s, String[] a, boolean admin) {
        if (admin && a.length > 0) {
            if (a[0].equalsIgnoreCase("start")) {
                World w = pl.world();
                if (w.getTime() < 13000 || w.getTime() > 22000) w.setTime(13000);
                begin();
                return true;
            }
            if (a[0].equalsIgnoreCase("stop")) { if (active) finish(false); s.sendMessage(pl.msg("<gray>Prokletý měsíc ukončen.")); return true; }
        }
        if (!active) {
            s.sendMessage(pl.msg("<gray>Měsíc je teď klidný. Prokletý měsíc vychází <white>jednou týdně v pátek večer</white> (první noc po 19:00)."));
            if (lastBest != null) s.sendMessage(pl.msg("<gray>Minule nejvíc prokletých mobů zabil <#5BC8FF>" + lastBest + "</#5BC8FF> (" + lastBestKills + ")."));
            return true;
        }
        int n = s instanceof Player p ? kills.getOrDefault(p.getUniqueId(), 0) : 0;
        s.sendMessage(pl.msg("<#d81f35><b>☾ Prokletý měsíc</b> <white>právě probíhá!"));
        for (int t : thresholds())
            s.sendMessage(WylExtras.MM.deserialize((n >= t ? "<#36f397> ✔ " : "<gray> ○ ") + "Zabij " + t + " prokletých mobů <dark_gray>(" + Math.min(n, t) + "/" + t + ")"));
        s.sendMessage(WylExtras.MM.deserialize("<gray> ○ Přežij noc bez smrti <dark_gray>(aspoň " + pl.getConfig().getInt("moon.survive.min-kills", 15) + " zabití)"));
        return true;
    }

    String status() { return active ? "aktivní" : "klid (nocí bez: " + nightsWithout + ")"; }

    JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("active", active);
        if (active) o.addProperty("since", startedAt);
        if (lastAt > 0) {
            JsonObject l = new JsonObject();
            l.addProperty("at", lastAt); l.addProperty("best", lastBest); l.addProperty("kills", lastBestKills);
            o.add("last", l);
        }
        return o;
    }
}
