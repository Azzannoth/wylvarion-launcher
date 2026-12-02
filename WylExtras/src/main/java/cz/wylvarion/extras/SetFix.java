package cz.wylvarion.extras;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.util.*;

/**
 * BossDungeons násobí u PvE setů i atributy (srdíčka, armor, rychlost) koeficientem
 * "pve-efficiency-vs-players" – hráč tak dostane jen půlku toho, co je v popisu setu.
 * Tohle dorovná rozdíl vlastním modifikátorem, bojové bonusy proti hráčům nechává oslabené.
 */
final class SetFix {
    private static final String NS = "bossdungeons";
    private final WylExtras pl;
    private double eff = 1.0;
    private final List<String> pvpPatterns = new ArrayList<>();

    SetFix(WylExtras pl) { this.pl = pl; }

    void start() {
        load();
        Bukkit.getScheduler().runTaskTimer(pl, () -> { for (Player p : Bukkit.getOnlinePlayers()) fix(p); }, 100L, 40L);
    }

    void load() {
        pvpPatterns.clear();
        eff = 1.0;
        File f = new File(pl.getDataFolder().getParentFile(), "BossDungeons/sets.yml");
        if (!f.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        eff = y.getDouble("settings.pve-efficiency-vs-players", 1.0);
        ConfigurationSection sets = y.getConfigurationSection("sets");
        if (sets == null) return;
        for (String id : sets.getKeys(false)) {
            if (!"PVP".equalsIgnoreCase(sets.getString(id + ".type", "PVE"))) continue;
            ConfigurationSection pc = sets.getConfigurationSection(id + ".pieces");
            if (pc == null) continue;
            for (String k : pc.getKeys(false)) {
                String it = pc.getString(k + ".item", "");
                if (it.toLowerCase(Locale.ROOT).startsWith("name:")) pvpPatterns.add(it.substring(5).toLowerCase(Locale.ROOT));
            }
        }
    }

    private boolean wearsPvp(Player p) {
        if (pvpPatterns.isEmpty()) return false;
        int n = 0;
        for (ItemStack it : p.getInventory().getArmorContents()) {
            if (it == null || !it.hasItemMeta() || !it.getItemMeta().hasDisplayName()) continue;
            String name = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                    .serialize(it.getItemMeta().displayName()).toLowerCase(Locale.ROOT);
            for (String pat : pvpPatterns) if (name.contains(pat)) { n++; break; }
        }
        return n >= 2;
    }

    private void fix(Player p) {
        boolean active = eff > 0 && eff < 1 && !wearsPvp(p);
        double factor = active ? (1.0 / eff - 1.0) : 0;
        for (Attribute a : Registry.ATTRIBUTE) {
            AttributeInstance ai = p.getAttribute(a);
            if (ai == null) continue;
            Map<String, AttributeModifier> boss = new HashMap<>();
            Map<String, AttributeModifier> mine = new HashMap<>();
            for (AttributeModifier m : ai.getModifiers()) {
                NamespacedKey k = m.getKey();
                if (NS.equals(k.getNamespace())) boss.put(k.getKey(), m);
                else if (k.getNamespace().equals(pl.getName().toLowerCase(Locale.ROOT)) && k.getKey().startsWith("setfix_")) mine.put(k.getKey().substring(7), m);
            }
            // zrušit dorovnání, které už nemá zdroj
            for (Map.Entry<String, AttributeModifier> e : mine.entrySet()) {
                AttributeModifier src = boss.get(e.getKey());
                double want = src == null ? 0 : src.getAmount() * factor;
                if (src == null || factor == 0 || Math.abs(e.getValue().getAmount() - want) > 1e-6 || e.getValue().getOperation() != src.getOperation())
                    ai.removeModifier(e.getValue());
            }
            if (factor == 0) continue;
            for (Map.Entry<String, AttributeModifier> e : boss.entrySet()) {
                AttributeModifier src = e.getValue();
                double want = src.getAmount() * factor;
                AttributeModifier cur = mine.get(e.getKey());
                if (cur != null && Math.abs(cur.getAmount() - want) <= 1e-6 && cur.getOperation() == src.getOperation()) continue;
                NamespacedKey key = new NamespacedKey(pl, "setfix_" + e.getKey());
                if (ai.getModifier(key) != null) ai.removeModifier(key);
                ai.addTransientModifier(new AttributeModifier(key, want, src.getOperation(), EquipmentSlotGroup.ANY));
            }
        }
    }
}
