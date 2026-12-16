package cz.wylvarion.petbattle;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;

import java.util.ArrayList;
import java.util.List;

/** Jeden pet v souboji (stav, efekty, cooldowny). */
final class Combatant {
    final Player owner;           // null = počítač (trénink)
    final String ownerName;
    final String petId, mob, name;
    final Family family;
    final Breed breed;
    final int level;
    final double maxHp, power, speed;
    double hp;
    final Ability[] abilities;
    final int[] cd = new int[4];

    LivingEntity entity;
    TextDisplay label;
    Location home;

    int chosen = -1;
    boolean acted;
    boolean stunned;
    int shieldRounds; double shieldPct;
    int buffRounds; double buffPct;
    int weakRounds; double weakPct;
    boolean dragonBonus;
    boolean undeadUsed; int undeadDoom;
    boolean mechUsed;
    final List<Dot> dots = new ArrayList<>();

    static final class Dot {
        int rounds; final double perTick; final Family type;
        Dot(int rounds, double perTick, Family type) { this.rounds = rounds; this.perTick = perTick; this.type = type; }
    }

    Combatant(Player owner, String ownerName, String petId, String mob, String name, Family family, Breed breed, int level, Ability[] abilities) {
        this.owner = owner; this.ownerName = ownerName;
        this.petId = petId; this.mob = mob; this.name = name;
        this.family = family; this.breed = breed; this.level = level;
        this.abilities = abilities;
        double l = 1 + (Math.max(1, Math.min(200, level)) - 1) * 24.0 / 199.0;
        this.maxHp = Math.round((100 + 50 * l) * breed.hp);
        this.power = Math.round((8 + 10 * l) * breed.power);
        this.speed = Math.round((8 + 10 * l) * breed.speed);
        this.hp = maxHp;
    }

    boolean alive() { return hp > 0 || undeadDoom > 0; }
    boolean ai() { return owner == null; }

    double effectiveSpeed() {
        return speed * (family == Family.LETAJICI && hp > maxHp * 0.5 ? 1.5 : 1.0);
    }

    String hpText() { return (int) Math.ceil(Math.max(0, hp)) + "/" + (int) maxHp; }

    String statusIcons() {
        StringBuilder b = new StringBuilder();
        if (shieldRounds > 0) b.append(" §b🛡").append(shieldRounds);
        if (buffRounds > 0) b.append(" §c⚔").append(buffRounds);
        if (weakRounds > 0) b.append(" §5☠").append(weakRounds);
        if (!dots.isEmpty()) b.append(" §6🔥");
        if (stunned) b.append(" §e💫");
        if (undeadDoom > 0) b.append(" §8☠ poslední kolo");
        return b.toString();
    }
}
