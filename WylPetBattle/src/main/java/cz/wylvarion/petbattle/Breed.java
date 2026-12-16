package cz.wylvarion.petbattle;

import java.util.Random;

/** Plemena jako ve WoW (B/B, P/P, S/S, H/H …) – mění poměr života, síly a rychlosti. */
public enum Breed {
    BB("B/B", "Vyvážený", 1.0, 1.0, 1.0),
    PP("P/P", "Silný", 0.9, 1.2, 0.9),
    SS("S/S", "Rychlý", 0.9, 0.9, 1.2),
    HH("H/H", "Odolný", 1.2, 0.9, 0.9),
    PS("P/S", "Útočník", 0.85, 1.1, 1.1),
    HP("H/P", "Bojovník", 1.1, 1.1, 0.85);

    public final String code, name;
    public final double hp, power, speed;

    Breed(String code, String name, double hp, double power, double speed) {
        this.code = code; this.name = name; this.hp = hp; this.power = power; this.speed = speed;
    }

    public String label() { return "§f" + name + " §8(" + code + ")"; }

    public static Breed random(Random r) { return values()[r.nextInt(values().length)]; }

    public static Breed of(String s) {
        if (s == null) return null;
        for (Breed b : values()) if (b.name().equalsIgnoreCase(s) || b.code.equalsIgnoreCase(s)) return b;
        return null;
    }
}
