package cz.wylvarion.petbattle;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.util.Vector;

import java.util.*;

/** Tahový souboj dvou petů (WoW styl). */
final class Battle {
    private static final LegacyComponentSerializer LEG = LegacyComponentSerializer.legacySection();
    private static final String P = PetBattle.P;

    final PetBattle pl;
    final Combatant a, b;           // a = vyzyvatel (pet1), b = soupeř (pet2 / AI)
    final boolean training;
    final Location backA, backB;
    final Random rnd = new Random();
    final Map<UUID, Scoreboard> oldBoards = new HashMap<>();
    BossBar barA, barB;
    BukkitTask ticker;
    int round = 0;
    int selectLeft = 0;
    boolean selecting = false, done = false;
    Combatant result;

    Battle(PetBattle pl, Combatant a, Combatant b, boolean training) {
        this.pl = pl; this.a = a; this.b = b; this.training = training;
        backA = a.owner != null ? a.owner.getLocation() : null;
        backB = b.owner != null ? b.owner.getLocation() : null;
    }

    List<Player> players() {
        List<Player> l = new ArrayList<>();
        if (a.owner != null && a.owner.isOnline()) l.add(a.owner);
        if (b.owner != null && b.owner.isOnline()) l.add(b.owner);
        return l;
    }

    boolean has(Player p) {
        return (a.owner != null && a.owner.getUniqueId().equals(p.getUniqueId())) || (b.owner != null && b.owner.getUniqueId().equals(p.getUniqueId()));
    }

    Combatant of(Player p) { return a.owner != null && a.owner.getUniqueId().equals(p.getUniqueId()) ? a : b; }
    Combatant enemy(Combatant c) { return c == a ? b : a; }

    boolean isArenaEntity(Entity e) {
        UUID u = e.getUniqueId();
        return (a.entity != null && a.entity.getUniqueId().equals(u)) || (b.entity != null && b.entity.getUniqueId().equals(u));
    }

    // ───────────────────────── Start ─────────────────────────
    boolean start() {
        Location s1 = pl.loc("arena.pet1"), s2 = pl.loc("arena.pet2");
        a.entity = pl.spawnCopy(a.mob, s1);
        b.entity = pl.spawnCopy(b.mob, s2);
        if (a.entity == null || b.entity == null) { cleanupEntities(); return false; }
        face(a, b); face(b, a);
        a.home = a.entity.getLocation().clone(); b.home = b.entity.getLocation().clone();
        a.label = label(a); b.label = label(b);
        if (a.owner != null) { a.owner.teleport(pl.loc("arena.hrac1")); prepPlayer(a.owner); }
        if (b.owner != null) { b.owner.teleport(pl.loc("arena.hrac2") != null ? pl.loc("arena.hrac2") : pl.loc("arena.hrac1")); prepPlayer(b.owner); }
        barA = Bukkit.createBossBar("", BarColor.BLUE, BarStyle.SEGMENTED_10);
        barB = Bukkit.createBossBar("", BarColor.RED, BarStyle.SEGMENTED_10);
        refresh();
        String vs = "§f" + a.ownerName + " §8(" + a.family.colored() + " §f" + a.name + " §7lvl " + a.level + "§8) §d⚔ §f" + b.ownerName + " §8(" + b.family.colored() + " §f" + b.name + " §7lvl " + b.level + "§8)";
        if (training) { for (Player p : players()) p.sendMessage(P + "Trénink: " + vs); }
        else Bukkit.broadcastMessage(P + vs + " §7– souboj petů začíná!");
        for (Player p : players()) {
            Combatant me = of(p), en = enemy(me);
            p.sendMessage("§8§m                                                  ");
            p.sendMessage(P + "Tvůj pet: " + me.family.colored() + " §f" + me.name + " §8| " + me.breed.label() + " §8| §7❤ §f" + (int) me.maxHp + " §7⚔ §f" + (int) me.power + " §7» §f" + (int) me.speed);
            p.sendMessage("§7  Soupeř: " + en.family.colored() + " §f" + en.name + " §8| §7tvoje " + me.family.colored() + " §7útoky jsou §asilné proti " + me.family.strongVs().colored() + "§7, §cslabé proti " + me.family.weakVs().colored());
            p.sendMessage("§7  Schopnosti vybíráš klávesami §f1 2 3 4 §7(hotbar) nebo kliknutím v chatu.");
            p.sendMessage("§8§m                                                  ");
        }
        ticker = Bukkit.getScheduler().runTaskTimer(pl, this::tick, 1L, 2L);
        Bukkit.getScheduler().runTaskLater(pl, this::nextRound, 60L);
        return true;
    }

    private void prepPlayer(Player p) {
        oldBoards.put(p.getUniqueId(), p.getScoreboard());
        p.getInventory().setHeldItemSlot(8);
        p.setScoreboard(Bukkit.getScoreboardManager().getNewScoreboard());
    }

    private void face(Combatant c, Combatant other) {
        Location l = c.entity.getLocation();
        Vector d = other.entity.getLocation().toVector().subtract(l.toVector());
        l.setDirection(d);
        l.setPitch(0);
        c.entity.teleport(l);
        try { c.entity.setAI(false); } catch (Throwable ignored) { }
        try { c.entity.setPersistent(false); } catch (Throwable ignored) { }
        try { c.entity.setRemoveWhenFarAway(false); } catch (Throwable ignored) { }
    }

    private TextDisplay label(Combatant c) {
        Location at = labelLoc(c);
        return at.getWorld().spawn(at, TextDisplay.class, t -> {
            t.setBillboard(Display.Billboard.CENTER);
            t.setPersistent(false);
            t.setShadowed(true);
            t.setBackgroundColor(org.bukkit.Color.fromARGB(110, 0, 0, 0));
            t.text(LEG.deserialize(labelText(c)));
        });
    }

    private Location labelLoc(Combatant c) {
        double h = 2.2;
        try { h = Math.max(1.2, c.entity.getBoundingBox().getHeight() + 0.6); } catch (Throwable ignored) { }
        return c.entity.getLocation().add(0, h, 0);
    }

    private String labelText(Combatant c) {
        double pct = Math.max(0, c.hp) / c.maxHp;
        int full = (int) Math.round(pct * 10);
        String col = pct > 0.5 ? "§a" : pct > 0.25 ? "§e" : "§c";
        return "§f§l" + c.name + "\n" + c.family.colored() + " §8• §7lvl " + c.level + " §8• " + c.breed.code
                + "\n" + col + "❤ " + c.hpText() + " " + col + "▮".repeat(full) + "§8" + "▮".repeat(10 - full) + c.statusIcons();
    }

    // ───────────────────────── Průběh ─────────────────────────
    private void tick() {
        if (done) return;
        for (Combatant c : new Combatant[]{a, b}) {
            if (c.entity == null || !c.entity.isValid()) { finish(null, "§cPet zmizel z arény, souboj se ruší."); return; }
            if (c.label != null && c.label.isValid()) c.label.teleport(labelLoc(c));
        }
        for (Player p : players()) {
            if (!p.getWorld().equals(a.home.getWorld()) || p.getLocation().distanceSquared(a.home) > 60 * 60) {
                finish(enemy(of(p)).owner, "§e" + p.getName() + " §7odešel z arény a prohrává.");
                return;
            }
        }
    }

    private void nextRound() {
        if (done) return;
        round++;
        a.chosen = b.chosen = -1;
        a.acted = b.acted = false;
        selecting = true;
        selectLeft = pl.getConfig().getInt("battle.turn-seconds", 20);
        if (a.ai()) a.chosen = aiChoose(a);
        if (b.ai()) b.chosen = aiChoose(b);
        for (Player p : players()) {
            sendChoices(p);
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 1.6f);
        }
        refresh();
        countdown();
    }

    private void countdown() {
        if (done || !selecting) return;
        if ((a.chosen >= 0 || a.stunned) && (b.chosen >= 0 || b.stunned)) { selecting = false; resolve(); return; }
        if (selectLeft <= 0) {
            for (Combatant c : new Combatant[]{a, b}) if (c.chosen < 0 && !c.stunned) {
                c.chosen = firstReady(c);
                if (c.owner != null) c.owner.sendMessage(P + "§7Čas vypršel – pet použil §f" + c.abilities[c.chosen].name + "§7.");
            }
            selecting = false; resolve(); return;
        }
        for (Player p : players()) {
            Combatant me = of(p);
            String st = me.stunned ? "§e💫 Tvůj pet je omráčený, toto kolo vynechá." : me.chosen >= 0 ? "§a✔ Vybráno: §f" + me.abilities[me.chosen].name + " §7– čeká se na soupeře" : "§fVyber schopnost: §e1 2 3 4";
            p.sendActionBar(LEG.deserialize("§d⚔ Kolo " + round + " §8| §7⏱ §f" + selectLeft + " s §8| " + st));
        }
        selectLeft--;
        Bukkit.getScheduler().runTaskLater(pl, this::countdown, 20L);
    }

    void choose(Player p, int slot) {
        if (done || !selecting) return;
        Combatant me = of(p);
        if (me.stunned) { p.sendMessage(P + "§eTvůj pet je omráčený, toto kolo nic neudělá."); return; }
        if (slot < 0 || slot > 3) return;
        if (me.cd[slot] > 0) {
            p.sendMessage(P + "§c" + me.abilities[slot].name + " §7se dá použít až za §f" + me.cd[slot] + " " + kol(me.cd[slot]) + "§7.");
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6f, 1.2f);
            return;
        }
        me.chosen = slot;
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.4f);
        p.sendActionBar(LEG.deserialize("§a✔ Vybráno: §f" + me.abilities[slot].name));
        refreshBoard(p);
        if ((a.chosen >= 0 || a.stunned) && (b.chosen >= 0 || b.stunned)) { selecting = false; resolve(); }
    }

    private int firstReady(Combatant c) {
        for (int i = 0; i < 4; i++) if (c.cd[i] == 0) return i;
        return 0;
    }

    private static String kol(int n) { return n == 1 ? "kolo" : n < 5 ? "kola" : "kol"; }

    // ───────────────────────── Vyhodnocení kola ─────────────────────────
    private void resolve() {
        if (done) return;
        List<Combatant> order = new ArrayList<>(List.of(a, b));
        order.sort((x, y) -> {
            boolean fx = x.chosen >= 0 && x.abilities[x.chosen].first, fy = y.chosen >= 0 && y.abilities[y.chosen].first;
            if (fx != fy) return fx ? -1 : 1;
            int c = Double.compare(y.effectiveSpeed(), x.effectiveSpeed());
            return c != 0 ? c : (rnd.nextBoolean() ? -1 : 1);
        });
        List<Runnable> steps = new ArrayList<>();
        for (Combatant c : order) steps.add(() -> act(c));
        steps.add(this::endRound);
        runSteps(steps, 0);
    }

    private void runSteps(List<Runnable> steps, int i) {
        if (done || i >= steps.size()) return;
        steps.get(i).run();
        if (done) return;
        Bukkit.getScheduler().runTaskLater(pl, () -> runSteps(steps, i + 1), 34L);
    }

    private void act(Combatant c) {
        if (done || !c.alive()) return;
        Combatant t = enemy(c);
        c.acted = true;
        if (c.stunned) {
            c.stunned = false;
            floating(c, "§e💫 Omráčený", 0);
            say("§f" + c.name + " §eje omráčený a nemůže nic udělat.");
            refresh();
            return;
        }
        int slot = c.chosen < 0 ? firstReady(c) : c.chosen;
        Ability ab = c.abilities[slot];
        c.cd[slot] = ab.cooldown + (ab.cooldown > 0 ? 1 : 0); // +1, protože na konci kola se hned odečte
        say(c.family.color + c.name + " §7použil §f" + ab.name + "§7.");
        switch (ab.kind) {
            case SELF -> { selfFx(c, ab); applySelf(c, ab); refresh(); }
            case MELEE -> lunge(c, t, () -> hit(c, t, ab));
            case RANGED -> beam(c, t, ab, () -> hit(c, t, ab));
        }
    }

    private void applySelf(Combatant c, Ability ab) {
        if (ab.healPct > 0) {
            double h = c.maxHp * ab.healPct / 100.0 * (c.family == Family.VODNI ? 1.25 : 1.0);
            heal(c, h);
        }
        if (ab.shieldRounds > 0) { c.shieldRounds = ab.shieldRounds + 1; c.shieldPct = ab.shieldPct; floating(c, ab.shieldPct >= 100 ? "§b☁ Mimo dosah" : "§b🛡 Štít", 0); }
        if (ab.buffRounds > 0) { c.buffRounds = ab.buffRounds + 1; c.buffPct = ab.buffPct; floating(c, "§c⚔ +" + (int) ab.buffPct + " % síla", 0); }
    }

    private void hit(Combatant c, Combatant t, Ability ab) {
        if (done) return;
        if (ab.weakRounds > 0 && !ab.damaging()) {
            if (rnd.nextInt(100) >= ab.accuracy) { miss(t); return; }
            t.weakRounds = ab.weakRounds + 1; t.weakPct = ab.weakPct;
            floating(t, "§5☠ Oslaben", 0);
            sound(t, Sound.ENTITY_WITHER_AMBIENT, 0.5f, 1.6f);
            refresh();
            return;
        }
        if (!ab.damaging() && ab.stunChance > 0) {
            if (rnd.nextInt(100) >= ab.accuracy) { miss(t); return; }
            stun(t, ab.stunChance);
            refresh();
            return;
        }
        double total = 0;
        boolean anyHit = false;
        for (int i = 0; i < ab.hits; i++) {
            if (!t.alive()) break;
            if (rnd.nextInt(100) >= ab.accuracy) { miss(t); continue; }
            if (t.shieldRounds > 0 && t.shieldPct >= 100) { floating(t, "§b☁ Uhnul!", i * 0.25); sound(t, Sound.ENTITY_BREEZE_JUMP, 0.6f, 1.4f); continue; }
            anyHit = true;
            total += damage(c, t, ab, ab.power, i);
        }
        if (anyHit) {
            if (ab.dotRounds > 0 && t.alive()) {
                t.dots.add(new Combatant.Dot(ab.dotRounds, ab.dotPower * (1 + c.power / 20.0), ab.type));
            }
            if (ab.stunChance > 0 && t.alive() && rnd.nextInt(100) < ab.stunChance) stun(t, 100);
            if (ab.drainPct > 0 && total > 0) heal(c, total * ab.drainPct / 100.0);
            if (ab.recoilPct > 0 && total > 0) {
                double r = Math.round(total * ab.recoilPct / 100.0);
                c.hp -= r; floating(c, "§c-" + (int) r, 0); checkDeath(c);
            }
            if (c.family == Family.HUMANOID && total > 0) heal(c, c.maxHp * 0.04);
            if (c.family == Family.DRAK && t.hp < t.maxHp * 0.5) c.dragonBonus = true;
        }
        refresh();
        checkEnd();
    }

    private double damage(Combatant c, Combatant t, Ability ab, double base, int idx) {
        double mod = ab.type.modifierAgainst(t.family);
        double d = base * (1 + c.power / 20.0) * mod;
        if (c.buffRounds > 0) d *= 1 + c.buffPct / 100.0;
        if (c.family == Family.SELMA && c.hp < c.maxHp * 0.5) d *= 1.25;
        if (c.dragonBonus) { d *= 1.5; c.dragonBonus = false; }
        if (t.weakRounds > 0) d *= 1 + t.weakPct / 100.0;
        if (ab.executeBelow > 0 && t.hp < t.maxHp * ab.executeBelow / 100.0) d *= 2;
        boolean crit = rnd.nextDouble() < pl.getConfig().getDouble("battle.crit-chance", 0.05);
        if (crit) d *= 1.5;
        if (t.shieldRounds > 0) d *= 1 - t.shieldPct / 100.0;
        if (t.family == Family.MAGICKY) d = Math.min(d, t.maxHp * 0.35);
        d = Math.max(1, Math.round(d));
        t.hp -= d;
        String extra = mod > 1.01 ? " §a▲ Silné!" : mod < 0.99 ? " §7▼ Slabé" : "";
        floating(t, (crit ? "§6§lKRIT! " : "") + "§c-" + (int) d + extra, idx * 0.25);
        hitFx(t, ab.type, crit);
        checkDeath(t);
        return d;
    }

    private void stun(Combatant t, int chance) {
        if (t.family == Family.ZVIRATKO) { floating(t, "§a✦ Imunní", 0); return; }
        if (rnd.nextInt(100) >= chance) return;
        t.stunned = true;
        floating(t, "§e💫 Omráčen!", 0.2);
        sound(t, Sound.BLOCK_ANVIL_LAND, 0.4f, 1.8f);
    }

    private void heal(Combatant c, double h) {
        h = Math.round(h);
        if (h <= 0 || c.hp <= 0) return;
        double before = c.hp;
        c.hp = Math.min(c.maxHp, c.hp + h);
        int got = (int) (c.hp - before);
        if (got > 0) {
            floating(c, "§a+" + got, 0.1);
            c.entity.getWorld().spawnParticle(Particle.HEART, c.entity.getLocation().add(0, 1.2, 0), 6, 0.5, 0.5, 0.5, 0);
            sound(c, Sound.ENTITY_PLAYER_LEVELUP, 0.4f, 1.8f);
        }
    }

    private void miss(Combatant t) {
        floating(t, "§7Vedle!", 0);
        sound(t, Sound.ENTITY_PLAYER_ATTACK_NODAMAGE, 0.7f, 1.0f);
    }

    private void checkDeath(Combatant c) {
        if (c.hp > 0) return;
        if (c.undeadDoom > 0) { c.hp = 0; return; }
        if (c.family == Family.NEMRTVY && !c.undeadUsed) {
            c.undeadUsed = true; c.undeadDoom = 2; c.hp = 0;
            floating(c, "§8☠ Nemrtvý – ještě jedno kolo!", 0.3);
            sound(c, Sound.ENTITY_ZOMBIE_VILLAGER_CONVERTED, 0.6f, 0.8f);
            return;
        }
        if (c.family == Family.MECHANICKY && !c.mechUsed) {
            c.mechUsed = true; c.hp = Math.round(c.maxHp * 0.2);
            floating(c, "§7⚙ Opraveno na 20 %!", 0.3);
            sound(c, Sound.BLOCK_ANVIL_USE, 0.6f, 1.4f);
        }
    }

    private void endRound() {
        if (done) return;
        for (Combatant c : new Combatant[]{a, b}) {
            // DoT
            Iterator<Combatant.Dot> it = c.dots.iterator();
            double dotDmg = 0;
            while (it.hasNext()) {
                Combatant.Dot d = it.next();
                double x = d.perTick * d.type.modifierAgainst(c.family);
                if (c.family == Family.ELEMENTAL) x *= 0.5;
                if (c.family == Family.VODNI) x *= 0.75;
                dotDmg += x;
                if (--d.rounds <= 0) it.remove();
            }
            if (dotDmg > 0 && c.alive()) {
                if (c.family == Family.MAGICKY) dotDmg = Math.min(dotDmg, c.maxHp * 0.35);
                dotDmg = Math.max(1, Math.round(dotDmg));
                if (c.undeadDoom == 0) { c.hp -= dotDmg; floating(c, "§6🔥 -" + (int) dotDmg, 0); checkDeath(c); }
            }
            if (c.shieldRounds > 0) c.shieldRounds--;
            if (c.buffRounds > 0) c.buffRounds--;
            if (c.weakRounds > 0) c.weakRounds--;
            for (int i = 0; i < 4; i++) if (c.cd[i] > 0) c.cd[i]--;
            if (c.undeadDoom > 0 && --c.undeadDoom == 0) { c.hp = 0; floating(c, "§8☠ Padl", 0); }
        }
        refresh();
        if (checkEnd()) return;
        int max = pl.getConfig().getInt("battle.max-rounds", 30);
        if (round >= max) {
            double ra = Math.max(0, a.hp) / a.maxHp, rb = Math.max(0, b.hp) / b.maxHp;
            if (Math.abs(ra - rb) < 0.001) finish(null, "§7Došla kola – §fremíza§7!");
            else finish(ra > rb ? a.owner : b.owner, "§7Došla kola, rozhodl zbývající život.", ra > rb ? a : b);
            return;
        }
        Bukkit.getScheduler().runTaskLater(pl, this::nextRound, 20L);
    }

    private boolean checkEnd() {
        if (done) return true;
        boolean da = !a.alive(), db = !b.alive();
        if (!da && !db) return false;
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            if (da && db) finish(null, "§7Oba peti padli – §fremíza§7!");
            else finish(da ? b.owner : a.owner, null, da ? b : a);
        }, 25L);
        done = true; // zastaví další kroky, finish() si to přepne
        return true;
    }

    // ───────────────────────── Konec ─────────────────────────
    void finish(Player winner, String reason) { finish(winner, reason, winner == null ? null : (a.owner != null && a.owner.equals(winner) ? a : b)); }

    void finish(Player winnerPlayer, String reason, Combatant winner) {
        if (pl.battle != this) return;
        done = true;
        selecting = false;
        if (ticker != null) ticker.cancel();
        try { barA.removeAll(); barB.removeAll(); } catch (Throwable ignored) { }
        if (reason != null) for (Player p : players()) p.sendMessage(P + reason);
        result = winner;
        Combatant loser = winner == null ? null : enemy(winner);
        if (winner != null) {
            if (loser != null && loser.entity != null && loser.entity.isValid()) {
                loser.entity.getWorld().spawnParticle(Particle.POOF, loser.entity.getLocation().add(0, 1, 0), 30, 0.5, 0.6, 0.5, 0.02);
            }
            if (winner.entity != null && winner.entity.isValid()) {
                winner.entity.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, winner.entity.getLocation().add(0, 1.2, 0), 60, 0.6, 0.8, 0.6, 0.3);
                winner.entity.getWorld().playSound(winner.entity.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.0f);
            }
            String msg = "§a§l" + winner.ownerName + " §7vyhrál/a souboj petů! §8(" + winner.name + " porazil " + loser.name + ")";
            if (training) { for (Player p : players()) p.sendMessage(P + msg); }
            else Bukkit.broadcastMessage(P + msg);
            if (winner.owner != null) winner.owner.showTitle(net.kyori.adventure.title.Title.title(LEG.deserialize("§a§lVÍTĚZSTVÍ!"), LEG.deserialize("§7Tvůj pet vyhrál souboj")));
            if (loser.owner != null) loser.owner.showTitle(net.kyori.adventure.title.Title.title(LEG.deserialize("§c§lPROHRA"), LEG.deserialize("§7Příště to vyjde!")));
        }
        pl.onFinish(this, winner, loser);
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            cleanupEntities();
            for (Player p : players()) {
                Scoreboard old = oldBoards.get(p.getUniqueId());
                p.setScoreboard(old != null ? old : Bukkit.getScoreboardManager().getMainScoreboard());
            }
            if (a.owner != null && a.owner.isOnline() && backA != null) a.owner.teleport(backA);
            if (b.owner != null && b.owner.isOnline() && backB != null) b.owner.teleport(backB);
            pl.afterBattle(this);
        }, 70L);
        pl.battle = null;
    }

    void cleanupEntities() {
        for (Combatant c : new Combatant[]{a, b}) {
            try { if (c.entity != null) c.entity.remove(); } catch (Throwable ignored) { }
            try { if (c.label != null) c.label.remove(); } catch (Throwable ignored) { }
        }
    }

    // ───────────────────────── Zobrazení ─────────────────────────
    void refresh() {
        if (barA == null) return;
        barA.setTitle(a.family.colored() + " §f" + a.name + " §7(" + a.ownerName + ") §7lvl " + a.level + " §c❤ §f" + a.hpText() + a.statusIcons());
        barB.setTitle(b.family.colored() + " §f" + b.name + " §7(" + b.ownerName + ") §7lvl " + b.level + " §c❤ §f" + b.hpText() + b.statusIcons());
        barA.setProgress(Math.max(0, Math.min(1, a.hp / a.maxHp)));
        barB.setProgress(Math.max(0, Math.min(1, b.hp / b.maxHp)));
        for (Player o : Bukkit.getOnlinePlayers()) {
            boolean near = o.getWorld().equals(a.home.getWorld()) && o.getLocation().distanceSquared(a.home) < 45 * 45;
            if (near || has(o)) { if (!barA.getPlayers().contains(o)) { barA.addPlayer(o); barB.addPlayer(o); } }
            else if (barA.getPlayers().contains(o)) { barA.removePlayer(o); barB.removePlayer(o); }
        }
        for (Combatant c : new Combatant[]{a, b}) if (c.label != null && c.label.isValid()) c.label.text(LEG.deserialize(labelText(c)));
        for (Player p : players()) refreshBoard(p);
    }

    private void refreshBoard(Player p) {
        Combatant me = of(p);
        Scoreboard sb = p.getScoreboard();
        Objective old = sb.getObjective("wpb");
        if (old != null) old.unregister();
        Objective o = sb.registerNewObjective("wpb", Criteria.DUMMY, LEG.deserialize("§d§l⚔ Pet Battle §7– kolo " + Math.max(1, round)));
        try { o.numberFormat(NumberFormat.blank()); } catch (Throwable ignored) { }
        o.setDisplaySlot(DisplaySlot.SIDEBAR);
        List<String> lines = new ArrayList<>();
        lines.add("§7" + me.family.colored() + " §f" + me.name);
        lines.add("§c❤ §f" + me.hpText() + " §7⚔ §f" + (int) me.power + " §7» §f" + (int) me.speed);
        lines.add("§r");
        for (int i = 0; i < 4; i++) {
            Ability ab = me.abilities[i];
            String state = me.cd[i] > 0 ? " §8⌛" + me.cd[i] : " §a✔";
            String sel = me.chosen == i ? "§a▶ " : "";
            lines.add(sel + "§e" + (i + 1) + " §f" + ab.name + state);
        }
        lines.add("§r§r");
        lines.add("§7Klávesy §f1–4 §7nebo chat");
        int score = lines.size();
        Set<String> used = new HashSet<>();
        for (String l : lines) {
            String e = l;
            while (!used.add(e)) e = e + "§r";
            o.getScore(e).setScore(score--);
        }
    }

    private void sendChoices(Player p) {
        Combatant me = of(p), en = enemy(me);
        p.sendMessage(LEG.deserialize("§8§m                    §r §d§lKolo " + round + " §8§m                    "));
        if (me.stunned) { p.sendMessage(P + "§e💫 Tvůj pet je omráčený, toto kolo vynechá."); return; }
        Component row = Component.empty();
        for (int i = 0; i < 4; i++) {
            Ability ab = me.abilities[i];
            boolean ready = me.cd[i] == 0;
            double mod = ab.damaging() ? ab.type.modifierAgainst(en.family) : 1;
            String tag = mod > 1.01 ? " §a▲" : mod < 0.99 ? " §7▼" : "";
            String txt = (ready ? "§e[" + (i + 1) + "] §f" : "§8[" + (i + 1) + "] §8") + ab.name + (ready ? tag : " ⌛" + me.cd[i]) + "  ";
            Component btn = LEG.deserialize(txt)
                    .hoverEvent(HoverEvent.showText(LEG.deserialize("§f§l" + ab.name + " §8(" + ab.type.colored() + "§8)\n" + ab.summary()
                            + (mod > 1.01 ? "\n§a▲ Silné proti " + en.family.colored() : mod < 0.99 ? "\n§7▼ Slabé proti " + en.family.colored() : "")
                            + (ready ? "\n\n§eKlikni nebo stiskni " + (i + 1) : "\n\n§cJe na cooldownu"))));
            if (ready) btn = btn.clickEvent(ClickEvent.runCommand("/pb a " + (i + 1)));
            row = row.append(btn);
        }
        p.sendMessage(row);
    }

    private void say(String msg) {
        for (Player p : players()) p.sendMessage("§8» " + msg);
    }

    private void floating(Combatant c, String text, double delaySec) {
        if (c.entity == null) return;
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            if (c.entity == null || !c.entity.isValid()) return;
            Location at = labelLoc(c).add((rnd.nextDouble() - 0.5) * 0.8, 0.5, (rnd.nextDouble() - 0.5) * 0.8);
            TextDisplay t = at.getWorld().spawn(at, TextDisplay.class, d -> {
                d.setBillboard(Display.Billboard.CENTER);
                d.setPersistent(false);
                d.setShadowed(true);
                d.setBackgroundColor(org.bukkit.Color.fromARGB(0, 0, 0, 0));
                d.text(LEG.deserialize(text));
                d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(), new org.joml.AxisAngle4f(), new org.joml.Vector3f(1.4f, 1.4f, 1.4f), new org.joml.AxisAngle4f()));
            });
            new org.bukkit.scheduler.BukkitRunnable() {
                int n = 0;
                @Override public void run() {
                    if (!t.isValid() || n++ > 22) { t.remove(); cancel(); return; }
                    t.teleport(t.getLocation().add(0, 0.05, 0));
                }
            }.runTaskTimer(pl, 1L, 1L);
        }, (long) (delaySec * 20));
    }

    private void lunge(Combatant c, Combatant t, Runnable impact) {
        Location from = c.home.clone();
        Vector dir = t.home.toVector().subtract(from.toVector());
        double dist = dir.length();
        Vector step = dir.clone().normalize().multiply(Math.max(0, dist - 1.6) / 6.0);
        sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.6f, 1.0f);
        new org.bukkit.scheduler.BukkitRunnable() {
            int n = 0;
            @Override public void run() {
                if (done && pl.battle == null) { cancel(); return; }
                if (c.entity == null || !c.entity.isValid()) { cancel(); return; }
                n++;
                if (n <= 6) c.entity.teleport(from.clone().add(step.clone().multiply(n)));
                else if (n == 7) impact.run();
                else if (n <= 13) c.entity.teleport(from.clone().add(step.clone().multiply(13 - n)));
                else { c.entity.teleport(from); cancel(); }
            }
        }.runTaskTimer(pl, 0L, 1L);
    }

    private void beam(Combatant c, Combatant t, Ability ab, Runnable impact) {
        Location s = c.entity.getLocation().add(0, 1.2, 0), e = t.entity.getLocation().add(0, 1.2, 0);
        Vector d = e.toVector().subtract(s.toVector());
        sound(c, Sound.ENTITY_BLAZE_SHOOT, 0.5f, 1.3f);
        new org.bukkit.scheduler.BukkitRunnable() {
            int n = 0;
            @Override public void run() {
                if (c.entity == null || !c.entity.isValid()) { cancel(); return; }
                n++;
                for (int k = 0; k < 3; k++) {
                    double f = Math.min(1, (n - 1 + k / 3.0) / 8.0);
                    Location p = s.clone().add(d.clone().multiply(f));
                    p.getWorld().spawnParticle(ab.type.particle, p, 3, 0.08, 0.08, 0.08, 0.01);
                }
                if (n >= 8) { impact.run(); cancel(); }
            }
        }.runTaskTimer(pl, 0L, 1L);
    }

    private void selfFx(Combatant c, Ability ab) {
        Location l = c.entity.getLocation().add(0, 1, 0);
        Particle p = ab.healPct > 0 ? Particle.HEART : ab.shieldRounds > 0 ? Particle.ENCHANT : Particle.ANGRY_VILLAGER;
        l.getWorld().spawnParticle(p, l, 25, 0.6, 0.8, 0.6, 0.2);
        l.getWorld().spawnParticle(c.family.particle, l, 15, 0.6, 0.8, 0.6, 0.02);
        sound(c, ab.shieldRounds > 0 ? Sound.ITEM_ARMOR_EQUIP_NETHERITE : Sound.BLOCK_BEACON_ACTIVATE, 0.6f, 1.5f);
    }

    private void hitFx(Combatant t, Family type, boolean crit) {
        Location l = t.entity.getLocation().add(0, 1, 0);
        l.getWorld().spawnParticle(type.particle, l, 18, 0.4, 0.5, 0.4, 0.05);
        if (crit) l.getWorld().spawnParticle(Particle.CRIT, l, 25, 0.4, 0.5, 0.4, 0.3);
        sound(t, crit ? Sound.ENTITY_PLAYER_ATTACK_CRIT : Sound.ENTITY_PLAYER_ATTACK_STRONG, 0.8f, 1.0f);
        try { t.entity.playHurtAnimation(0); } catch (Throwable ignored) { }
    }

    private void sound(Combatant c, Sound s, float v, float pitch) {
        if (c.entity != null) c.entity.getWorld().playSound(c.entity.getLocation(), s, v, pitch);
    }

    // ───────────────────────── AI (trénink) ─────────────────────────
    private int aiChoose(Combatant c) {
        Combatant t = enemy(c);
        List<Integer> ready = new ArrayList<>();
        for (int i = 0; i < 4; i++) if (c.cd[i] == 0) ready.add(i);
        if (ready.isEmpty()) return 0;
        for (int i : ready) if (c.abilities[i].healPct > 0 && c.hp < c.maxHp * 0.4) return i;
        for (int i : ready) if (c.abilities[i].stunChance >= 100 && !t.stunned && rnd.nextInt(100) < 50) return i;
        for (int i : ready) {
            Ability ab = c.abilities[i];
            if ((ab.shieldRounds > 0 || ab.buffRounds > 0 || ab.weakRounds > 0) && rnd.nextInt(100) < 25) return i;
        }
        int best = ready.get(0); double bv = -1;
        for (int i : ready) {
            Ability ab = c.abilities[i];
            if (!ab.damaging()) continue;
            double v = ab.power * ab.hits * ab.type.modifierAgainst(t.family) * ab.accuracy / 100.0 * (0.85 + rnd.nextDouble() * 0.3) + ab.dotPower * ab.dotRounds * 0.6;
            if (v > bv) { bv = v; best = i; }
        }
        return best;
    }
}
