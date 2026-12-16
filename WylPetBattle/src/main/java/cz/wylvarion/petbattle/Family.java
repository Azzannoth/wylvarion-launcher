package cz.wylvarion.petbattle;

import org.bukkit.Particle;

/** Rodiny petů (jako ve WoW). Každá má silný a slabý typ a pasivní schopnost. */
public enum Family {
    HUMANOID("Humanoid", "§e", Particle.CRIT, "Po každém útoku si vyléčí 4 % života."),
    DRAK("Drak", "§5", Particle.FLAME, "Když srazí soupeře pod 50 % života, další schopnost dá o 50 % víc."),
    LETAJICI("Létající", "§f", Particle.CLOUD, "Nad 50 % života je o 50 % rychlejší."),
    NEMRTVY("Nemrtvý", "§8", Particle.SOUL, "Po smrti vydrží ještě jedno kolo."),
    ZVIRATKO("Zvířátko", "§a", Particle.HAPPY_VILLAGER, "Nedá se omráčit."),
    MAGICKY("Magický", "§d", Particle.WITCH, "Jedna rána mu nevezme víc než 35 % života."),
    ELEMENTAL("Elementál", "§6", Particle.LAVA, "Poškození v čase (hoření, jed) mu dává jen polovinu."),
    SELMA("Šelma", "§c", Particle.SWEEP_ATTACK, "Pod 50 % života dává o 25 % víc poškození."),
    VODNI("Vodní", "§b", Particle.SPLASH, "Poškození v čase mu dává o 25 % méně a hojí se o 25 % víc."),
    MECHANICKY("Mechanický", "§7", Particle.ELECTRIC_SPARK, "Jednou za souboj se po smrti opraví na 20 % života.");

    public final String name, color, passive;
    public final Particle particle;

    Family(String name, String color, Particle particle, String passive) {
        this.name = name; this.color = color; this.particle = particle; this.passive = passive;
    }

    public String colored() { return color + name; }

    /** Proti komu je útok tohoto typu silný (+50 %). */
    public Family strongVs() {
        return switch (this) {
            case HUMANOID -> DRAK;
            case DRAK -> MAGICKY;
            case LETAJICI -> VODNI;
            case NEMRTVY -> HUMANOID;
            case ZVIRATKO -> NEMRTVY;
            case MAGICKY -> LETAJICI;
            case ELEMENTAL -> MECHANICKY;
            case SELMA -> ZVIRATKO;
            case VODNI -> ELEMENTAL;
            case MECHANICKY -> SELMA;
        };
    }

    /** Proti komu je útok tohoto typu slabý (−33 %). */
    public Family weakVs() {
        return switch (this) {
            case HUMANOID -> SELMA;
            case DRAK -> NEMRTVY;
            case LETAJICI -> DRAK;
            case NEMRTVY -> VODNI;
            case ZVIRATKO -> HUMANOID;
            case MAGICKY -> MECHANICKY;
            case ELEMENTAL -> ZVIRATKO;
            case SELMA -> LETAJICI;
            case VODNI -> MAGICKY;
            case MECHANICKY -> ELEMENTAL;
        };
    }

    public double modifierAgainst(Family target) {
        if (strongVs() == target) return 1.5;
        if (weakVs() == target) return 2.0 / 3.0;
        return 1.0;
    }

    public static Family parse(String s) {
        if (s == null) return null;
        String n = s.trim().toUpperCase(java.util.Locale.ROOT)
                .replace("Á", "A").replace("É", "E").replace("Í", "I").replace("Ý", "Y").replace("Ř", "R")
                .replace("Ž", "Z").replace("Č", "C").replace("Ě", "E").replace("Š", "S").replace("Ů", "U");
        for (Family f : values()) {
            String fn = f.name.toUpperCase(java.util.Locale.ROOT)
                    .replace("Á", "A").replace("É", "E").replace("Í", "I").replace("Ý", "Y").replace("Ř", "R")
                    .replace("Ž", "Z").replace("Č", "C").replace("Ě", "E").replace("Š", "S").replace("Ů", "U");
            if (f.name().equals(n) || fn.equals(n)) return f;
        }
        return null;
    }
}
