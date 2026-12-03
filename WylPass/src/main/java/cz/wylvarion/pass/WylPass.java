package cz.wylvarion.pass;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.FurnaceExtractEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.temporal.IsoFields;
import java.util.*;

public final class WylPass extends JavaPlugin implements Listener {
    static final ZoneId PRAGUE = ZoneId.of("Europe/Prague");
    static final MiniMessage MM = MiniMessage.miniMessage();

    // ---------- výzvy ----------
    record Challenge(String id, String type, int amount, String name, Material icon, boolean weekly) {}

    // ---------- data hráče ----------
    static final class PData {
        String name = "";
        int xp;
        Set<Integer> free = new HashSet<>(), prem = new HashSet<>();
        String dKey = "", wKey = "";
        Map<String, Integer> d = new HashMap<>(), w = new HashMap<>();
        Set<String> dDone = new HashSet<>(), wDone = new HashSet<>();
        String ptKey = ""; int ptXp; int ptAcc; // denní limit XP za čas
    }

    private YamlConfiguration data;
    private File dataFile;
    private final Map<UUID, PData> players = new HashMap<>();
    private final Map<String, Challenge> dailyPool = new LinkedHashMap<>(), weeklyPool = new LinkedHashMap<>();
    private List<Challenge> daily = List.of(), weekly = List.of();
    private String curDay = "", curWeek = "";
    private final LinkedHashSet<Long> placed = new LinkedHashSet<>();
    private boolean dirty;
    private HttpClient http;
    private String webUrl, webSecret;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        loadPools();
        loadWeb();
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        Bukkit.getPluginManager().registerEvents(this, this);
        rotate();
        Bukkit.getScheduler().runTaskTimer(this, this::minuteTick, 1200L, 1200L);
        Bukkit.getScheduler().runTaskTimer(this, () -> { if (dirty) { saveAll(); } }, 600L, 600L);
        Bukkit.getScheduler().runTaskTimer(this, this::pushWeb, 400L, 20L * 300);
        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            try { new Papi(this).register(); } catch (Throwable t) { getLogger().warning("PAPI: " + t.getMessage()); }
        }
        getLogger().info("Wylvarion Pass zapnut – sezóna " + seasonName());
    }

    @Override
    public void onDisable() { saveAll(); }

    // ---------- konfigurace ----------
    private void loadPools() {
        dailyPool.clear(); weeklyPool.clear();
        for (String kind : List.of("daily", "weekly")) {
            ConfigurationSection s = getConfig().getConfigurationSection(kind);
            if (s == null) continue;
            for (String id : s.getKeys(false)) {
                ConfigurationSection c = s.getConfigurationSection(id);
                if (c == null) continue;
                Material m = Material.matchMaterial(c.getString("icon", "PAPER"));
                Challenge ch = new Challenge(id, c.getString("type", "PLAYTIME").toUpperCase(Locale.ROOT), Math.max(1, c.getInt("amount", 1)),
                        c.getString("name", id), m != null ? m : Material.PAPER, kind.equals("weekly"));
                (kind.equals("weekly") ? weeklyPool : dailyPool).put(id, ch);
            }
        }
    }

    private void loadWeb() {
        File f = new File(getDataFolder().getParentFile(), "WylWeb/config.yml");
        if (!f.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        webUrl = y.getString("url", "https://wylvarion.cz/api/mc-sync.php");
        webSecret = y.getString("secret", "");
        if (webSecret == null || webSecret.length() < 24) webUrl = null;
    }

    String seasonId() { return getConfig().getString("season.id", "s1"); }
    String seasonName() { return getConfig().getString("season.name", "Sezóna"); }
    int maxLevel() { return getConfig().getInt("season.max-level", 50); }
    int xpPerLevel() { return Math.max(1, getConfig().getInt("season.xp-per-level", 1500)); }
    LocalDate seasonEnd() { try { return LocalDate.parse(getConfig().getString("season.end", "2099-01-01")); } catch (Exception e) { return LocalDate.of(2099, 1, 1); } }
    LocalDate seasonStart() { try { return LocalDate.parse(getConfig().getString("season.start", "2000-01-01")); } catch (Exception e) { return LocalDate.of(2000, 1, 1); } }
    boolean seasonActive() { LocalDate t = LocalDate.now(PRAGUE); return !t.isBefore(seasonStart()) && !t.isAfter(seasonEnd()); }
    boolean premium(Player p) { return p.hasPermission(getConfig().getString("season.premium-permission", "wylpass.premium")); }

    int level(PData d) { return Math.min(maxLevel(), d.xp / xpPerLevel()); }

    // ---------- rotace denních/týdenních výzev (stejné pro všechny) ----------
    private static String dayKey() { return LocalDate.now(PRAGUE).toString(); }
    private static String weekKey() { LocalDate t = LocalDate.now(PRAGUE); return t.get(IsoFields.WEEK_BASED_YEAR) + "-W" + t.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR); }

    private List<Challenge> pick(Map<String, Challenge> pool, int n, String seed) {
        List<Challenge> l = new ArrayList<>(pool.values());
        Collections.shuffle(l, new Random((seasonId() + seed).hashCode() * 31L + 7));
        return l.subList(0, Math.min(n, l.size()));
    }

    private void rotate() {
        String dk = dayKey(), wk = weekKey();
        if (!dk.equals(curDay)) { curDay = dk; daily = pick(dailyPool, getConfig().getInt("season.daily-count", 3), "d" + dk); }
        if (!wk.equals(curWeek)) { curWeek = wk; weekly = pick(weeklyPool, getConfig().getInt("season.weekly-count", 5), "w" + wk); }
    }

    // ---------- data ----------
    PData pd(OfflinePlayer p) {
        PData d = players.get(p.getUniqueId());
        if (d == null) {
            d = new PData();
            String b = "s." + seasonId() + "." + p.getUniqueId() + ".";
            d.name = data.getString(b + "name", p.getName() != null ? p.getName() : "?");
            d.xp = data.getInt(b + "xp");
            d.free.addAll(data.getIntegerList(b + "free"));
            d.prem.addAll(data.getIntegerList(b + "prem"));
            d.dKey = data.getString(b + "dKey", ""); d.wKey = data.getString(b + "wKey", "");
            ConfigurationSection ds = data.getConfigurationSection(b + "d"); if (ds != null) for (String k : ds.getKeys(false)) d.d.put(k, ds.getInt(k));
            ConfigurationSection ws = data.getConfigurationSection(b + "w"); if (ws != null) for (String k : ws.getKeys(false)) d.w.put(k, ws.getInt(k));
            d.dDone.addAll(data.getStringList(b + "dDone")); d.wDone.addAll(data.getStringList(b + "wDone"));
            d.ptKey = data.getString(b + "ptKey", ""); d.ptXp = data.getInt(b + "ptXp");
            players.put(p.getUniqueId(), d);
        }
        if (p.getName() != null) d.name = p.getName();
        if (!d.dKey.equals(curDay)) { d.dKey = curDay; d.d.clear(); d.dDone.clear(); }
        if (!d.wKey.equals(curWeek)) { d.wKey = curWeek; d.w.clear(); d.wDone.clear(); }
        return d;
    }

    private void saveAll() {
        for (Map.Entry<UUID, PData> e : players.entrySet()) {
            PData d = e.getValue();
            String b = "s." + seasonId() + "." + e.getKey() + ".";
            data.set(b + "name", d.name); data.set(b + "xp", d.xp);
            data.set(b + "free", new ArrayList<>(d.free)); data.set(b + "prem", new ArrayList<>(d.prem));
            data.set(b + "dKey", d.dKey); data.set(b + "wKey", d.wKey);
            data.set(b + "d", null); for (Map.Entry<String, Integer> x : d.d.entrySet()) data.set(b + "d." + x.getKey(), x.getValue());
            data.set(b + "w", null); for (Map.Entry<String, Integer> x : d.w.entrySet()) data.set(b + "w." + x.getKey(), x.getValue());
            data.set(b + "dDone", new ArrayList<>(d.dDone)); data.set(b + "wDone", new ArrayList<>(d.wDone));
            data.set(b + "ptKey", d.ptKey); data.set(b + "ptXp", d.ptXp);
        }
        try { data.save(dataFile); dirty = false; } catch (Exception ex) { getLogger().warning("data.yml: " + ex.getMessage()); }
    }

    // ---------- XP a postup ----------
    void addXp(Player p, PData d, int amount, String why) {
        if (amount <= 0 || !seasonActive()) return;
        int before = level(d);
        d.xp = Math.min(d.xp + amount, maxLevel() * xpPerLevel());
        dirty = true;
        int after = level(d);
        if (after > before) {
            p.sendMessage(MM.deserialize(getConfig().getString("prefix", "") + "<#ffd54a><b>Úroveň " + after + "!</b> <white>Vyzvedni si odměnu v <#5BC8FF>/pass</#5BC8FF>."));
            p.showTitle(net.kyori.adventure.title.Title.title(MM.deserialize("<gradient:#5BC8FF:#c084fc><b>PASS ÚROVEŇ " + after + "</b>"), MM.deserialize("<gray>Odměna čeká v /pass")));
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.3f);
        } else if (why != null) {
            p.sendActionBar(MM.deserialize("<#5BC8FF>+" + amount + " Pass XP <gray>– " + why));
        }
    }

    void progress(Player p, String type, String sub, int amount) {
        if (amount <= 0 || !seasonActive() || p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) return;
        rotate();
        PData d = pd(p);
        step(p, d, daily, d.d, d.dDone, type, sub, amount, getConfig().getInt("season.daily-xp", 200));
        step(p, d, weekly, d.w, d.wDone, type, sub, amount, getConfig().getInt("season.weekly-xp", 800));
    }

    private void step(Player p, PData d, List<Challenge> list, Map<String, Integer> prog, Set<String> done, String type, String sub, int amount, int xp) {
        for (Challenge c : list) {
            if (done.contains(c.id())) continue;
            boolean match = c.type().equals(type) || (sub != null && c.type().equals(type + ":" + sub));
            if (!match) continue;
            int v = Math.min(c.amount(), prog.getOrDefault(c.id(), 0) + amount);
            prog.put(c.id(), v);
            dirty = true;
            if (v >= c.amount()) {
                done.add(c.id());
                p.sendMessage(MM.deserialize(getConfig().getString("prefix", "") + "<#36f397>✔ " + (c.weekly() ? "Týdenní" : "Denní") + " výzva splněna: <white>" + c.name() + " <#5BC8FF>+" + xp + " XP"));
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.4f);
                addXp(p, d, xp, null);
            } else if (v % Math.max(1, c.amount() / 10) == 0 || v == 1) {
                p.sendActionBar(MM.deserialize("<#5BC8FF>" + c.name() + " <gray>" + v + "/" + c.amount()));
            }
        }
    }

    private void minuteTick() {
        rotate();
        if (!seasonActive()) return;
        int per = getConfig().getInt("season.playtime-xp-per-minute", 1), cap = getConfig().getInt("season.playtime-xp-daily-cap", 120);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (isAfk(p)) continue;
            PData d = pd(p);
            if (!d.ptKey.equals(curDay)) { d.ptKey = curDay; d.ptXp = 0; }
            if (d.ptXp < cap && per > 0) {
                int g = Math.min(per, cap - d.ptXp); d.ptXp += g; addXp(p, d, g, null);
                if (d.ptXp >= cap) p.sendMessage(MM.deserialize(getConfig().getString("prefix", "") + "<gray>Dnešní XP za hraní máš celé <white>(" + cap + "/" + cap + ")</white>. Dál sbírej XP za výzvy v <#5BC8FF>/pass</#5BC8FF>."));
                else if (d.ptXp % 15 == 0) p.sendActionBar(MM.deserialize("<#5BC8FF>⏱ Pass XP za hraní dnes: <white>" + d.ptXp + "/" + cap));
            }
            progress(p, "PLAYTIME", null, 1);
        }
    }

    private final Map<UUID, Location> lastLoc = new HashMap<>();
    private final Map<UUID, Integer> idle = new HashMap<>();
    private boolean isAfk(Player p) {
        Location l = p.getLocation(), o = lastLoc.put(p.getUniqueId(), l.clone());
        boolean same = o != null && o.getWorld() == l.getWorld() && o.distanceSquared(l) < 1 && Math.abs(o.getYaw() - l.getYaw()) < 1;
        int n = same ? idle.merge(p.getUniqueId(), 1, Integer::sum) : 0;
        if (!same) idle.put(p.getUniqueId(), 0);
        return n >= 3 || p.getWorld().getName().toLowerCase(Locale.ROOT).contains("afk");
    }

    // ---------- události ----------
    private static long key(Block b) { return ((long) b.getX() & 0x3FFFFFF) << 38 | ((long) b.getZ() & 0x3FFFFFF) << 12 | (b.getY() & 0xFFF) ^ (long) b.getWorld().getName().hashCode() << 60; }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Material pm = e.getBlockPlaced().getType();
        // zasazené plodiny nesledujeme – počítají se až dozrálé (věk = max), takže zneužít to nejde
        if (!(Tag.CROPS.isTagged(pm) || pm == Material.NETHER_WART || pm == Material.COCOA))
            placed.add(key(e.getBlockPlaced()));
        if (placed.size() > 50000) { Iterator<Long> it = placed.iterator(); for (int i = 0; i < 10000 && it.hasNext(); i++) { it.next(); it.remove(); } }
        progress(e.getPlayer(), "PLACE", null, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        if (placed.remove(key(b))) return;
        Material m = b.getType();
        Player p = e.getPlayer();
        if (Tag.LOGS.isTagged(m)) progress(p, "BREAK_LOG", null, 1);
        else if (m.name().endsWith("_ORE") || m == Material.ANCIENT_DEBRIS) progress(p, "BREAK_ORE", null, 1);
        else if (b.getBlockData() instanceof Ageable a && a.getAge() >= a.getMaximumAge() && (Tag.CROPS.isTagged(m) || m == Material.NETHER_WART || m == Material.COCOA))
            progress(p, "HARVEST", null, 1);
        else if (m == Material.PUMPKIN || m == Material.MELON || m == Material.SUGAR_CANE) progress(p, "HARVEST", null, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(EntityDeathEvent e) {
        Player k = e.getEntity().getKiller();
        if (k == null || e.getEntity() instanceof Player) return;
        if (e.getEntity() instanceof Enemy) progress(k, "KILL_HOSTILE", null, 1);
        progress(k, "KILL", e.getEntity().getType().name(), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() == PlayerFishEvent.State.CAUGHT_FISH && e.getCaught() instanceof Item) progress(e.getPlayer(), "FISH", null, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSmelt(FurnaceExtractEvent e) { progress(e.getPlayer(), "SMELT", null, e.getItemAmount()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(EntityBreedEvent e) { if (e.getBreeder() instanceof Player p) progress(p, "BREED", null, 1); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrade(InventoryClickEvent e) {
        if (e.getInventory().getType() == org.bukkit.event.inventory.InventoryType.MERCHANT && e.getSlotType() == org.bukkit.event.inventory.InventoryType.SlotType.RESULT
                && e.getCurrentItem() != null && e.getCurrentItem().getType() != Material.AIR && e.getWhoClicked() instanceof Player p)
            progress(p, "TRADE", null, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent e) { if (e.getItem().getType().isEdible()) progress(e.getPlayer(), "EAT", null, 1); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEnchant(EnchantItemEvent e) { progress(e.getEnchanter(), "ENCHANT", null, 1); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { lastLoc.remove(e.getPlayer().getUniqueId()); idle.remove(e.getPlayer().getUniqueId()); }

    // ---------- GUI ----------
    static final class Gui implements InventoryHolder {
        final int page; Inventory inv;
        Gui(int page) { this.page = page; }
        @Override public Inventory getInventory() { return inv; }
    }

    private ItemStack item(Material m, String name, List<String> lore, boolean glow, int amount) {
        ItemStack it = new ItemStack(m, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = it.getItemMeta();
        meta.displayName(MM.deserialize(name).decoration(TextDecoration.ITALIC, false));
        List<Component> l = new ArrayList<>();
        for (String s : lore) l.add(MM.deserialize(s).decoration(TextDecoration.ITALIC, false));
        meta.lore(l);
        meta.addItemFlags(ItemFlag.values());
        if (glow) meta.setEnchantmentGlintOverride(true);
        it.setItemMeta(meta);
        return it;
    }

    private String bar(int v, int max) {
        int n = 20, f = max <= 0 ? 0 : (int) Math.round((double) v / max * n);
        return "<#5BC8FF>" + "|".repeat(Math.max(0, f)) + "<dark_gray>" + "|".repeat(Math.max(0, n - f));
    }

    static final int PER = 1;

    int ptToday(PData d) { return d.ptKey.equals(curDay) ? d.ptXp : 0; }
    int ptCap() { return getConfig().getInt("season.playtime-xp-daily-cap", 120); }

    private ItemStack pane(Material m, String name) { return item(m, name, List.of(), false, 1); }

    /** První úroveň, která ještě není „hotová“ (vyzvednutá free, a premium pokud ho hráč má). */
    int firstOpen(Player p, PData d) {
        boolean prem = premium(p);
        for (int L = 1; L <= maxLevel(); L++) if (!d.free.contains(L) || (prem && !d.prem.contains(L))) return L;
        return maxLevel();
    }

    void open(Player p, int show) {
        rotate();
        PData d = pd(p);
        int lvl = level(d), first = firstOpen(p, d);
        int L = show <= 0 ? first : Math.max(first, Math.min(maxLevel(), show));
        boolean prem = premium(p);
        Gui g = new Gui(L);
        Inventory inv = Bukkit.createInventory(g, 45, MM.deserialize("<#2b2140><b>Wylvarion Pass</b> <#5a4a7a>· úroveň " + L));
        g.inv = inv;
        ItemStack dark = pane(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 45; i++) inv.setItem(i, dark);
        for (int i : new int[]{0, 2, 4, 6, 8}) inv.setItem(i, pane(Material.LIGHT_BLUE_STAINED_GLASS_PANE, " "));
        for (int i : new int[]{1, 3, 5, 7}) inv.setItem(i, pane(Material.CYAN_STAINED_GLASS_PANE, " "));

        boolean reached = lvl >= L;
        int inLvl = lvl >= maxLevel() ? xpPerLevel() : d.xp % xpPerLevel();
        int need = Math.max(0, L * xpPerLevel() - d.xp);
        long daysLeft = Math.max(0, Duration.between(LocalDate.now(PRAGUE).atStartOfDay(), seasonEnd().plusDays(1).atStartOfDay()).toDays());

        // hlavička
        inv.setItem(4, item(Material.NETHER_STAR, "<gradient:#7fe7ff:#c084fc><b>ÚROVEŇ " + L + "</b></gradient> <dark_gray>/ " + maxLevel(), List.of(
                "",
                reached ? "<#36f397>✔ Tuhle úroveň už máš – vyzvedni odměny!" : "<gray>Do této úrovně ti chybí <white>" + need + " XP",
                "",
                "<gray>Tvoje úroveň: <white>" + lvl + "   <gray>Pass: " + (prem ? "<#ffd54a>★ PREMIUM" : "<#7fe7ff>FREE"),
                "<gray>Sezóna " + seasonName() + " končí za <white>" + daysLeft + " dní"), true, 1));

        // odměny
        inv.setItem(11, rewardBig(L, false, reached, d.free.contains(L), true));
        inv.setItem(15, rewardBig(L, true, reached, d.prem.contains(L), prem));
        inv.setItem(20, claimBtn(L, false, reached, d.free.contains(L), true, need));
        inv.setItem(24, claimBtn(L, true, reached, d.prem.contains(L), prem, need));
        inv.setItem(13, item(Material.EXPERIENCE_BOTTLE, "<white><b>Jak získat XP?</b>", List.of(
                "",
                "<#36f397>① <white>Plň výzvy <gray>(kniha dole)",
                "<gray>   denní +" + getConfig().getInt("season.daily-xp", 200) + " XP, týdenní +" + getConfig().getInt("season.weekly-xp", 800) + " XP",
                "<#36f397>② <white>Hraj <gray>(" + getConfig().getInt("season.playtime-xp-per-minute", 1) + " XP za minutu, AFK ne)",
                "<gray>   dnes za hraní: " + bar(ptToday(d), ptCap()) + " <white>" + ptToday(d) + "/" + ptCap() + " XP",
                "<#36f397>③ <white>Vyzvedni odměny <gray>a pokračuj dál"), false, 1));

        // ukazatel postupu (7 dílků)
        int cur = reached ? xpPerLevel() : (L == lvl + 1 ? inLvl : 0);
        int filled = (int) Math.floor(cur * 7.0 / xpPerLevel());
        for (int i = 0; i < 7; i++)
            inv.setItem(28 + i, item(i < filled ? Material.LIME_STAINED_GLASS_PANE : Material.GRAY_STAINED_GLASS_PANE,
                    "<white>Postup k úrovni " + L, List.of(bar(cur, xpPerLevel()) + " <gray>" + cur + "/" + xpPerLevel() + " XP"), false, 1));

        // navigace
        inv.setItem(36, L > first ? item(Material.SPECTRAL_ARROW, "<white>← Úroveň " + (L - 1), List.of(), false, 1) : dark);
        inv.setItem(44, L < maxLevel() ? item(Material.SPECTRAL_ARROW, "<white>Úroveň " + (L + 1) + " →", List.of("<gray>Podívej se, co tě čeká"), false, 1) : dark);
        int dd = 0; for (Challenge c : daily) if (d.dDone.contains(c.id())) dd++;
        int wd = 0; for (Challenge c : weekly) if (d.wDone.contains(c.id())) wd++;
        inv.setItem(38, item(Material.WRITABLE_BOOK, "<#7fe7ff><b>Výzvy</b>", List.of("<gray>Denní splněno: <white>" + dd + "/" + daily.size(), "<gray>Týdenní splněno: <white>" + wd + "/" + weekly.size(), "", "<#36f397>▶ Klikni"), dd < daily.size(), 1));
        int claimable = 0;
        for (int x = 1; x <= lvl; x++) { if (!d.free.contains(x)) claimable++; if (prem && !d.prem.contains(x)) claimable++; }
        inv.setItem(40, claimable > 1 ? item(Material.CHEST_MINECART, "<#36f397><b>Vyzvednout vše</b> <gray>(" + claimable + ")", List.of("<gray>Máš víc odměn najednou – vezmi je všechny"), true, Math.min(64, claimable)) : item(Material.BARRIER, "<red>Zavřít", List.of(), false, 1));
        inv.setItem(42, item(Material.GOLDEN_HELMET, "<#ffd54a>Žebříček", List.of("<gray>TOP 10 hráčů sezóny"), false, 1));
        p.openInventory(inv);
    }

    private ItemStack rewardBig(int L, boolean premRow, boolean reached, boolean claimed, boolean unlocked) {
        ConfigurationSection r = getConfig().getConfigurationSection("levels." + L + "." + (premRow ? "premium" : "free"));
        Material icon = r != null ? Material.matchMaterial(r.getString("icon", "CHEST")) : Material.CHEST;
        if (icon == null) icon = Material.CHEST;
        List<String> lore = new ArrayList<>();
        lore.add("");
        if (r != null) for (String part : r.getString("text", "").split(", ")) lore.add("<dark_gray>• <white>" + part);
        if (premRow && !unlocked) { lore.add(""); lore.add("<gray>Premium pass koupíš na <white>wylvarion.cz"); }
        String head = premRow ? "<#ffd54a><b>★ PREMIUM odměna</b>" : "<#7fe7ff><b>FREE odměna</b>";
        return item(icon, head, lore, reached && unlocked && !claimed, 1);
    }

    private ItemStack claimBtn(int L, boolean premRow, boolean reached, boolean claimed, boolean unlocked, int need) {
        if (claimed) return item(Material.LIME_DYE, "<#36f397><b>✔ Vyzvednuto</b>", List.of(), false, 1);
        if (!unlocked) return item(Material.GRAY_DYE, "<#ffd54a>🔒 Jen s Premium passem", List.of("<gray>Koupíš na wylvarion.cz"), false, 1);
        if (reached) return item(Material.EMERALD, "<#36f397><b>▶ VYZVEDNOUT</b>", List.of("<gray>Klikni a odměna je tvoje"), true, 1);
        return item(Material.GRAY_DYE, "<gray>🔒 Zamčeno", List.of("<gray>Chybí ti <white>" + need + " XP"), false, 1);
    }

    static final class ChGui implements InventoryHolder {
        Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    void openChallenges(Player p) {
        rotate();
        PData d = pd(p);
        ChGui g = new ChGui();
        Inventory inv = Bukkit.createInventory(g, 45, MM.deserialize("<#1e6f9a>❄ <#2b2140><b>Výzvy passu</b>"));
        g.inv = inv;
        ItemStack dark = pane(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 45; i++) inv.setItem(i, dark);
        for (int i = 0; i < 9; i++) inv.setItem(i, pane(i % 2 == 0 ? Material.YELLOW_STAINED_GLASS_PANE : Material.ORANGE_STAINED_GLASS_PANE, " "));
        Duration toMidnight = Duration.between(ZonedDateTime.now(PRAGUE), LocalDate.now(PRAGUE).plusDays(1).atStartOfDay(PRAGUE));
        inv.setItem(4, item(Material.SUNFLOWER, "<#ffd54a><b>Denní výzvy</b>", List.of("<gray>Každá za <#5BC8FF>+" + getConfig().getInt("season.daily-xp", 200) + " XP", "<gray>Nové za <white>" + toMidnight.toHours() + " h " + toMidnight.toMinutesPart() + " min"), false, 1));
        int[] ds = {11, 13, 15};
        for (int i = 0; i < daily.size() && i < ds.length; i++) { Challenge c = daily.get(i); inv.setItem(ds[i], chItem(c, d.d.getOrDefault(c.id(), 0), d.dDone.contains(c.id()), getConfig().getInt("season.daily-xp", 200))); }
        for (int i = 18; i < 27; i++) inv.setItem(i, pane(i % 2 == 0 ? Material.PURPLE_STAINED_GLASS_PANE : Material.MAGENTA_STAINED_GLASS_PANE, " "));
        LocalDate nextMon = LocalDate.now(PRAGUE).with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY));
        Duration toWeek = Duration.between(ZonedDateTime.now(PRAGUE), nextMon.atStartOfDay(PRAGUE));
        inv.setItem(22, item(Material.CLOCK, "<#c084fc><b>Týdenní výzvy</b>", List.of("<gray>Každá za <#5BC8FF>+" + getConfig().getInt("season.weekly-xp", 800) + " XP", "<gray>Nové za <white>" + toWeek.toDays() + " d " + toWeek.toHoursPart() + " h"), false, 1));
        int[] ws = {29, 30, 31, 32, 33};
        for (int i = 0; i < weekly.size() && i < ws.length; i++) { Challenge c = weekly.get(i); inv.setItem(ws[i], chItem(c, d.w.getOrDefault(c.id(), 0), d.wDone.contains(c.id()), getConfig().getInt("season.weekly-xp", 800))); }
        inv.setItem(40, item(Material.SPECTRAL_ARROW, "<white>← Zpět na pass", List.of(), false, 1));
        inv.setItem(36, item(Material.EXPERIENCE_BOTTLE, "<#7fe7ff><b>XP za hraní</b> <gray>" + ptToday(d) + "/" + ptCap(), List.of("", bar(ptToday(d), ptCap()) + " <white>" + ptToday(d) + "/" + ptCap() + " XP dnes", "", "<gray>" + getConfig().getInt("season.playtime-xp-per-minute", 1) + " XP za minutu aktivní hry", "<gray>AFK se nepočítá, limit se maže o půlnoci"), ptToday(d) >= ptCap(), 1));
        p.openInventory(inv);
    }

    private static int inGeneral(int lvl, int inLvl) { return inLvl; }

    private ItemStack chItem(Challenge c, int v, boolean done, int xp) {
        List<String> lore = new ArrayList<>();
        lore.add("");
        lore.add(bar(v, c.amount()) + " <gray>" + v + "/" + c.amount());
        lore.add("");
        lore.add("<gray>Odměna: <#5BC8FF>+" + xp + " Pass XP");
        if (done) lore.add("<#36f397><b>✔ SPLNĚNO</b>");
        return item(done ? Material.LIME_DYE : c.icon(), (done ? "<#36f397><b>✔ " : "<white><b>") + c.name(), lore, done, 1);
    }

    private boolean claim(Player p, PData d, int L, boolean premRow) {
        if (L < 1 || L > maxLevel() || level(d) < L) return false;
        if (premRow && !premium(p)) return false;
        Set<Integer> set = premRow ? d.prem : d.free;
        if (set.contains(L)) return false;
        ConfigurationSection r = getConfig().getConfigurationSection("levels." + L + "." + (premRow ? "premium" : "free"));
        if (r == null) return false;
        set.add(L);
        dirty = true;
        saveAll();
        for (String c : r.getStringList("commands")) {
            try { Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c.replace("%player%", p.getName())); }
            catch (Exception ex) { getLogger().warning("Odměna selhala: " + c); }
        }
        p.sendMessage(MM.deserialize(getConfig().getString("prefix", "") + "<white>Vyzvednuto " + (premRow ? "<#ffd54a>PREMIUM" : "<#5BC8FF>FREE") + " <white>úroveň " + L + ": <gray>" + r.getString("text", "")));
        return true;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onGuiClick(InventoryClickEvent e) {
        InventoryHolder h = e.getInventory().getHolder();
        if (h instanceof ChGui) {
            e.setCancelled(true);
            if (e.getWhoClicked() instanceof Player p && e.getRawSlot() == 40) open(p, 0);
            return;
        }
        if (!(h instanceof Gui g)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        int L = g.page;
        PData d = pd(p);
        switch (e.getRawSlot()) {
            case 36: open(p, L - 1); return;
            case 44: open(p, L + 1); return;
            case 38: openChallenges(p); return;
            case 42: p.closeInventory(); top(p); return;
            case 40: {
                int n = 0;
                for (int x = 1; x <= level(d); x++) { if (claim(p, d, x, false)) n++; if (premium(p) && claim(p, d, x, true)) n++; }
                if (n == 0) { p.closeInventory(); return; }
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
                open(p, 0);
                return;
            }
            case 11: case 20: case 15: case 24: {
                boolean premRow = e.getRawSlot() == 15 || e.getRawSlot() == 24;
                if (claim(p, d, L, premRow)) {
                    p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
                    boolean done = d.free.contains(L) && (!premium(p) || d.prem.contains(L));
                    open(p, done ? 0 : L);
                } else p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.8f);
            }
        }
    }

    @EventHandler
    public void onGuiDrag(InventoryDragEvent e) { if (e.getInventory().getHolder() instanceof Gui || e.getInventory().getHolder() instanceof ChGui) e.setCancelled(true); }

    // ---------- žebříček ----------
    List<Map.Entry<String, Integer>> ranking() {
        Map<String, Integer> m = new HashMap<>();
        ConfigurationSection s = data.getConfigurationSection("s." + seasonId());
        if (s != null) for (String u : s.getKeys(false)) m.put(s.getString(u + ".name", "?"), s.getInt(u + ".xp"));
        for (PData d : players.values()) m.put(d.name, d.xp);
        List<Map.Entry<String, Integer>> l = new ArrayList<>(m.entrySet());
        l.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        return l;
    }

    private void top(CommandSender s) {
        saveAll();
        List<Map.Entry<String, Integer>> l = ranking();
        s.sendMessage(MM.deserialize(getConfig().getString("prefix", "") + "<#ffd54a><b>TOP 10</b> <gray>– " + seasonName()));
        for (int i = 0; i < Math.min(10, l.size()); i++)
            s.sendMessage(MM.deserialize("<gray> " + (i + 1) + ". <white>" + l.get(i).getKey() + " <dark_gray>– <#5BC8FF>úroveň " + Math.min(maxLevel(), l.get(i).getValue() / xpPerLevel()) + " <dark_gray>(" + l.get(i).getValue() + " XP)"));
    }

    // ---------- web ----------
    private void pushWeb() {
        if (webUrl == null) return;
        rotate();
        saveAll();
        JsonObject o = new JsonObject();
        o.addProperty("season", seasonName());
        o.addProperty("id", seasonId());
        o.addProperty("end", seasonEnd().toString());
        o.addProperty("maxLevel", maxLevel());
        o.addProperty("xpPerLevel", xpPerLevel());
        JsonArray top = new JsonArray();
        List<Map.Entry<String, Integer>> l = ranking();
        for (int i = 0; i < Math.min(50, l.size()); i++) {
            JsonObject j = new JsonObject();
            j.addProperty("n", l.get(i).getKey()); j.addProperty("xp", l.get(i).getValue());
            top.add(j);
        }
        o.add("top", top);
        JsonArray dl = new JsonArray(); for (Challenge c : daily) { JsonObject j = new JsonObject(); j.addProperty("name", c.name()); j.addProperty("icon", c.icon().name().toLowerCase(Locale.ROOT)); dl.add(j); }
        JsonArray wl = new JsonArray(); for (Challenge c : weekly) { JsonObject j = new JsonObject(); j.addProperty("name", c.name()); j.addProperty("icon", c.icon().name().toLowerCase(Locale.ROOT)); wl.add(j); }
        o.add("daily", dl); o.add("weekly", wl);
        JsonArray lv = new JsonArray();
        for (int L = 1; L <= maxLevel(); L++) {
            JsonObject j = new JsonObject();
            j.addProperty("l", L);
            j.addProperty("free", getConfig().getString("levels." + L + ".free.text", ""));
            j.addProperty("prem", getConfig().getString("levels." + L + ".premium.text", ""));
            lv.add(j);
        }
        o.add("levels", lv);
        String json = new Gson().toJson(o);
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(webUrl + "?action=pass")).timeout(Duration.ofSeconds(20))
                        .header("Content-Type", "application/json").header("X-Wyl-Secret", webSecret).header("User-Agent", "WylPass/1.0")
                        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8)).build();
                http.send(req, HttpResponse.BodyHandlers.discarding());
            } catch (Exception ignored) { }
        });
    }

    // ---------- příkazy ----------
    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        boolean admin = s.hasPermission("wylpass.admin");
        if (a.length == 0) {
            if (s instanceof Player p) open(p, 0); else s.sendMessage("Jen pro hráče.");
            return true;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "top": top(s); return true;
            case "reload":
                if (!admin) break;
                reloadConfig(); loadPools(); curDay = ""; curWeek = ""; rotate(); loadWeb();
                s.sendMessage("WylPass config načten."); return true;
            case "xp":
                if (!admin || a.length < 3) break;
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null) { s.sendMessage("Hráč není online."); return true; }
                try { addXp(t, pd(t), Integer.parseInt(a[2]), "admin"); s.sendMessage("OK, " + t.getName() + " má " + pd(t).xp + " XP"); } catch (NumberFormatException ex) { s.sendMessage("Číslo!"); }
                return true;
            case "premium":
                if (!admin || a.length < 2) break;
                // Premium platí jen do konce sezóny (season.end, konec dne v Praze) – pak samo vyprší.
                String perm = getConfig().getString("season.premium-permission", "wylpass.premium");
                long left;
                try {
                    left = java.time.Duration.between(java.time.ZonedDateTime.now(java.time.ZoneId.of("Europe/Prague")),
                            java.time.LocalDate.parse(getConfig().getString("season.end", "2027-02-28")).plusDays(1).atStartOfDay(java.time.ZoneId.of("Europe/Prague"))).getSeconds();
                } catch (Exception ex) { left = 0; }
                if (left > 60) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "lp user " + a[1] + " permission settemp " + perm + " true " + left + "s replace");
                else Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "lp user " + a[1] + " permission set " + perm + " true");
                Player tp = Bukkit.getPlayerExact(a[1]);
                if (tp != null) tp.sendMessage(MM.deserialize(getConfig().getString("prefix", "") + "<#ffd54a><b>Premium pass odemčen!</b> <white>Díky za podporu ❤ Otevři <#5BC8FF>/pass</#5BC8FF>."));
                s.sendMessage("Premium pass nastaven: " + a[1]); return true;
        }
        if (s instanceof Player p) open(p, 0);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String alias, String[] a) {
        if (a.length == 1) return s.hasPermission("wylpass.admin") ? List.of("top", "premium", "xp", "reload") : List.of("top");
        return null;
    }
}
