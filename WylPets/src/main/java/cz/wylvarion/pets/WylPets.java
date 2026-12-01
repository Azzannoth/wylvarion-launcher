package cz.wylvarion.pets;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.*;

/** Líheň vajec (Drakonin) a expedice petů – časovače běží i offline. */
public final class WylPets extends JavaPlugin implements Listener {
    static final MiniMessage MM = MiniMessage.miniMessage();
    static final List<String> VARIANTS = List.of("fire", "forest", "water", "cloud", "poison", "volcanic", "night", "dark");
    private YamlConfiguration data;
    private File dataFile;
    private final Random rnd = new Random();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        Bukkit.getPluginManager().registerEvents(this, this);
        // připomínka hotových vajec/výprav
        Bukkit.getScheduler().runTaskTimer(this, this::remind, 20L * 60, 20L * 300);
        getLogger().info("WylPets zapnut – líheň a expedice.");
    }

    private void save() { try { data.save(dataFile); } catch (Exception e) { getLogger().warning("data.yml: " + e.getMessage()); } }
    private static long now() { return System.currentTimeMillis() / 1000; }
    private Component c(String s) { return MM.deserialize(s).decoration(TextDecoration.ITALIC, false); }
    private void msg(CommandSender s, String m) { s.sendMessage(MM.deserialize(getConfig().getString("prefix", "") + m)); }

    private ItemStack item(Material m, String name, List<String> lore, boolean glow) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(c(name));
        List<Component> l = new ArrayList<>();
        for (String s : lore) l.add(c(s));
        meta.lore(l);
        meta.addItemFlags(ItemFlag.values());
        if (glow) meta.setEnchantmentGlintOverride(true);
        it.setItemMeta(meta);
        return it;
    }

    // ---------- ItemsAdder (reflexe, plugin je volitelný) ----------
    static String iaId(ItemStack it) {
        if (it == null || it.getType().isAir()) return null;
        try {
            Class<?> cs = Class.forName("dev.lone.itemsadder.api.CustomStack");
            Object o = cs.getMethod("byItemStack", ItemStack.class).invoke(null, it);
            return o == null ? null : (String) cs.getMethod("getNamespacedID").invoke(o);
        } catch (Throwable t) { return null; }
    }

    static ItemStack iaItem(String id, Material fallback) {
        try {
            Class<?> cs = Class.forName("dev.lone.itemsadder.api.CustomStack");
            Object o = cs.getMethod("getInstance", String.class).invoke(null, id);
            if (o != null) return ((ItemStack) cs.getMethod("getItemStack").invoke(o)).clone();
        } catch (Throwable ignored) { }
        return new ItemStack(fallback);
    }

    private ItemStack withText(ItemStack base, String name, List<String> lore, boolean glow) {
        ItemStack it = base.clone();
        it.setAmount(1);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(c(name));
        List<Component> l = new ArrayList<>();
        for (String s : lore) l.add(c(s));
        meta.lore(l);
        meta.addItemFlags(ItemFlag.values());
        if (glow) meta.setEnchantmentGlintOverride(true);
        it.setItemMeta(meta);
        return it;
    }

    private static String left(long sec) {
        sec = Math.max(0, sec);
        long h = sec / 3600, m = (sec % 3600) / 60;
        return h > 0 ? h + " h " + m + " min" : m + " min";
    }

    private void run(List<String> cmds, String player) {
        for (String c : cmds) {
            try { Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c.replace("%player%", player)); }
            catch (Exception e) { getLogger().warning("Příkaz selhal: " + c); }
        }
    }

    // =================== LÍHEŇ ===================
    static final class HatchGui implements InventoryHolder { Inventory inv; public Inventory getInventory() { return inv; } }

    int hatchSlots(Player p) { return getConfig().getInt("hatchery.slots", 2) + (p.hasPermission("wylpets.slots.3") ? 1 : 0); }

    void openHatch(Player p) {
        HatchGui g = new HatchGui();
        Inventory inv = Bukkit.createInventory(g, 27, MM.deserialize("<#3a2410><b>🥚 Líheň vajec</b>"));
        g.inv = inv;
        ItemStack glass = item(Material.ORANGE_STAINED_GLASS_PANE, " ", List.of(), false);
        ItemStack dark = item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of(), false);
        for (int i = 0; i < 27; i++) inv.setItem(i, i < 9 || i >= 18 ? glass : dark);
        String egg = getConfig().getString("hatchery.egg-item", "drakonin:drakonin_egg");
        int hours = getConfig().getInt("hatchery.hatch-hours", 6);
        inv.setItem(4, withText(iaItem(egg, Material.DRAGON_EGG), "<#ff8a3d><b>Líheň vajec</b>", List.of(
                "<gray>Vlož <white>Drakonin vejce</white> z inventáře –",
                "<gray>klikni na něj a dej ho do volného hnízda.",
                "<gray>Za <white>" + hours + " h</white> se vylíhne mládě drakonina,",
                "<gray>klidně i když nejsi online.",
                "",
                "<#c084fc>Vzácné barvy: <#ff3d1f>Volcanic</#ff3d1f>, <#6b6bff>Night</#6b6bff>, <#b05cff>Dark",
                "<dark_gray>Vejce padají z výprav, beden a eventů."), true));
        int slots = hatchSlots(p);
        int[] pos = {11, 13, 15};
        String base = "hatch." + p.getUniqueId() + ".";
        for (int i = 0; i < 3; i++) {
            if (i >= slots) { inv.setItem(pos[i], item(Material.IRON_BARS, "<gray>🔒 Zamčené hnízdo", List.of("<gray>Třetí hnízdo mají hráči s VIP."), false)); continue; }
            long until = data.getLong(base + i, 0);
            if (until == 0) inv.setItem(pos[i], item(Material.HAY_BLOCK, "<#ffd54a>Volné hnízdo", List.of("<gray>Klikni na vejce ve svém inventáři", "<gray>a vlož ho sem."), false));
            else if (until > now()) inv.setItem(pos[i], withText(iaItem(egg, Material.DRAGON_EGG), "<#ff8a3d>Vejce se zahřívá…", List.of("<gray>Vylíhne se za <white>" + left(until - now())), false));
            else inv.setItem(pos[i], withText(iaItem(egg, Material.DRAGON_EGG), "<#36f397><b>Vejce praská! ▶ Klikni</b>", List.of("<gray>Mládě je připravené k vylíhnutí."), true));
        }
        inv.setItem(22, item(Material.BARRIER, "<red>Zavřít", List.of(), false));
        p.openInventory(inv);
    }

    private boolean hatchClick(Player p, int raw, ItemStack clicked, boolean bottom) {
        String egg = getConfig().getString("hatchery.egg-item", "drakonin:drakonin_egg");
        String base = "hatch." + p.getUniqueId() + ".";
        int slots = hatchSlots(p);
        if (bottom) {
            if (!egg.equalsIgnoreCase(iaId(clicked))) { p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.8f); return false; }
            for (int i = 0; i < slots; i++) {
                if (data.getLong(base + i, 0) != 0) continue;
                data.set(base + i, now() + 3600L * getConfig().getInt("hatchery.hatch-hours", 6));
                save();
                p.playSound(p.getLocation(), Sound.BLOCK_SNIFFER_EGG_PLOP, 1f, 1f);
                msg(p, "<white>Vejce je v hnízdě. Vylíhne se za <#ffd54a>" + getConfig().getInt("hatchery.hatch-hours", 6) + " h</#ffd54a>.");
                return true;
            }
            msg(p, "<red>Všechna hnízda jsou obsazená.");
            return false;
        }
        int[] pos = {11, 13, 15};
        for (int i = 0; i < Math.min(3, slots); i++) {
            if (raw != pos[i]) continue;
            long until = data.getLong(base + i, 0);
            if (until == 0 || until > now()) return false;
            data.set(base + i, null);
            save();
            hatch(p);
            openHatch(p);
        }
        return false;
    }

    private void hatch(Player p) {
        ConfigurationSection rs = getConfig().getConfigurationSection("hatchery.results");
        if (rs == null) return;
        double tot = 0;
        for (String k : rs.getKeys(false)) tot += rs.getDouble(k + ".weight", 1);
        double r = rnd.nextDouble() * tot;
        String pick = null;
        for (String k : rs.getKeys(false)) { r -= rs.getDouble(k + ".weight", 1); if (r <= 0) { pick = k; break; } }
        if (pick == null) pick = rs.getKeys(false).iterator().next();
        String name = rs.getString(pick + ".name", pick), perm = rs.getString(pick + ".perm", "");
        p.playSound(p.getLocation(), Sound.BLOCK_SNIFFER_EGG_CRACK, 1f, 1f);
        p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 0.6f, 1.6f);
        if (!perm.isEmpty() && p.hasPermission(perm)) {
            run(getConfig().getStringList("hatchery.duplicate-rewards"), p.getName());
            msg(p, "<white>Vylíhl se " + name + "<white>, ale toho už máš. Dostáváš <#ffd54a>" + getConfig().getString("hatchery.duplicate-text", "odměnu") + "</#ffd54a>.");
            return;
        }
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "lp user " + p.getName() + " permission set " + perm + " true");
        p.showTitle(net.kyori.adventure.title.Title.title(MM.deserialize("<#ff8a3d><b>Vylíhl se!</b>"), MM.deserialize(name)));
        msg(p, "<white>Z vejce se vylíhl " + name + "<white>! Najdeš ho v menu mazlíčků <#5bc8ff>/pets</#5bc8ff>.");
        if (rs.getBoolean(pick + ".rare")) {
            Component b = MM.deserialize(getConfig().getString("prefix", "") + "<#5bc8ff>" + p.getName() + "</#5bc8ff> <white>vylíhl vzácného " + name + "<white>! ✨");
            for (Player o : Bukkit.getOnlinePlayers()) o.sendMessage(b);
        }
    }

    // =================== EXPEDICE ===================
    static final class ExpGui implements InventoryHolder { Inventory inv; String pet; public Inventory getInventory() { return inv; } }

    boolean ownsPet(Player p, ConfigurationSection s) {
        if (s.isString("perm")) return p.hasPermission(s.getString("perm"));
        String pre = s.getString("perm-prefix");
        if (pre != null) for (String v : VARIANTS) if (p.hasPermission(pre + v)) return true;
        return false;
    }

    int maxExp(Player p) { return getConfig().getInt("expedition.max-active", 1) + (p.hasPermission("wylpets.slots.3") ? 1 : 0); }

    void openExp(Player p, String pet) {
        ExpGui g = new ExpGui();
        g.pet = pet;
        Inventory inv = Bukkit.createInventory(g, 45, MM.deserialize("<#123a2a><b>🧭 Expedice mazlíčků</b>"));
        g.inv = inv;
        ItemStack glass = item(Material.GREEN_STAINED_GLASS_PANE, " ", List.of(), false), dark = item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of(), false);
        for (int i = 0; i < 45; i++) inv.setItem(i, i < 9 || i >= 36 ? glass : dark);
        inv.setItem(4, item(Material.COMPASS, "<#36f397><b>Expedice mazlíčků</b>", List.of(
                "<gray>Pošli mazlíčka na výpravu – vrátí se",
                "<gray>s kořistí, i když mezitím nejsi online.",
                "<gray>Silnější mazlíček = víc kořisti.",
                "",
                "<gray>Najednou: <white>" + maxExp(p) + "</white> výprava (VIP 2)",
                "<#c084fc>Z dlouhých výprav může přinést i Drakonin vejce!"), true));
        // běžící výpravy
        String base = "exp." + p.getUniqueId();
        ConfigurationSection run = data.getConfigurationSection(base);
        int slot = 10;
        if (run != null) for (String k : run.getKeys(false)) {
            long until = run.getLong(k + ".until");
            String pn = run.getString(k + ".name", k);
            boolean done = until <= now();
            inv.setItem(slot++, item(done ? Material.CHEST : Material.CLOCK, done ? "<#36f397><b>" + pn + " je zpět! ▶ Klikni</b>" : "<#ffd54a>" + pn + " je na výpravě",
                    done ? List.of("<gray>Klikni a vyzvedni kořist.") : List.of("<gray>Vrátí se za <white>" + left(until - now())), done));
            if (slot > 12) break;
        }
        // výběr mazlíčka / délky
        ConfigurationSection pets = getConfig().getConfigurationSection("expedition.pets");
        if (pet == null) {
            inv.setItem(18, item(Material.LEAD, "<white><b>1. Vyber mazlíčka</b>", List.of("<gray>Ukazují se jen ti, které máš."), false));
            int s = 19;
            if (pets != null) for (String id : pets.getKeys(false)) {
                ConfigurationSection ps = pets.getConfigurationSection(id);
                if (ps == null || !ownsPet(p, ps)) continue;
                boolean busy = run != null && run.contains(id);
                Material icon = Material.matchMaterial(ps.getString("icon", "BONE"));
                inv.setItem(s++, item(icon != null ? icon : Material.BONE, (busy ? "<gray>" : "<white><b>") + ps.getString("name", id), busy ? List.of("<gray>Je právě na výpravě.") :
                        List.of("<gray>Síla: <#ffd54a>" + "★".repeat(ps.getInt("tier", 1)), "", "<#36f397>▶ Klikni a vyber délku"), false));
                if (s > 25) break;
            }
            if (s == 19) inv.setItem(22, item(Material.BARRIER, "<gray>Nemáš žádného mazlíčka pro výpravy", List.of("<gray>Získej mazlíčka v /pets nebo vylíhni", "<gray>drakonina v líhni (/lihen)."), false));
        } else {
            ConfigurationSection ps = pets == null ? null : pets.getConfigurationSection(pet);
            inv.setItem(18, item(Material.CLOCK, "<white><b>2. Jak dlouho?</b>", List.of("<gray>Mazlíček: <white>" + (ps == null ? pet : ps.getString("name", pet))), false));
            ConfigurationSection du = getConfig().getConfigurationSection("expedition.durations");
            int s = 20;
            if (du != null) for (String d : du.getKeys(false)) {
                Material icon = Material.matchMaterial(du.getString(d + ".icon", "LEATHER_BOOTS"));
                int rolls = du.getInt(d + ".rolls", 1) + (ps == null ? 0 : ps.getInt("tier", 1) - 1);
                inv.setItem(s, item(icon != null ? icon : Material.LEATHER_BOOTS, "<#ffd54a><b>" + du.getString(d + ".name", d) + "</b>",
                        List.of("<gray>Délka: <white>" + du.getInt(d + ".hours", 1) + " h", "<gray>Kořist: <white>" + rolls + "×", "", "<#36f397>▶ Klikni a pošli"), false));
                s += 2;
            }
            inv.setItem(36, item(Material.ARROW, "<white>← Zpět", List.of(), false));
        }
        inv.setItem(40, item(Material.BARRIER, "<red>Zavřít", List.of(), false));
        p.openInventory(inv);
    }

    private void expClick(Player p, ExpGui g, int raw, ItemStack clicked) {
        if (raw == 40) { p.closeInventory(); return; }
        if (raw == 36 && g.pet != null) { openExp(p, null); return; }
        String base = "exp." + p.getUniqueId();
        // vyzvednutí
        if (raw >= 10 && raw <= 12) {
            ConfigurationSection run = data.getConfigurationSection(base);
            if (run == null) return;
            List<String> keys = new ArrayList<>(run.getKeys(false));
            int i = raw - 10;
            if (i >= keys.size()) return;
            String k = keys.get(i);
            if (run.getLong(k + ".until") > now()) return;
            int rolls = run.getInt(k + ".rolls", 1), hours = run.getInt(k + ".hours", 1);
            String pn = run.getString(k + ".name", k);
            data.set(base + "." + k, null);
            save();
            loot(p, pn, rolls, hours);
            openExp(p, null);
            return;
        }
        ConfigurationSection pets = getConfig().getConfigurationSection("expedition.pets");
        if (pets == null) return;
        if (g.pet == null && raw >= 19 && raw <= 25) {
            int idx = raw - 19, n = 0;
            ConfigurationSection run = data.getConfigurationSection(base);
            for (String id : pets.getKeys(false)) {
                ConfigurationSection ps = pets.getConfigurationSection(id);
                if (ps == null || !ownsPet(p, ps)) continue;
                if (n++ == idx) {
                    if (run != null && run.contains(id)) { msg(p, "<gray>Tenhle mazlíček je už na výpravě."); return; }
                    openExp(p, id);
                    return;
                }
            }
            return;
        }
        if (g.pet != null && raw >= 20 && raw <= 26) {
            ConfigurationSection du = getConfig().getConfigurationSection("expedition.durations");
            if (du == null) return;
            List<String> ds = new ArrayList<>(du.getKeys(false));
            int idx = (raw - 20) / 2;
            if ((raw - 20) % 2 != 0 || idx >= ds.size()) return;
            ConfigurationSection run = data.getConfigurationSection(base);
            if (run != null && run.getKeys(false).size() >= maxExp(p)) { msg(p, "<red>Máš už maximum výprav najednou (" + maxExp(p) + ")."); return; }
            ConfigurationSection ps = pets.getConfigurationSection(g.pet);
            if (ps == null || !ownsPet(p, ps)) return;
            String d = ds.get(idx);
            int hours = du.getInt(d + ".hours", 1);
            data.set(base + "." + g.pet + ".until", now() + hours * 3600L);
            data.set(base + "." + g.pet + ".hours", hours);
            data.set(base + "." + g.pet + ".rolls", du.getInt(d + ".rolls", 1) + ps.getInt("tier", 1) - 1);
            data.set(base + "." + g.pet + ".name", ps.getString("name", g.pet));
            save();
            p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 0.8f);
            msg(p, "<white>" + ps.getString("name", g.pet) + " vyrazil na výpravu. Vrátí se za <#ffd54a>" + hours + " h</#ffd54a>.");
            openExp(p, null);
        }
    }

    private void loot(Player p, String pet, int rolls, int hours) {
        ConfigurationSection ls = getConfig().getConfigurationSection("expedition.loot");
        if (ls == null) return;
        List<String> got = new ArrayList<>();
        boolean rare = false;
        for (int r = 0; r < rolls; r++) {
            double tot = 0;
            for (String k : ls.getKeys(false)) if (hours >= ls.getInt(k + ".min-hours", 0)) tot += ls.getDouble(k + ".weight", 1);
            double x = rnd.nextDouble() * tot;
            for (String k : ls.getKeys(false)) {
                if (hours < ls.getInt(k + ".min-hours", 0)) continue;
                x -= ls.getDouble(k + ".weight", 1);
                if (x <= 0) {
                    run(ls.getStringList(k + ".commands"), p.getName());
                    got.add(ls.getString(k + ".text", k));
                    if (ls.getBoolean(k + ".rare")) rare = true;
                    break;
                }
            }
        }
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.2f);
        msg(p, "<white>" + pet + " se vrátil a přinesl: <#ffd54a>" + String.join("<gray>, </gray>", got));
        if (rare) {
            Component b = MM.deserialize(getConfig().getString("prefix", "") + "<#5bc8ff>" + p.getName() + "</#5bc8ff> <white>– mazlíček " + pet + " přinesl z výpravy vzácný nález! ✨");
            for (Player o : Bukkit.getOnlinePlayers()) o.sendMessage(b);
        }
    }

    // ---------- připomínky ----------
    private void remind() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean egg = false, exp = false;
            for (int i = 0; i < 3; i++) { long u = data.getLong("hatch." + p.getUniqueId() + "." + i, 0); if (u != 0 && u <= now()) egg = true; }
            ConfigurationSection run = data.getConfigurationSection("exp." + p.getUniqueId());
            if (run != null) for (String k : run.getKeys(false)) if (run.getLong(k + ".until") <= now()) exp = true;
            if (egg) p.sendActionBar(MM.deserialize("<#ff8a3d>🥚 Vejce v líhni praská! <white>/lihen"));
            else if (exp) p.sendActionBar(MM.deserialize("<#36f397>🧭 Mazlíček se vrátil z výpravy! <white>/expedice"));
        }
    }

    // ---------- události ----------
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent e) {
        InventoryHolder h = e.getInventory().getHolder();
        if (!(h instanceof HatchGui) && !(h instanceof ExpGui)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        boolean bottom = e.getClickedInventory() != null && e.getClickedInventory() != e.getInventory();
        if (h instanceof HatchGui) {
            if (!bottom && e.getRawSlot() == 22) { p.closeInventory(); return; }
            ItemStack cur = e.getCurrentItem();
            if (hatchClick(p, e.getRawSlot(), cur, bottom) && cur != null) {
                ItemStack rest = cur.clone();
                rest.setAmount(cur.getAmount() - 1);
                e.setCurrentItem(rest.getAmount() > 0 ? rest : null);
                Bukkit.getScheduler().runTask(this, () -> openHatch(p));
            }
        } else if (!bottom) expClick(p, (ExpGui) h, e.getRawSlot(), e.getCurrentItem());
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        InventoryHolder h = e.getInventory().getHolder();
        if (h instanceof HatchGui || h instanceof ExpGui) e.setCancelled(true);
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String n = cmd.getName().toLowerCase(Locale.ROOT);
        if (n.equals("lihen")) { if (s instanceof Player p) openHatch(p); return true; }
        if (n.equals("expedice")) { if (s instanceof Player p) openExp(p, null); return true; }
        if (!s.hasPermission("wylpets.admin")) return true;
        if (a.length >= 1 && a[0].equalsIgnoreCase("reload")) { reloadConfig(); s.sendMessage("WylPets config načten."); return true; }
        if (a.length >= 3 && a[0].equalsIgnoreCase("give")) {
            String id = a[1].equalsIgnoreCase("scepter") ? "drakonin:drakonin_scepter" : getConfig().getString("hatchery.egg-item", "drakonin:drakonin_egg");
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "iagive " + a[2] + " " + id + " " + (a.length > 3 ? a[3] : "1"));
            return true;
        }
        if (a.length >= 2 && a[0].equalsIgnoreCase("finish")) {
            Player t = Bukkit.getPlayerExact(a[1]);
            if (t == null) return true;
            for (int i = 0; i < 3; i++) if (data.getLong("hatch." + t.getUniqueId() + "." + i, 0) > 0) data.set("hatch." + t.getUniqueId() + "." + i, now() - 1);
            ConfigurationSection run = data.getConfigurationSection("exp." + t.getUniqueId());
            if (run != null) for (String k : run.getKeys(false)) run.set(k + ".until", now() - 1);
            save();
            s.sendMessage("Hotovo – vejce i výpravy hráče " + t.getName() + " jsou dokončené.");
            return true;
        }
        s.sendMessage("/wylpets reload | give egg <hráč> [počet] | give scepter <hráč> | finish <hráč>");
        return true;
    }
}
