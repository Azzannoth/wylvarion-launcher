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
    private Web web;

    YamlConfiguration data() { return data; }
    List<PetDef> defs() { return petDefs; }
    void msgPublic(CommandSender s, String m) { msgE(s, m); }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskLater(this, this::loadPets, 40L);
        // připomínka hotových vajec/výprav
        Bukkit.getScheduler().runTaskTimer(this, this::remind, 20L * 60, 20L * 300);
        Bukkit.getScheduler().runTaskTimer(this, this::flushPetXp, 20L * 30, 20L * 20);
        Bukkit.getScheduler().runTaskTimer(this, this::syncPetNicks, 20L * 5, 20L * 2);
        web = new Web(this);
        Bukkit.getPluginManager().registerEvents(web, this);
        Bukkit.getScheduler().runTaskLater(this, web::start, 60L);
        getLogger().info("WylPets zapnut – líheň a expedice.");
    }

    void save() { try { data.save(dataFile); } catch (Exception e) { getLogger().warning("data.yml: " + e.getMessage()); } }
    private static long now() { return System.currentTimeMillis() / 1000; }
    private Component c(String s) { return MM.deserialize(s).decoration(TextDecoration.ITALIC, false); }
    private void msg(CommandSender s, String m) { s.sendMessage(MM.deserialize(getConfig().getString("prefix", "") + m)); }
    private static final String EXP_PREFIX = "<gradient:#5bc8ff:#36f397><b>Expedice</b></gradient> <dark_gray>»</dark_gray> ";
    private void msgE(CommandSender s, String m) { s.sendMessage(MM.deserialize(getConfig().getString("exp-prefix", EXP_PREFIX) + m)); }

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
        if (h >= 48) return (h / 24) + " d " + (h % 24) + " h";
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
                "<gray>Za <white>" + (hours >= 48 ? hours / 24 + " dní" : hours + " h") + "</white> se vylíhne mládě drakonina,",
                "<gray>klidně i když nejsi online.",
                "<#ff5a7a>Pozor: vylíhne se jen <white>" + fmtPct(getConfig().getDouble("hatchery.hatch-chance", 100)) + "</white> vajec,",
                "<#ff5a7a>ostatní prasknou a nic z nich nebude.",
                "<#ffd54a>Jen " + fmtPct(getConfig().getDouble("hatchery.mount-chance", 0)) + " šance: rovnou dospělý létající drak!",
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
            else inv.setItem(pos[i], withText(iaItem(egg, Material.DRAGON_EGG), "<#36f397><b>Vejce praská! ▶ Klikni</b>", List.of("<gray>Uvidíme, jestli se něco vylíhne…"), true));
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
                int hh = getConfig().getInt("hatchery.hatch-hours", 6);
                msg(p, "<white>Vejce je v hnízdě. Vylíhne se za <#ffd54a>" + (hh >= 48 ? hh / 24 + " dní" : hh + " h") + "</#ffd54a>.");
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

    private static String fmtPct(double d) { return (d == Math.floor(d) ? String.valueOf((long) d) : String.valueOf(d)) + " %"; }

    private void hatch(Player p) {
        double mChance = getConfig().getDouble("hatchery.mount-chance", 0);
        ConfigurationSection ms = getConfig().getConfigurationSection("hatchery.mounts");
        if (ms != null && !ms.getKeys(false).isEmpty() && rnd.nextDouble() * 100 < mChance) {
            double mt = 0;
            for (String k : ms.getKeys(false)) mt += ms.getDouble(k + ".weight", 1);
            double mr = rnd.nextDouble() * mt;
            String mk = null;
            for (String k : ms.getKeys(false)) { mr -= ms.getDouble(k + ".weight", 1); if (mr <= 0) { mk = k; break; } }
            if (mk == null) mk = ms.getKeys(false).iterator().next();
            String mn = ms.getString(mk + ".name", mk), mp = ms.getString(mk + ".perm", "");
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.8f, 1.2f);
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
            if (!mp.isEmpty() && p.hasPermission(mp)) {
                run(getConfig().getStringList("hatchery.duplicate-rewards"), p.getName());
                msg(p, "<white>Z vejce vylezl " + mn + "<white>, ale toho už máš. Dostáváš <#ffd54a>" + getConfig().getString("hatchery.duplicate-text", "odměnu") + "</#ffd54a>.");
                return;
            }
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "lp user " + p.getName() + " permission set " + mp + " true");
            p.showTitle(net.kyori.adventure.title.Title.title(MM.deserialize("<#ffd54a><b>LEGENDÁRNÍ!</b>"), MM.deserialize(mn)));
            msg(p, "<white>Z vejce vylezl rovnou dospělý " + mn + "<white>! Můžeš na něm létat – najdeš ho v <#5bc8ff>/pets</#5bc8ff>.");
            Component b = MM.deserialize(getConfig().getString("prefix", "") + "<#5bc8ff>" + p.getName() + "</#5bc8ff> <white>vylíhl z vejce <#ffd54a><b>dospělého</b></#ffd54a> " + mn + "<white>! Šance byla " + fmtPct(mChance) + " 🐉");
            for (Player o : Bukkit.getOnlinePlayers()) o.sendMessage(b);
            return;
        }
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
        double chance = getConfig().getDouble("hatchery.hatch-chance", 100);
        if (rnd.nextDouble() * 100 >= chance) {
            p.playSound(p.getLocation(), Sound.BLOCK_GLASS_BREAK, 1f, 0.7f);
            p.showTitle(net.kyori.adventure.title.Title.title(MM.deserialize("<#8a8a8a><b>Křup…</b>"), MM.deserialize("<gray>Vejce prasklo a nic se nevylíhlo.")));
            msg(p, "<gray>Vejce prasklo… a nic se z něj nevylíhlo. Drakoninové se líhnou jen vzácně (<white>" + fmtPct(chance) + "</white>).");
            return;
        }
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
    static final class ExpGui implements InventoryHolder { Inventory inv; String pet; int page; public Inventory getInventory() { return inv; } }

    /** Mazlíček z MCPets: id, oprávnění, ikona (materiál + CustomModelData) a název. */
    record PetDef(String id, String perm, Material mat, int cmd, String name, boolean mount, int tier) {}
    private final List<PetDef> petDefs = new ArrayList<>();

    void loadPets() {
        petDefs.clear();
        File dir = new File(getDataFolder().getParentFile(), "MCPets/Pets");
        Deque<File> st = new ArrayDeque<>();
        st.push(dir);
        while (!st.isEmpty()) {
            File f = st.pop();
            File[] list = f.listFiles();
            if (list == null) continue;
            for (File x : list) {
                if (x.isDirectory()) { st.push(x); continue; }
                if (!x.getName().endsWith(".yml")) continue;
                YamlConfiguration y = YamlConfiguration.loadConfiguration(x);
                String id = y.getString("Id"), perm = y.getString("Permission");
                if (id == null || perm == null) continue;
                Material m = Material.matchMaterial(y.getString("Icon.Material", "BONE"));
                String name = y.getString("Icon.Name", id).replaceAll("§.", "");
                boolean mount = y.getBoolean("Mountable");
                petDefs.add(new PetDef(id, perm, m != null ? m : Material.BONE, y.getInt("Icon.CustomModelData", 0), name, mount, tierOf(id, mount)));
            }
        }
        petDefs.sort(Comparator.comparingInt((PetDef d) -> -d.tier()).thenComparing(PetDef::name));
        getLogger().info("Expedice: načteno " + petDefs.size() + " mazlíčků z MCPets.");
    }

    int tierOf(String id, boolean mount) {
        ConfigurationSection r = getConfig().getConfigurationSection("expedition.tier-rules");
        if (r != null) for (String k : r.getKeys(false)) if (id.matches(r.getString(k + ".match", "$^"))) return r.getInt(k + ".tier", 1);
        return mount ? 3 : 1;
    }

    ItemStack petIcon(PetDef d, String name, List<String> lore, boolean glow) {
        ItemStack it = new ItemStack(d.mat());
        ItemMeta meta = it.getItemMeta();
        if (d.cmd() > 0) { try { meta.setCustomModelData(d.cmd()); } catch (Throwable ignored) { } }
        meta.displayName(c(name));
        List<Component> l = new ArrayList<>();
        for (String s : lore) l.add(c(s));
        meta.lore(l);
        meta.addItemFlags(ItemFlag.values());
        if (glow) meta.setEnchantmentGlintOverride(true);
        it.setItemMeta(meta);
        return it;
    }

    PetDef def(String id) { for (PetDef d : petDefs) if (d.id().equals(id)) return d; return null; }
    static String key(String id) { return id.replaceAll("[^A-Za-z0-9_-]", "_"); }

    List<PetDef> owned(Player p) {
        List<PetDef> l = new ArrayList<>();
        for (PetDef d : petDefs) if (!d.mount() && p.isPermissionSet(d.perm()) && p.hasPermission(d.perm())) l.add(d);
        return l;
    }

    int maxExp(Player p) { return getConfig().getInt("expedition.max-active", 2) + (p.hasPermission("wylpets.slots.3") ? 1 : 0); }
    String stars(int t) { return "<#ffd54a>" + "★".repeat(t) + "<dark_gray>" + "★".repeat(Math.max(0, 3 - t)); }

    static final int[] PET_SLOTS = {19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43};

    void openExp(Player p, String pet, int page) {
        if (petDefs.isEmpty()) loadPets();
        ExpGui g = new ExpGui();
        g.pet = pet; g.page = page;
        Inventory inv = Bukkit.createInventory(g, 54, MM.deserialize("<#123a2a><b>🧭 Expedice mazlíčků</b>"));
        g.inv = inv;
        ItemStack glass = item(Material.GREEN_STAINED_GLASS_PANE, " ", List.of(), false), dark = item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of(), false);
        for (int i = 0; i < 54; i++) inv.setItem(i, i < 9 || i >= 45 ? glass : dark);
        inv.setItem(4, item(Material.COMPASS, "<#36f397><b>Expedice mazlíčků</b>", List.of(
                "<gray>Pošli mazlíčka na výpravu (8–64 h) –",
                "<gray>vrátí se s kořistí, i když nejsi online.",
                "<gray>Silnější mazlíček (★) = víc kořisti.",
                "",
                "<gray>Najednou: <white>" + maxExp(p) + "</white> výpravy (VIP o 1 víc)",
                "<#c084fc>Z dlouhých výprav i Drakonin vejce a žezlo!"), true));
        String base = "exp." + p.getUniqueId();
        ConfigurationSection run = data.getConfigurationSection(base);
        int slot = 10;
        if (run != null) for (String k : run.getKeys(false)) {
            long until = run.getLong(k + ".until");
            String pn = run.getString(k + ".name", k);
            boolean done = until <= now();
            PetDef d = def(run.getString(k + ".id", ""));
            List<String> lore = done ? List.of("<gray>Klikni a vyzvedni kořist.") : List.of("<gray>Vrátí se za <white>" + left(until - now()), "<gray>Výprava: <white>" + run.getInt(k + ".hours") + " h");
            String nm = done ? "<#36f397><b>" + pn + " je zpět! ▶ Klikni</b>" : "<#ffd54a>" + pn + " je na výpravě";
            inv.setItem(slot++, d != null ? petIcon(d, nm, lore, done) : item(done ? Material.CHEST : Material.CLOCK, nm, lore, done));
            if (slot > 16) break;
        }
        if (pet == null) {
            List<PetDef> own = owned(p);
            int per = PET_SLOTS.length, pages = Math.max(1, (own.size() + per - 1) / per);
            page = Math.max(0, Math.min(page, pages - 1)); g.page = page;
            for (int i = 0; i < per && page * per + i < own.size(); i++) {
                PetDef d = own.get(page * per + i);
                boolean busy = run != null && run.contains(key(d.id()));
                inv.setItem(PET_SLOTS[i], petIcon(d, (busy ? "<gray>" : "<white><b>") + d.name(), busy ? List.of("<gray>Je právě na výpravě.")
                        : List.of("<gray>Síla: " + stars(d.tier()), "", "<#36f397>▶ Klikni a vyber délku"), false));
            }
            if (own.isEmpty()) inv.setItem(31, item(Material.BARRIER, "<gray>Nemáš žádného mazlíčka", List.of("<gray>Získej mazlíčka v /pets nebo vylíhni", "<gray>drakonina v líhni (/lihen)."), false));
            if (page > 0) inv.setItem(45, item(Material.ARROW, "<white>← Předchozí", List.of(), false));
            if (page < pages - 1) inv.setItem(53, item(Material.ARROW, "<white>Další →", List.of(), false));
        } else {
            PetDef d = def(pet);
            if (d != null) inv.setItem(22, petIcon(d, "<white><b>" + d.name(), List.of("<gray>Síla: " + stars(d.tier()), "", "<gray>Vyber, jak dlouho bude na výpravě:"), true));
            ConfigurationSection du = getConfig().getConfigurationSection("expedition.durations");
            int[] ds = {29, 30, 32, 33, 31, 28, 34};
            int i = 0;
            if (du != null) for (String k : du.getKeys(false)) {
                if (i >= ds.length) break;
                Material icon = Material.matchMaterial(du.getString(k + ".icon", "CLOCK"));
                int rolls = du.getInt(k + ".rolls", 1) + (d == null ? 0 : d.tier() - 1);
                inv.setItem(ds[i++], item(icon != null ? icon : Material.CLOCK, "<#ffd54a><b>" + du.getString(k + ".name", k) + "</b>",
                        List.of("<gray>Délka: <white>" + du.getInt(k + ".hours", 8) + " h", "<gray>Kořist: <white>" + rolls + "×", "", "<#36f397>▶ Klikni a pošli"), false));
            }
            inv.setItem(45, item(Material.ARROW, "<white>← Zpět", List.of(), false));
        }
        inv.setItem(49, item(Material.BARRIER, "<red>Zavřít", List.of(), false));
        p.openInventory(inv);
    }

    private void expClick(Player p, ExpGui g, int raw, ItemStack clicked) {
        if (raw == 49) { p.closeInventory(); return; }
        String base = "exp." + p.getUniqueId();
        if (g.pet == null && raw == 45) { openExp(p, null, g.page - 1); return; }
        if (g.pet == null && raw == 53) { openExp(p, null, g.page + 1); return; }
        if (g.pet != null && raw == 45) { openExp(p, null, 0); return; }
        if (raw >= 10 && raw <= 16) {
            ConfigurationSection run = data.getConfigurationSection(base);
            if (run == null) return;
            List<String> keys = new ArrayList<>(run.getKeys(false));
            int i = raw - 10;
            if (i >= keys.size()) return;
            String k = keys.get(i);
            if (run.getLong(k + ".until") > now()) return;
            claim(p, k);
            openExp(p, null, 0);
            return;
        }
        if (g.pet == null) {
            int idx = -1;
            for (int i = 0; i < PET_SLOTS.length; i++) if (PET_SLOTS[i] == raw) idx = i;
            if (idx < 0) return;
            List<PetDef> own = owned(p);
            int n = g.page * PET_SLOTS.length + idx;
            if (n >= own.size()) return;
            PetDef d = own.get(n);
            ConfigurationSection run = data.getConfigurationSection(base);
            if (run != null && run.contains(key(d.id()))) { msgE(p, "<gray>Tenhle mazlíček je už na výpravě."); return; }
            openExp(p, d.id(), 0);
            return;
        }
        int[] ds = {29, 30, 32, 33, 31, 28, 34};
        int idx = -1;
        for (int i = 0; i < ds.length; i++) if (ds[i] == raw) idx = i;
        ConfigurationSection du = getConfig().getConfigurationSection("expedition.durations");
        if (idx < 0 || du == null) return;
        List<String> keys = new ArrayList<>(du.getKeys(false));
        if (idx >= keys.size()) return;
        PetDef d = def(g.pet);
        if (d == null || !p.hasPermission(d.perm())) return;
        String k = keys.get(idx);
        String err = startRun(p.getUniqueId(), d.id(), k, maxExp(p));
        if (err != null) { msgE(p, "<red>" + err); return; }
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 0.8f);
        msgE(p, "<white>" + d.name() + " vyrazil na výpravu. Vrátí se za <#ffd54a>" + du.getInt(k + ".hours", 8) + " h</#ffd54a>.");
        openExp(p, null, 0);
    }

    /** Pošle peta na výpravu (hra i web). Vrací chybu, nebo null. */
    String startRun(UUID u, String petId, String durKey, int max) {
        PetDef d = def(petId);
        if (d == null || d.mount()) return "Neznámý mazlíček.";
        ConfigurationSection du = getConfig().getConfigurationSection("expedition.durations");
        if (du == null || !du.contains(durKey)) return "Neznámá délka výpravy.";
        String base = "exp." + u;
        ConfigurationSection run = data.getConfigurationSection(base);
        if (run != null && run.contains(key(d.id()))) return "Tenhle mazlíček je už na výpravě.";
        if (run != null && run.getKeys(false).size() >= max) return "Máš už maximum výprav najednou (" + max + ").";
        int hours = du.getInt(durKey + ".hours", 8);
        String b = base + "." + key(d.id());
        data.set(b + ".until", now() + hours * 3600L);
        data.set(b + ".hours", hours);
        data.set(b + ".rolls", du.getInt(durKey + ".rolls", 1) + d.tier() - 1);
        data.set(b + ".name", d.name());
        data.set(b + ".id", d.id());
        save();
        if (web != null) web.dirty = true;
        return null;
    }

    /** Vyzvedne hotovou výpravu a dá kořist hráči. */
    List<String> claim(Player p, String k) {
        String b = "exp." + p.getUniqueId() + "." + k;
        int rolls = data.getInt(b + ".rolls", 1), hours = data.getInt(b + ".hours", 8);
        String pn = data.getString(b + ".name", k);
        String pid = data.getString(b + ".id", "");
        data.set(b, null);
        save();
        if (web != null) web.dirty = true;
        List<String> got = loot(p, pn, rolls, hours);
        int xp = hours * getConfig().getInt("expedition.pet-xp-per-hour", 150);
        if (xp > 0 && !pid.isEmpty()) {
            List<String> out = new ArrayList<>(got);
            if (givePetXp(p.getUniqueId(), pid, xp)) {
                msgE(p, "<white>" + pn + " získal z výpravy <#7CFC9A>+" + xp + " XP</#7CFC9A>.");
            } else {
                String pb = "petxp." + p.getUniqueId() + "." + key(pid);
                data.set(pb + ".id", pid);
                data.set(pb + ".name", pn);
                data.set(pb + ".xp", data.getInt(pb + ".xp", 0) + xp);
                save();
                msgE(p, "<white>" + pn + " získal z výpravy <#7CFC9A>+" + xp + " XP</#7CFC9A><gray> – připíše se, až ho přivoláš (/pets).");
            }
            out.add("+" + xp + " XP pro mazlíčka");
            return out;
        }
        return got;
    }

    /** Přičte XP petovi přes MCPets (reflexí). Jen když je pet právě přivolaný. */
    private boolean givePetXp(UUID u, String petId, double xp) {
        try {
            org.bukkit.plugin.Plugin mp = Bukkit.getPluginManager().getPlugin("MCPets");
            if (mp == null || !mp.isEnabled()) return false;
            Class<?> sc = Class.forName("fr.nocsy.mcpets.data.livingpets.PetStats", true, mp.getClass().getClassLoader());
            Object st = sc.getMethod("get", String.class, UUID.class).invoke(null, petId, u);
            if (st == null) return false;
            Object pet = sc.getMethod("getPet").invoke(st);
            if (pet == null || !(Boolean) pet.getClass().getMethod("isStillHere").invoke(pet)) return false;
            sc.getMethod("addExperience", double.class).invoke(st, xp);
            return true;
        } catch (Throwable t) {
            getLogger().warning("Pet XP (" + petId + "): " + t);
            return false;
        }
    }

    /** Předá přezdívky aktivních petů do MythicMobs proměnné caster.wylnick (jmenovka s Lv a HP). */
    private boolean nickFail = false;
    private void syncPetNicks() {
        if (nickFail) return;
        try {
            org.bukkit.plugin.Plugin mp = Bukkit.getPluginManager().getPlugin("MCPets");
            if (mp == null || !mp.isEnabled()) return;
            Class<?> pc = Class.forName("fr.nocsy.mcpets.data.Pet", true, mp.getClass().getClassLoader());
            Object map = pc.getMethod("getActivePets").invoke(null);
            if (!(map instanceof Map<?, ?> m)) return;
            for (Object pet : new ArrayList<>(m.values())) {
                if (pet == null) continue;
                if (!(Boolean) pc.getMethod("isStillHere").invoke(pet)) continue;
                Object am = pc.getMethod("getActiveMob").invoke(pet);
                if (am == null) continue;
                String nm = (String) pc.getMethod("getCurrentName").invoke(pet);
                if (nm == null || nm.isBlank()) continue;
                Object vars = am.getClass().getMethod("getVariables").invoke(am);
                vars.getClass().getMethod("putString", String.class, String.class).invoke(vars, "wylnick", nm.replace('\u00a7', '&'));
            }
        } catch (Throwable t) {
            nickFail = true;
            getLogger().warning("Jmenovky petů vypnuty: " + t);
        }
    }

    /** Odložené XP z výprav – připíše se, jakmile je pet přivolaný. */
    private void flushPetXp() {
        ConfigurationSection all = data.getConfigurationSection("petxp");
        if (all == null) return;
        boolean ch = false;
        for (Player p : Bukkit.getOnlinePlayers()) {
            ConfigurationSection ps = all.getConfigurationSection(p.getUniqueId().toString());
            if (ps == null) continue;
            for (String k : new ArrayList<>(ps.getKeys(false))) {
                String id = ps.getString(k + ".id", "");
                int xp = ps.getInt(k + ".xp", 0);
                if (xp <= 0 || id.isEmpty()) { ps.set(k, null); ch = true; continue; }
                if (givePetXp(p.getUniqueId(), id, xp)) {
                    msgE(p, "<white>" + ps.getString(k + ".name", id) + " dostal XP z výpravy: <#7CFC9A>+" + xp + " XP</#7CFC9A>.");
                    ps.set(k, null); ch = true;
                }
            }
            if (ps.getKeys(false).isEmpty()) all.set(p.getUniqueId().toString(), null);
        }
        if (ch) save();
    }

    private List<String> loot(Player p, String pet, int rolls, int hours) {
        ConfigurationSection ls = getConfig().getConfigurationSection("expedition.loot");
        if (ls == null) return List.of();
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
        msgE(p, "<white>" + pet + " se vrátil a přinesl: <#ffd54a>" + String.join("<gray>, </gray>", got));
        if (rare) {
            Component b = MM.deserialize(getConfig().getString("exp-prefix", EXP_PREFIX) + "<#5bc8ff>" + p.getName() + "</#5bc8ff> <white>– mazlíček " + pet + " přinesl z výpravy vzácný nález! ✨");
            for (Player o : Bukkit.getOnlinePlayers()) o.sendMessage(b);
        }
        List<String> plain = new ArrayList<>();
        for (String g2 : got) plain.add(g2.replaceAll("<[^>]+>", ""));
        return plain;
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
        if (n.equals("expedice")) { if (s instanceof Player p) openExp(p, null, 0); return true; }
        if (!s.hasPermission("wylpets.admin")) return true;
        if (a.length >= 4 && a[0].equalsIgnoreCase("websend")) { s.sendMessage(web.send(a[1], a[2], a[3])); return true; }
        if (a.length >= 3 && a[0].equalsIgnoreCase("webclaim")) { s.sendMessage(web.claim(a[1], a[2])); return true; }
        if (a.length >= 1 && a[0].equalsIgnoreCase("websync")) { web.load(); for (Player o : Bukkit.getOnlinePlayers()) web.cache(o); web.push(); s.sendMessage("OK websync"); return true; }
        if (a.length >= 1 && a[0].equalsIgnoreCase("reload")) { reloadConfig(); loadPets(); if (web != null) { web.load(); web.dirty = true; } s.sendMessage("WylPets config načten."); return true; }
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
