package cz.wylvarion.petbattle;

import org.bukkit.configuration.ConfigurationSection;

import java.util.Locale;

/** Jedna schopnost peta (načtená z abilities.yml). */
public final class Ability {
    public enum Kind { MELEE, RANGED, SELF }

    public final String id, name, desc;
    public final Family type;
    public final Kind kind;
    public final double power;        // základní síla (0 = nedělá poškození)
    public final int cooldown;        // v kolech
    public final int accuracy;        // 0–100
    public final int hits;            // počet ran (multi)
    public final boolean first;       // jde vždy první
    // efekty
    public final int dotRounds; public final double dotPower;
    public final double healPct;
    public final int shieldRounds; public final double shieldPct;
    public final int stunChance;
    public final int buffRounds; public final double buffPct;
    public final int weakRounds; public final double weakPct;
    public final double drainPct;
    public final double recoilPct;
    public final double executeBelow;

    private Ability(String id, Family type, ConfigurationSection s) {
        this.id = id;
        this.type = type;
        this.name = s.getString("name", id);
        this.desc = s.getString("desc", "");
        Kind k;
        try { k = Kind.valueOf(s.getString("kind", "MELEE").toUpperCase(Locale.ROOT)); } catch (Exception e) { k = Kind.MELEE; }
        this.kind = k;
        this.power = s.getDouble("power", 0);
        this.cooldown = s.getInt("cooldown", 0);
        this.accuracy = s.getInt("accuracy", 100);
        this.hits = Math.max(1, s.getInt("hits", 1));
        this.first = s.getBoolean("first", false);
        this.dotRounds = s.getInt("dot.rounds", 0);
        this.dotPower = s.getDouble("dot.power", 0);
        this.healPct = s.getDouble("heal", 0);
        this.shieldRounds = s.getInt("shield.rounds", 0);
        this.shieldPct = s.getDouble("shield.percent", 0);
        this.stunChance = s.getInt("stun", 0);
        this.buffRounds = s.getInt("buff.rounds", 0);
        this.buffPct = s.getDouble("buff.percent", 0);
        this.weakRounds = s.getInt("weaken.rounds", 0);
        this.weakPct = s.getDouble("weaken.percent", 0);
        this.drainPct = s.getDouble("drain", 0);
        this.recoilPct = s.getDouble("recoil", 0);
        this.executeBelow = s.getDouble("execute-below", 0);
    }

    public static Ability of(String id, Family type, ConfigurationSection s) {
        return new Ability(id, type, s);
    }

    public boolean damaging() { return power > 0; }

    /** Krátký popis pro tooltip / /pb info. */
    public String summary() {
        StringBuilder b = new StringBuilder();
        if (damaging()) {
            b.append("§fSíla §c").append((int) power);
            if (hits > 1) b.append(" §7× ").append(hits);
            b.append(" §8| §7přesnost ").append(accuracy).append(" %");
        }
        if (cooldown > 0) b.append(b.length() > 0 ? " §8| " : "").append("§7cooldown §f").append(cooldown).append(cooldown == 1 ? " kolo" : (cooldown < 5 ? " kola" : " kol"));
        if (!desc.isEmpty()) b.append("\n§7").append(desc);
        return b.toString();
    }
}
