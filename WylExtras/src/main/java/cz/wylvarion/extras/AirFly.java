package cz.wylvarion.extras;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * Létání z truhel: čas ubývá jen ve chvíli, kdy hráč opravdu letí (ne na zemi, ne s elytrou).
 * /letani – zapne/vypne, /wx fly <hráč> <minuty> – přidá čas (funguje i offline).
 */
public class AirFly implements Listener {
    private final WylExtras pl;
    private final File file;
    private YamlConfiguration data;
    private final Set<UUID> managed = new HashSet<>(); // hráči, kterým jsme létání zapnuli my
    private boolean dirty;

    public AirFly(WylExtras pl) {
        this.pl = pl;
        this.file = new File(pl.getDataFolder(), "fly.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
    }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(pl, this::tick, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(pl, this::save, 1200L, 1200L);
        for (Player p : Bukkit.getOnlinePlayers()) apply(p);
    }

    public long left(UUID u) { return data.getLong("time." + u, 0L); }
    private void setLeft(UUID u, long s) { data.set("time." + u, s <= 0 ? null : s); dirty = true; }
    private boolean on(UUID u) { return data.getBoolean("on." + u, false); }
    private void setOn(UUID u, boolean v) { data.set("on." + u, v ? true : null); dirty = true; }

    public void save() {
        if (!dirty) return;
        dirty = false;
        try { data.save(file); } catch (IOException e) { pl.getLogger().warning("fly.yml: " + e.getMessage()); }
    }

    static String fmt(long s) {
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        if (h > 0) return h + " h " + m + " min";
        if (m > 0) return m + " min " + sec + " s";
        return sec + " s";
    }

    private boolean staffFly(Player p) {
        return p.hasPermission("realmcore.fly") || p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR;
    }

    private boolean worldOk(Player p) {
        return !pl.getConfig().getStringList("fly.disabled-worlds").contains(p.getWorld().getName());
    }

    /** Přidá čas létání. */
    public void give(String name, long seconds) {
        OfflinePlayer op = Bukkit.getPlayerExact(name);
        if (op == null) op = Bukkit.getOfflinePlayer(name);
        UUID u = op.getUniqueId();
        setLeft(u, left(u) + seconds);
        save();
        Player p = op.getPlayer();
        if (p != null) {
            p.sendMessage(pl.msg("<#7ee8ff>🪶 Získal jsi <white>" + fmt(seconds) + "</white> létání! <gray>Čas ubývá jen ve vzduchu. Zapni ho přes <white>/letani</white>."));
            if (on(u)) apply(p);
        }
    }

    private void apply(Player p) {
        UUID u = p.getUniqueId();
        if (staffFly(p)) return;
        if (on(u) && left(u) > 0 && worldOk(p)) {
            if (!p.getAllowFlight()) p.setAllowFlight(true);
            managed.add(u);
        } else if (managed.remove(u)) {
            p.setFlying(false);
            p.setAllowFlight(false);
        }
    }

    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID u = p.getUniqueId();
            if (!managed.contains(u) || staffFly(p)) continue;
            if (!worldOk(p)) { stop(p, "<red>Tady se létat nedá."); continue; }
            if (!p.isFlying() || p.isGliding()) continue;
            long l = left(u) - 1;
            setLeft(u, l);
            if (l <= 0) { stop(p, "<red>Tvůj čas létání vypršel."); setOn(u, false); continue; }
            if (l <= 10 || l % 60 == 0 || l == 300)
                p.sendActionBar(pl.msg("<#7ee8ff>🪶 Létání: <white>" + fmt(l)));
            else if (l % 5 == 0) p.sendActionBar(pl.msg("<#7ee8ff>🪶 " + fmt(l)));
        }
    }

    private void stop(Player p, String why) {
        managed.remove(p.getUniqueId());
        boolean was = p.isFlying();
        p.setFlying(false);
        p.setAllowFlight(false);
        if (was) p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 20 * 10, 0, false, false, true));
        p.sendMessage(pl.msg(why));
    }

    public boolean command(CommandSender s, String[] a) {
        if (a.length > 0 && (a[0].equalsIgnoreCase("check") || a[0].equalsIgnoreCase("kontrola"))) return check(s, a);
        if (!(s instanceof Player p)) { s.sendMessage("Jen ve hře."); return true; }
        UUID u = p.getUniqueId();
        long l = left(u);
        if (a.length > 0 && (a[0].equalsIgnoreCase("cas") || a[0].equalsIgnoreCase("info"))) {
            p.sendMessage(pl.msg(l > 0 ? "<#7ee8ff>🪶 Zbývá ti <white>" + fmt(l) + "</white> létání. <gray>(ubývá jen ve vzduchu)" : "<gray>Nemáš žádný čas létání. Získáš ho z truhel."));
            return true;
        }
        if (staffFly(p)) { p.sendMessage(pl.msg("<gray>Létání máš i bez času. <dark_gray>(uloženo: " + fmt(l) + ")")); return true; }
        if (on(u) && managed.contains(u)) {
            setOn(u, false);
            stop(p, "<yellow>🪶 Létání vypnuto. <gray>Zbývá " + fmt(l) + ".");
            return true;
        }
        if (l <= 0) { p.sendMessage(pl.msg("<red>Nemáš žádný čas létání. <gray>Získáš ho z truhel.")); return true; }
        if (!worldOk(p)) { p.sendMessage(pl.msg("<red>Tady se létat nedá.")); return true; }
        setOn(u, true);
        apply(p);
        p.sendMessage(pl.msg("<#7ee8ff>🪶 Létání zapnuto! <white>Zbývá " + fmt(l) + "</white>. <gray>Dvakrát zmáčkni mezerník. Čas ubývá jen ve vzduchu."));
        return true;
    }

    /** /letani check <hráč> – pro A-Team: odkud má hráč létání (truhla / rank / creative / nic → podezřelé). */
    private boolean check(CommandSender s, String[] a) {
        if (!s.hasPermission("wylextras.flycheck") && !s.hasPermission("wylextras.admin")) { s.sendMessage(pl.msg("<red>Na tohle nemáš oprávnění.")); return true; }
        if (a.length < 2) { s.sendMessage(pl.msg("<gray>Použití: <white>/letani check <hráč>")); return true; }
        Player t = Bukkit.getPlayerExact(a[1]);
        if (t == null) {
            @SuppressWarnings("deprecation") OfflinePlayer o = Bukkit.getOfflinePlayer(a[1]);
            long l = left(o.getUniqueId());
            s.sendMessage(pl.msg("<gray>" + a[1] + " není online. Čas létání z truhel: <white>" + (l > 0 ? fmt(l) : "žádný") + "</white>."));
            return true;
        }
        UUID u = t.getUniqueId();
        long l = left(u);
        boolean flying = t.isFlying(), allow = t.getAllowFlight(), glide = t.isGliding();
        GameMode gm = t.getGameMode();
        String source;
        if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) source = "<green>herní režim " + gm.name().toLowerCase(Locale.ROOT) + "</green>";
        else if (t.hasPermission("realmcore.fly")) source = "<green>/fly z ranku nebo práv</green> <dark_gray>(realmcore.fly)</dark_gray>";
        else if (managed.contains(u) && on(u) && l > 0) source = "<green>létání z truhel</green> <gray>(zbývá " + fmt(l) + ")</gray>";
        else if (allow) source = "<yellow>server mu let povolil, ale ne přes truhly ani rank</yellow> <gray>– nejspíš /tempfly nebo jiný plugin</gray>";
        else source = "<red>nic – server mu létání nepovolil</red>";
        s.sendMessage(pl.msg("<#7ee8ff>🪶 Kontrola létání: <white>" + t.getName()));
        s.sendMessage(pl.msg("<gray>Teď: " + (glide ? "<white>letí s elytrou</white>" : flying ? "<white>létá</white>" : "<white>nelétá</white>")
                + " <dark_gray>|</dark_gray> povoleno: " + (allow ? "<green>ano" : "<red>ne") + "<gray> <dark_gray>|</dark_gray> režim: <white>" + gm.name().toLowerCase(Locale.ROOT)));
        s.sendMessage(pl.msg("<gray>Odkud: " + source));
        s.sendMessage(pl.msg("<gray>Čas z truhel: <white>" + (l > 0 ? fmt(l) : "žádný") + "</white>" + (on(u) ? " <green>(zapnuto)" : " <dark_gray>(vypnuto)")));
        if (!allow && !glide && gm != GameMode.CREATIVE && gm != GameMode.SPECTATOR)
            s.sendMessage(pl.msg("<gold>➜ Pokud ho vidíš létat, server mu let nepovolil = <red>podezření na cheat</red>. Zkontroluj <white>/grim alerts</white> a nahraj důkaz."));
        return true;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { Bukkit.getScheduler().runTaskLater(pl, () -> apply(e.getPlayer()), 40L); }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) { Bukkit.getScheduler().runTaskLater(pl, () -> apply(e.getPlayer()), 10L); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { managed.remove(e.getPlayer().getUniqueId()); save(); }

    /** V boji s hráčem se létání shodí (dá se hned zase vzlétnout). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPvp(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player v)) return;
        Player d = e.getDamager() instanceof Player x ? x : (e.getDamager() instanceof org.bukkit.entity.Projectile pr && pr.getShooter() instanceof Player y ? y : null);
        if (d == null) return;
        for (Player p : new Player[]{v, d}) if (managed.contains(p.getUniqueId()) && p.isFlying()) p.setFlying(false);
    }
}
