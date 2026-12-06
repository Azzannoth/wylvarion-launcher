package cz.wylvarion.extras;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

/**
 * Výměna klíčů v craftovacím stole: 9 stejných klíčů z PhoenixCrates → 1 lepší klíč
 * (např. 9× Vote klíč = 1 Master klíč). Recept je vidět v knize receptů.
 *
 * Klíče z PhoenixCrates mají metadata, která by vanilla recept nepoznal, proto:
 *  - recept v knize je jen „ukázka“ (ingredience i výsledek mají značku a skutečně se nevyrobí),
 *  - skutečné klíče hlídá PrepareItemCraftEvent a výsledek se vydá při kliknutí:
 *    odebere se 9 klíčů a klíč se dá příkazem phoenixc giveKey (žádné duplikace).
 */
public class KeyCraft implements Listener {
    private final WylExtras pl;
    private final NamespacedKey markKey;
    private final List<Craft> crafts = new ArrayList<>();

    private record Craft(String id, NamespacedKey recipe, String inIa, String inName, int amount,
                         String outKey, ItemStack preview) {}

    public KeyCraft(WylExtras pl) {
        this.pl = pl;
        this.markKey = new NamespacedKey(pl, "keycraft");
    }

    private static ItemStack keyItem(int cmd, Component name, List<Component> lore, boolean mark, NamespacedKey markKey) {
        ItemStack it = new ItemStack(Material.STICK);
        ItemMeta m = it.getItemMeta();
        CustomModelDataComponent c = m.getCustomModelDataComponent();
        c.setFloats(List.of((float) cmd));
        m.setCustomModelDataComponent(c);
        m.displayName(name.decoration(TextDecoration.ITALIC, false));
        if (lore != null) m.lore(lore.stream().map(l -> l.decoration(TextDecoration.ITALIC, false)).toList());
        m.setEnchantmentGlintOverride(true);
        if (mark) m.getPersistentDataContainer().set(markKey, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(m);
        return it;
    }

    public void load() {
        for (Craft c : crafts) Bukkit.removeRecipe(c.recipe());
        crafts.clear();
        ConfigurationSection sec = pl.getConfig().getConfigurationSection("key-crafts");
        if (sec == null) return;
        MiniMessage mm = MiniMessage.miniMessage();
        for (String id : sec.getKeys(false)) {
            ConfigurationSection s = sec.getConfigurationSection(id);
            if (s == null || !s.getBoolean("enabled", true)) continue;
            int amount = Math.max(1, Math.min(9, s.getInt("amount", 9)));
            Component inName = mm.deserialize(s.getString("input-display", "<white>Klíč"));
            Component outName = mm.deserialize(s.getString("output-display", "<gold>Klíč"));
            ItemStack in = keyItem(s.getInt("input-cmd"), inName, List.of(Component.text("Pravý klíč z bedny", NamedTextColor.GRAY)), true, markKey);
            ItemStack out = keyItem(s.getInt("output-cmd"), outName,
                    List.of(Component.text("Vyměň " + amount + "× ", NamedTextColor.GRAY).append(inName),
                            Component.text("v craftovacím stole.", NamedTextColor.GRAY)), true, markKey);
            NamespacedKey rk = new NamespacedKey(pl, "keycraft_" + id);
            ShapedRecipe r = new ShapedRecipe(rk, out);
            // tvar pro knihu receptů (při výměně záleží jen na počtu klíčů, ne na pozici)
            String[] shape;
            if (amount == 4) shape = new String[]{"KK", "KK"};
            else if (amount <= 3) shape = new String[]{"K".repeat(amount)};
            else {
                List<String> rows = new ArrayList<>();
                for (int left = amount; left > 0; left -= 3) rows.add(("K".repeat(Math.min(3, left)) + "  ").substring(0, 3));
                shape = rows.toArray(new String[0]);
            }
            r.shape(shape);
            r.setIngredient('K', new RecipeChoice.ExactChoice(in));
            r.setGroup("wylvarion_klice");
            try { Bukkit.addRecipe(r); } catch (IllegalStateException e) { /* už existuje */ }
            crafts.add(new Craft(id, rk, s.getString("input-ia", ""), s.getString("input-name", ""), amount,
                    s.getString("output-key", ""), out));
        }
        for (Player p : Bukkit.getOnlinePlayers()) discover(p);
        pl.getLogger().info("Výměna klíčů: " + crafts.size() + " receptů.");
    }

    public void unload() {
        for (Craft c : crafts) Bukkit.removeRecipe(c.recipe());
        crafts.clear();
    }

    private void discover(Player p) {
        for (Craft c : crafts) p.discoverRecipe(c.recipe());
    }

    /** Je to skutečný klíč z PhoenixCrates daného typu? */
    private boolean isKey(ItemStack it, Craft c) {
        if (it == null || it.getType() != Material.STICK || !it.hasItemMeta()) return false;
        ItemMeta m = it.getItemMeta();
        if (m.getPersistentDataContainer().has(markKey)) return false; // ukázka z knihy receptů
        String s;
        try { s = m.getAsComponentString(); } catch (Throwable t) { s = m.getAsString(); }
        String[] ia = c.inIa().split(":");
        if (ia.length != 2 || !s.contains("\"" + ia[1] + "\"") || !s.contains(ia[0])) return false;
        if (!c.inName().isEmpty()) {
            Component dn = m.displayName();
            String plain = dn == null ? "" : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(dn);
            if (!plain.toUpperCase(Locale.ROOT).contains(c.inName().toUpperCase(Locale.ROOT))) return false;
        }
        return true;
    }

    /** Které výměně matice odpovídá (všech N políček s klíčem, ostatní prázdná)? */
    private Craft match(ItemStack[] matrix) {
        for (Craft c : crafts) {
            int keys = 0, other = 0;
            for (ItemStack it : matrix) {
                if (it == null || it.getType().isAir()) continue;
                if (isKey(it, c)) keys++; else other++;
            }
            if (other == 0 && keys == c.amount()) return c;
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepare(PrepareItemCraftEvent e) {
        CraftingInventory inv = e.getInventory();
        Craft c = match(inv.getMatrix());
        if (c != null) { inv.setResult(c.preview().clone()); return; }
        // ukázkový recept z knihy se sám nikdy vyrobit nesmí
        ItemStack r = inv.getResult();
        if (r != null && r.hasItemMeta() && r.getItemMeta().getPersistentDataContainer().has(markKey)) inv.setResult(null);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCraft(CraftItemEvent e) {
        ItemStack r = e.getRecipe().getResult();
        if (r.hasItemMeta() && r.getItemMeta().getPersistentDataContainer().has(markKey)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory() instanceof CraftingInventory inv)) return;
        if (e.getSlotType() != InventoryType.SlotType.RESULT) return;
        Craft c = match(inv.getMatrix());
        ItemStack res = inv.getResult();
        boolean ours = res != null && res.hasItemMeta() && res.getItemMeta().getPersistentDataContainer().has(markKey);
        if (c == null && !ours) return;
        e.setCancelled(true);
        if (c == null || !(e.getWhoClicked() instanceof Player p)) return;
        int times = e.isShiftClick() ? 64 : 1;
        int made = 0;
        while (made < times) {
            ItemStack[] mx = inv.getMatrix();
            if (match(mx) != c) break;
            for (int i = 0; i < mx.length; i++) {
                ItemStack it = mx[i];
                if (it == null || it.getType().isAir()) continue;
                if (it.getAmount() <= 1) mx[i] = null; else it.setAmount(it.getAmount() - 1);
            }
            inv.setMatrix(mx);
            made++;
        }
        if (made == 0) return;
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "phoenixc giveKey " + c.outKey() + " " + p.getName() + " " + made);
        p.sendMessage(pl.msg("<#FFD54A>🔑 Vyměnil jsi klíče: <white>" + made + "× </white>" + c.outKey().toUpperCase(Locale.ROOT) + " klíč."));
        p.playSound(p.getLocation(), org.bukkit.Sound.BLOCK_ANVIL_USE, 0.6f, 1.4f);
        Bukkit.getScheduler().runTask(pl, () -> {
            Craft again = match(inv.getMatrix());
            inv.setResult(again != null ? again.preview().clone() : null);
            p.updateInventory();
        });
        pl.getLogger().info("Výměna klíčů: " + p.getName() + " " + made + "× " + c.id());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { discover(e.getPlayer()); }
}
