package cz.wylvarion.spleef;

import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.io.File;
import java.time.Duration;
import java.util.*;

/**
 * WylSpleef – spleef na ručně postavené aréně (třeba kruhové).
 * Podlaha se označí příkazem /spleef floor add: vezme se blok pod tebou (nebo na který koukáš) a všechny
 * navazující sněhové bloky ve stejné výšce. Bořit jde jen tahle podlaha. Kdo spadne pod podlahu, vypadne
 * a přenese se do lobby; poslední na ploše vyhrává. Po hře se podlaha obnoví do původního stavu.
 */
public final class WylSpleef extends JavaPlugin implements Listener, TabCompleter {

    enum State { WAITING, COUNTDOWN, RUNNING, ENDING }

    final class Game {
        final Arena arena;
        State state = State.WAITING;
        final LinkedHashSet<UUID> players = new LinkedHashSet<>();   // všichni v aréně (lobby i hra)
        final LinkedHashSet<UUID> alive = new LinkedHashSet<>();
        int countdown;
        long startMs;
        final Map<UUID, Location> frozen = new HashMap<>();
        Game(Arena a) { this.arena = a; }
    }

    final Map<String, Arena> arenas = new LinkedHashMap<>();
    final Map<String, Game> games = new HashMap<>();
    final Map<UUID, Game> byPlayer = new HashMap<>();
    private final Map<UUID, Integer> showFloor = new HashMap<>();
    private NamespacedKey tagKey;
    private long tick;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        tagKey = new NamespacedKey(this, "spleef_item");
        load();
        // po pádu serveru uprostřed hry vrátit podlahy
        for (Arena a : arenas.values()) { int n = a.restore(); if (n > 0) getLogger().info("Aréna " + a.id + ": obnoveno " + n + " bloků podlahy."); }
        getServer().getPluginManager().registerEvents(this, this);
        var c = getCommand("spleef");
        if (c != null) { c.setExecutor(this); c.setTabCompleter(this); }
        getServer().getScheduler().runTaskTimer(this, this::tickAll, 1L, 1L);
        // hráči, kteří jsou online a mají nevrácený inventář (reload)
        for (Player p : Bukkit.getOnlinePlayers()) restorePending(p);
        getLogger().info("WylSpleef zapnut – arén: " + arenas.size());
    }

    @Override
    public void onDisable() {
        for (Game g : new ArrayList<>(games.values())) stopGame(g, "&cHra byla ukončena (server).");
        for (Arena a : arenas.values()) a.restore();
        save();
    }

    // ------------------------------------------------------------------ data
    private File arenasFile() { return new File(getDataFolder(), "arenas.yml"); }

    void load() {
        arenas.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(arenasFile());
        ConfigurationSection s = y.getConfigurationSection("arenas");
        if (s != null) for (String id : s.getKeys(false)) arenas.put(id, Arena.load(id, s.getConfigurationSection(id)));
    }

    void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Arena a : arenas.values()) a.save(y.createSection("arenas." + a.id));
        try { y.save(arenasFile()); } catch (Exception e) { getLogger().severe("arenas.yml: " + e); }
    }

    // ------------------------------------------------------------------ zálohy hráčů (inventář, gamemode, poloha)
    private File pendingFile(UUID u) { File d = new File(getDataFolder(), "players"); d.mkdirs(); return new File(d, u + ".yml"); }

    private void backup(Player p) {
        YamlConfiguration y = new YamlConfiguration();
        y.set("gamemode", p.getGameMode().name());
        y.set("allow-flight", p.getAllowFlight());
        y.set("loc", p.getLocation());
        y.set("food", p.getFoodLevel());
        y.set("health", p.getHealth());
        try { y.save(pendingFile(p.getUniqueId())); } catch (Exception e) { getLogger().severe("záloha hráče " + p.getName() + ": " + e); }
        p.setFireTicks(0);
    }

    private static ItemStack[] cloneAll(ItemStack[] in) {
        ItemStack[] out = new ItemStack[in.length];
        for (int i = 0; i < in.length; i++) out[i] = in[i] == null ? null : in[i].clone();
        return out;
    }

    /**
     * Multiverse-Inventories při přesunu do světa arény přepne inventář na inventář toho světa.
     * Hráč má ale mít ve spleefu svůj vlastní – vrátíme mu ho a inventář světa arény si schováme,
     * před odchodem z arény ho zase vrátíme (MVI ho tak uloží beze změny a hráči se načte jeho původní).
     */
    private void carryInventory(Player p, ItemStack[] own) {
        // Ve spleefu má hráč prázdný inventář (jen lopatu). Inventář, který má po přesunu do arény
        // načtený (svůj nebo inventář světa arény od Multiverse-Inventories), se schová a před odchodem vrátí.
        ItemStack[] now = p.getInventory().getContents();
        File f = pendingFile(p.getUniqueId());
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        y.set("carry", true);
        y.set("world-inv", Arrays.asList(cloneAll(now)));
        try { y.save(f); } catch (Exception e) { getLogger().severe("záloha inventáře světa: " + e); return; }
        p.getInventory().clear();
    }

    /** odebere jen věci, které dal spleef (lopata, sněhové koule) – na nic jiného v inventáři nesahá */
    private void removeGameItems(Player p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) if (isGameItem(inv.getItem(i))) inv.setItem(i, null);
        if (isGameItem(p.getItemOnCursor())) p.setItemOnCursor(null);
    }

    private boolean isGameItem(ItemStack it) {
        return it != null && it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(tagKey, org.bukkit.persistence.PersistentDataType.BYTE);
    }

    /** vrátí inventář a režim; teleport = vrátit i na původní místo */
    @SuppressWarnings("unchecked")
    private void restore(Player p, boolean teleportBack) {
        File f = pendingFile(p.getUniqueId());
        if (!f.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        removeGameItems(p);
        if (y.getBoolean("carry")) {   // vrátit inventář světa arény, než hráč odejde (jeho vlastní mu načte MVI)
            List<?> wi = y.getList("world-inv");
            ItemStack[] arr = new ItemStack[p.getInventory().getContents().length];
            if (wi != null) for (int i = 0; i < Math.min(arr.length, wi.size()); i++) arr[i] = wi.get(i) instanceof ItemStack it ? it : null;
            p.getInventory().setContents(arr);
            teleportBack = true;   // musí opustit svět arény, jinak by mu zůstal inventář světa
        }
        List<?> inv = y.getList("inv");
        if (inv != null) {   // starý formát zálohy (verze 1.0–1.2 inventář mazala) – vrátit
            ItemStack[] arr = new ItemStack[p.getInventory().getSize()];
            for (int i = 0; i < Math.min(arr.length, inv.size()); i++) arr[i] = inv.get(i) instanceof ItemStack it ? it : null;
            p.getInventory().setContents(arr);
        }
        p.setGameMode(GameMode.SURVIVAL);   // ze spleefu se odchází vždy v survivalu
        p.setFlying(false);
        p.setAllowFlight(y.getBoolean("allow-flight") && p.hasPermission("essentials.fly"));
        p.setFoodLevel(y.getInt("food", 20));
        p.setFallDistance(0);
        if (teleportBack) { Location l = y.getLocation("loc"); if (l != null && l.getWorld() != null) p.teleport(l); }
        f.delete();
    }

    private void restorePending(Player p) {
        if (byPlayer.containsKey(p.getUniqueId())) return;
        if (pendingFile(p.getUniqueId()).exists()) { restore(p, true); send(p, "&7Vrátil jsem ti věci z minulé spleef hry."); }
    }

    // ------------------------------------------------------------------ pomocné
    String prefix() { return getConfig().getString("messages.prefix", "&f&lSPLEEF &8» &7"); }
    void send(CommandSender s, String m) { s.sendMessage(Text.c(prefix() + m)); }
    void toGame(Game g, String m) { for (UUID u : g.players) { Player p = Bukkit.getPlayer(u); if (p != null) send(p, m); } }

    private ItemStack tagged(Material m, String name) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Text.c(name).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
        meta.setUnbreakable(true);
        meta.getPersistentDataContainer().set(tagKey, org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(meta);
        return it;
    }

    private boolean floorMaterial(Material m) {
        for (String s : getConfig().getStringList("floor-materials")) if (m.name().equalsIgnoreCase(s)) return true;
        return false;
    }

    // ------------------------------------------------------------------ hra
    void join(Player p, Arena a) {
        if (byPlayer.containsKey(p.getUniqueId())) { send(p, "&cUž jsi ve spleefu. &7/spleef leave"); return; }
        if (a.lobby == null || a.floor.isEmpty() || a.world() == null) { send(p, "&cAréna není připravená (chybí lobby nebo podlaha)."); return; }
        Game g = games.computeIfAbsent(a.id, k -> new Game(a));
        if (g.state != State.WAITING) { send(p, "&cHra už běží – počkej na další kolo."); return; }
        backup(p);
        ItemStack[] own = cloneAll(p.getInventory().getContents());
        p.setGameMode(GameMode.SURVIVAL);
        p.setAllowFlight(false); p.setFlying(false);
        p.teleport(a.lobby);
        carryInventory(p, own);
        p.setGameMode(GameMode.SURVIVAL);          // svět arény může mít vynucený jiný režim (event = creative)
        p.setAllowFlight(false); p.setFlying(false);
        g.players.add(p.getUniqueId());
        byPlayer.put(p.getUniqueId(), g);
        toGame(g, "&e" + p.getName() + " &7se připojil &8(" + g.players.size() + ")");
        int auto = getConfig().getInt("auto-start-players", 0);
        if (auto > 0 && g.players.size() >= auto) startGame(null, g);
        else send(p, "&7Čekej v lobby, hru spustí admin. &8(/spleef leave = odejít)");
        for (Player o : Bukkit.getOnlinePlayers())
            if (o.hasPermission("wylspleef.admin") && !g.players.contains(o.getUniqueId()))
                send(o, "&f" + p.getName() + " &7čeká na spleef &f" + a.id + " &8(" + g.players.size() + ") &7– start: &f/spleef start " + a.id);
    }

    void leave(Player p, boolean quitting) {
        Game g = byPlayer.get(p.getUniqueId());
        if (g == null) return;
        boolean wasAlive = g.alive.contains(p.getUniqueId());
        g.players.remove(p.getUniqueId());
        g.alive.remove(p.getUniqueId());
        g.frozen.remove(p.getUniqueId());
        byPlayer.remove(p.getUniqueId());
        restore(p, true);
        if (!quitting) send(p, "&7Odešel jsi ze spleefu.");
        if (wasAlive && (g.state == State.RUNNING || g.state == State.COUNTDOWN)) {
            toGame(g, "&e" + p.getName() + " &7odešel ze hry. &8Zbývá " + g.alive.size());
            checkWin(g);
        }
        if (g.players.isEmpty() && g.state == State.WAITING) games.remove(g.arena.id);
    }

    void startGame(CommandSender by, Game g) {
        if (g.state != State.WAITING) { if (by != null) send(by, "&cHra už běží."); return; }
        List<Player> ps = new ArrayList<>();
        for (UUID u : g.players) { Player p = Bukkit.getPlayer(u); if (p != null) ps.add(p); }
        int min = Math.max(2, getConfig().getInt("min-players", 2));
        if (ps.size() < min) { if (by != null) send(by, "&cMálo hráčů (" + ps.size() + "/" + min + "). Hráči se přidají přes &f/spleef join " + g.arena.id); return; }
        Arena a = g.arena;
        a.restore();
        List<Location> spawns = pickSpawns(a, ps.size());
        g.alive.clear();
        int i = 0;
        for (Player p : ps) {
            Location s = spawns.get(i++ % spawns.size());
            p.teleport(s);
            p.setGameMode(GameMode.SURVIVAL);
            p.setAllowFlight(false); p.setFlying(false);
            p.setFoodLevel(20); p.setSaturation(20f);
            p.setHealth(Objects.requireNonNull(p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)).getValue());
            removeGameItems(p);
            if (getConfig().getBoolean("give-shovel", true)) {
                ItemStack sh = tagged(Material.DIAMOND_SHOVEL, "&b&lSpleef lopata");
                ItemMeta m = sh.getItemMeta(); m.addEnchant(Enchantment.EFFICIENCY, 5, true); sh.setItemMeta(m);
                int slot = p.getInventory().firstEmpty();
                if (slot >= 0) {
                    p.getInventory().setItem(slot, sh);
                    if (slot < 9) p.getInventory().setHeldItemSlot(slot);
                } else send(p, "&eMáš plný inventář, lopatu ti nemám kam dát – sníh ale rozbiješ i rukou na jedno kliknutí.");
            }
            g.alive.add(p.getUniqueId());
            g.frozen.put(p.getUniqueId(), s);
        }
        g.countdown = Math.max(1, getConfig().getInt("countdown-seconds", 5)) * 20;
        g.state = State.COUNTDOWN;
        toGame(g, "&aHra začíná! &7Hráčů: &f" + g.alive.size() + " &8· &7Boř sníh pod soupeři, kdo spadne, vypadává.");
        if (by != null && !g.players.contains(by instanceof Player bp ? bp.getUniqueId() : null)) send(by, "&aSpleef na &f" + a.id + " &aspuštěn (" + g.alive.size() + " hráčů).");
    }

    /** spawny: nastavené, jinak náhodné bloky horní vrstvy podlahy co nejdál od sebe */
    private List<Location> pickSpawns(Arena a, int n) {
        if (!a.spawns.isEmpty()) {
            List<Location> l = new ArrayList<>(a.spawns);
            Collections.shuffle(l);
            return l;
        }
        int top = a.maxFloorY();
        List<Long> cand = new ArrayList<>();
        for (long k : a.floor.keySet()) if (Arena.ky(k) == top) cand.add(k);
        Collections.shuffle(cand);
        List<Location> out = new ArrayList<>();
        World w = a.world();
        for (long k : cand) {
            Location l = new Location(w, Arena.kx(k) + 0.5, top + 1, Arena.kz(k) + 0.5);
            boolean ok = true;
            for (Location o : out) if (o.distanceSquared(l) < 9) { ok = false; break; }
            if (ok) out.add(l);
            if (out.size() >= n) break;
        }
        if (out.isEmpty()) out.add(a.lobby);
        for (Location l : out) l.setYaw(new Random().nextFloat() * 360f);
        return out;
    }

    void eliminate(Game g, Player p, String why) {
        if (!g.alive.remove(p.getUniqueId())) return;
        g.frozen.remove(p.getUniqueId());
        removeGameItems(p);
        p.setFallDistance(0);
        p.setGameMode(GameMode.SURVIVAL);
        p.teleport(g.arena.lobby);
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
        p.showTitle(Title.title(Text.c("&c&lVYPADL JSI"), Text.c("&7Počkej v lobby na konec hry"),
                Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(1800), Duration.ofMillis(400))));
        toGame(g, "&c✖ &f" + p.getName() + " &7" + why + " &8· zbývá &f" + g.alive.size());
        checkWin(g);
    }

    private void checkWin(Game g) {
        if (g.state != State.RUNNING && g.state != State.COUNTDOWN) return;
        if (g.alive.size() > 1) return;
        Player winner = g.alive.isEmpty() ? null : Bukkit.getPlayer(g.alive.iterator().next());
        endGame(g, winner);
    }

    private void endGame(Game g, Player winner) {
        g.state = State.ENDING;
        g.frozen.clear();
        if (winner != null) {
            Bukkit.broadcast(Text.c(prefix() + "&6&l🏆 &e" + winner.getName() + " &fvyhrál spleef na aréně &b" + g.arena.id + "&f!"));
            winner.showTitle(Title.title(Text.c("&6&lVÝHRA!"), Text.c("&eJsi poslední na ploše"),
                    Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(2500), Duration.ofMillis(500))));
            winner.playSound(winner.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
            for (int i = 0; i < 3; i++) {
                final int d = i;
                getServer().getScheduler().runTaskLater(this, () -> firework(winner.getLocation()), 10L * d);
            }
            for (String c : getConfig().getStringList("winner-commands"))
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c.replace("%player%", winner.getName()).replace("%arena%", g.arena.id));
        } else toGame(g, "&eHra skončila bez vítěze.");
        getServer().getScheduler().runTaskLater(this, () -> finish(g), 60L);
    }

    /** konec kola: obnova podlahy, vrácení věcí, všichni do lobby */
    private void finish(Game g) {
        int n = g.arena.restore();
        for (UUID u : new ArrayList<>(g.players)) {
            Player p = Bukkit.getPlayer(u);
            byPlayer.remove(u);
            if (p == null) continue;
            restore(p, false);
            toSpawn(p, g.arena);
            send(p, "&7Kolo skončilo, plocha je obnovená. &8(/spleef join " + g.arena.id + " = hrát znovu)");
        }
        games.remove(g.arena.id);
        getLogger().info("Spleef " + g.arena.id + ": konec kola, obnoveno " + n + " bloků.");
    }

    void stopGame(Game g, String msg) {
        toGame(g, msg);
        for (UUID u : new ArrayList<>(g.players)) {
            Player p = Bukkit.getPlayer(u);
            byPlayer.remove(u);
            if (p != null) { restore(p, false); toSpawn(p, g.arena); }
        }
        g.arena.restore();
        games.remove(g.arena.id);
    }

    /** po konci hry: příkaz z configu za hráče (výchozí /spawn), jinak lobby */
    private void toSpawn(Player p, Arena a) {
        String c = getConfig().getString("end-command", "spawn");
        if (c != null && !c.isBlank()) {
            boolean ok = false;
            try { ok = p.performCommand(c.replace("%player%", p.getName()).replaceFirst("^/", "")); } catch (Exception ignored) { }
            if (ok) return;
        }
        if (a.lobby != null) p.teleport(a.lobby);
    }

    private void firework(Location l) {
        Firework fw = l.getWorld().spawn(l, Firework.class);
        FireworkMeta m = fw.getFireworkMeta();
        m.addEffect(FireworkEffect.builder().withColor(Color.WHITE, Color.AQUA).withFade(Color.BLUE).with(FireworkEffect.Type.BALL_LARGE).trail(true).build());
        m.setPower(1);
        fw.setFireworkMeta(m);
    }

    private void tickAll() {
        tick++;
        for (Game g : new ArrayList<>(games.values())) {
            if (g.state == State.COUNTDOWN) {
                if (g.countdown % 20 == 0) {
                    int s = g.countdown / 20;
                    for (UUID u : g.alive) {
                        Player p = Bukkit.getPlayer(u);
                        if (p == null) continue;
                        p.showTitle(Title.title(Text.c("&e&l" + s), Text.c("&7Připrav se…"),
                                Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ofMillis(100))));
                        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
                    }
                }
                if (--g.countdown <= 0) {
                    g.state = State.RUNNING;
                    g.startMs = System.currentTimeMillis();
                    g.frozen.clear();
                    for (UUID u : g.alive) {
                        Player p = Bukkit.getPlayer(u);
                        if (p == null) continue;
                        p.showTitle(Title.title(Text.c("&a&lBOŘ!"), Text.c("&7Poslední na ploše vyhrává"),
                                Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ofMillis(300))));
                        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.4f);
                    }
                }
            } else if (g.state == State.RUNNING) {
                long max = getConfig().getLong("max-seconds", 600) * 1000L;
                if (max > 0 && System.currentTimeMillis() - g.startMs > max) {
                    toGame(g, "&eČas vypršel – remíza, " + g.alive.size() + " hráčů přežilo.");
                    endGame(g, null);
                    continue;
                }
                double line = g.arena.deathLine(getConfig().getInt("death-depth", 2));
                for (UUID u : new ArrayList<>(g.alive)) {
                    Player p = Bukkit.getPlayer(u);
                    if (p == null) continue;
                    if (p.getWorld() != g.arena.world() || p.getLocation().getY() < line) eliminate(g, p, "spadl z plochy");
                    else if (p.isInWater() || p.isInLava()) eliminate(g, p, "spadl dolů");
                }
                if (tick % 10 == 0) {
                    long s = (System.currentTimeMillis() - g.startMs) / 1000;
                    for (UUID u : g.players) {
                        Player p = Bukkit.getPlayer(u);
                        if (p != null) p.sendActionBar(Text.c("&f❄ Na ploše: &a" + g.alive.size() + " &8· &7čas &f" + String.format("%d:%02d", s / 60, s % 60)
                                + (g.alive.contains(u) ? "" : " &8· &7diváš se")));
                    }
                }
            } else if (g.state == State.WAITING && tick % 20 == 0) {
                for (UUID u : g.players) {
                    Player p = Bukkit.getPlayer(u);
                    if (p != null) p.sendActionBar(Text.c("&e⏳ Čekáme na start… &7(" + g.players.size() + " hráčů) &8· /spleef leave"));
                }
            }
        }
        // zobrazení podlahy adminovi
        if (tick % 10 == 0 && !showFloor.isEmpty()) {
            for (UUID u : new ArrayList<>(showFloor.keySet())) {
                Player p = Bukkit.getPlayer(u);
                int left = showFloor.get(u) - 10;
                if (p == null || left <= 0) { showFloor.remove(u); continue; }
                showFloor.put(u, left);
                for (Arena a : arenas.values()) {
                    if (!p.getWorld().getName().equals(a.world)) continue;
                    int i = 0;
                    for (long k : a.floor.keySet()) {
                        if ((i++ & 1) == 1) continue;
                        Location l = new Location(p.getWorld(), Arena.kx(k) + 0.5, Arena.ky(k) + 1.1, Arena.kz(k) + 0.5);
                        if (l.distanceSquared(p.getLocation()) > 64 * 64) continue;
                        p.spawnParticle(Particle.HAPPY_VILLAGER, l, 1, 0, 0, 0, 0);
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ události
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageBlock(BlockDamageEvent e) {
        Game g = byPlayer.get(e.getPlayer().getUniqueId());
        if (g == null || g.state != State.RUNNING || !g.alive.contains(e.getPlayer().getUniqueId())) return;
        if (g.arena.isFloor(e.getBlock()) && floorMaterial(e.getBlock().getType())) e.setInstaBreak(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        Game g = byPlayer.get(p.getUniqueId());
        Block b = e.getBlock();
        if (g == null) {
            // podlahu arén nikdo mimo hru nerozbije (admin jen v creativu, mimo běžící hru)
            for (Arena a : arenas.values()) if (a.isFloor(b)) {
                Game running = games.get(a.id);
                if (running != null && running.state != State.WAITING) { e.setCancelled(true); return; }
                if (!(p.hasPermission("wylspleef.admin") && p.getGameMode() == GameMode.CREATIVE)) e.setCancelled(true);
                return;
            }
            return;
        }
        e.setCancelled(true);
        if (g.state != State.RUNNING || !g.alive.contains(p.getUniqueId())) return;
        if (!g.arena.isFloor(b) || !floorMaterial(b.getType())) return;
        b.setType(Material.AIR, false);
        p.playSound(b.getLocation(), Sound.BLOCK_SNOW_BREAK, 0.8f, 1.2f);
        if (getConfig().getBoolean("snowball-per-block", true)) {
            ItemStack sb = tagged(Material.SNOWBALL, "&f&lSpleef koule");
            p.getInventory().addItem(sb);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (byPlayer.containsKey(e.getPlayer().getUniqueId())) { e.setCancelled(true); return; }
        for (Arena a : arenas.values()) {
            if (a.isFloor(e.getBlockPlaced())) {
                Game g = games.get(a.id);
                if (g != null && g.state != State.WAITING) e.setCancelled(true);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onProjectileHit(ProjectileHitEvent e) {
        if (!(e.getEntity() instanceof Snowball sb) || !(sb.getShooter() instanceof Player shooter)) return;
        Game g = byPlayer.get(shooter.getUniqueId());
        if (g == null || g.state != State.RUNNING) return;
        if (e.getHitEntity() instanceof Player victim && g.alive.contains(victim.getUniqueId()) && victim != shooter) {
            double kb = getConfig().getDouble("snowball-knockback", 0.9);
            Vector v = victim.getLocation().toVector().subtract(shooter.getLocation().toVector()).setY(0);
            if (v.lengthSquared() > 0.0001) victim.setVelocity(v.normalize().multiply(kb).setY(0.3));
        }
        Block hit = e.getHitBlock();
        if (hit != null && getConfig().getBoolean("snowball-breaks-floor", true) && g.arena.isFloor(hit) && floorMaterial(hit.getType())) {
            hit.setType(Material.AIR, false);
            hit.getWorld().playSound(hit.getLocation(), Sound.BLOCK_SNOW_BREAK, 0.8f, 1.2f);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && byPlayer.containsKey(p.getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player p && byPlayer.containsKey(p.getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Game g = byPlayer.get(e.getPlayer().getUniqueId());
        if (g == null || g.state != State.COUNTDOWN) return;
        Location fz = g.frozen.get(e.getPlayer().getUniqueId());
        if (fz == null) return;
        Location to = e.getTo();
        if (Math.abs(to.getX() - fz.getX()) > 0.05 || Math.abs(to.getZ() - fz.getZ()) > 0.05) {
            Location back = fz.clone(); back.setYaw(to.getYaw()); back.setPitch(to.getPitch()); back.setY(Math.max(to.getY(), fz.getY()));
            e.setTo(back);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onOpen(org.bukkit.event.inventory.InventoryOpenEvent e) {
        if (e.getPlayer() instanceof Player p && byPlayer.containsKey(p.getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent e) { if (byPlayer.containsKey(e.getPlayer().getUniqueId())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStand(org.bukkit.event.player.PlayerArmorStandManipulateEvent e) { if (byPlayer.containsKey(e.getPlayer().getUniqueId())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) { if (byPlayer.containsKey(e.getPlayer().getUniqueId())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) { if (e.getEntity() instanceof Player p && byPlayer.containsKey(p.getUniqueId())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onInv(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player p && byPlayer.containsKey(p.getUniqueId()) && e.getClickedInventory() != p.getInventory()) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Game g = byPlayer.get(e.getPlayer().getUniqueId());
        if (g == null || e.getCause() == PlayerTeleportEvent.TeleportCause.PLUGIN) return;
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCmd(PlayerCommandPreprocessEvent e) {
        if (!byPlayer.containsKey(e.getPlayer().getUniqueId())) return;
        String c = e.getMessage().toLowerCase(Locale.ROOT).split(" ")[0];
        if (c.equals("/spleef") || c.equals("/spl") || e.getPlayer().hasPermission("wylspleef.admin")) return;
        e.setCancelled(true);
        send(e.getPlayer(), "&cVe spleefu nejdou příkazy. &7/spleef leave = odejít");
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) { if (byPlayer.containsKey(e.getPlayer().getUniqueId())) leave(e.getPlayer(), true); }
    @EventHandler public void onJoin(PlayerJoinEvent e) { getServer().getScheduler().runTaskLater(this, () -> restorePending(e.getPlayer()), 20L); }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent e) {
        Game g = byPlayer.get(e.getEntity().getUniqueId());
        if (g == null) return;
        e.getDrops().clear(); e.setKeepInventory(true); e.setKeepLevel(true);
        Player p = e.getEntity();
        getServer().getScheduler().runTask(this, () -> leave(p, false));
    }

    // ------------------------------------------------------------------ označení podlahy
    /** flood-fill navazujících bloků podlahy ve stejné výšce */
    int addFloor(Arena a, Block start) {
        int limit = 60000;
        Deque<Block> q = new ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        q.add(start);
        seen.add(Arena.key(start.getX(), start.getY(), start.getZ()));
        int added = 0;
        while (!q.isEmpty() && seen.size() < limit) {
            Block b = q.poll();
            if (!floorMaterial(b.getType())) continue;
            if (a.floor.put(Arena.key(b.getX(), b.getY(), b.getZ()), b.getBlockData().getAsString()) == null) added++;
            for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                Block n = b.getRelative(f);
                if (seen.add(Arena.key(n.getX(), n.getY(), n.getZ()))) q.add(n);
            }
        }
        return added;
    }

    private Block floorBlockFor(Player p) {
        Block t = p.getTargetBlockExact(8);
        if (t != null && floorMaterial(t.getType())) return t;
        Block below = p.getLocation().subtract(0, 0.2, 0).getBlock();
        if (floorMaterial(below.getType())) return below;
        below = below.getRelative(BlockFace.DOWN);
        return floorMaterial(below.getType()) ? below : null;
    }

    // ------------------------------------------------------------------ příkazy
    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String sub = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
        Player p = s instanceof Player pl ? pl : null;
        boolean admin = s.hasPermission("wylspleef.admin");
        switch (sub) {
            case "join" -> {
                if (p == null) return true;
                Arena ar = a.length > 1 ? arenas.get(a[1].toLowerCase(Locale.ROOT)) : (arenas.size() == 1 ? arenas.values().iterator().next() : null);
                if (ar == null) { send(s, "&7Použití: &f/spleef join <aréna> &8(/spleef list)"); return true; }
                join(p, ar);
            }
            case "leave" -> { if (p != null) { if (!byPlayer.containsKey(p.getUniqueId())) send(p, "&7Nejsi ve spleefu."); else leave(p, false); } }
            case "list" -> {
                if (arenas.isEmpty()) { send(s, "&7Zatím žádné arény."); return true; }
                for (Arena ar : arenas.values()) {
                    Game g = games.get(ar.id);
                    s.sendMessage(Text.c("  &b" + ar.id + " &7– " + (g == null ? "&avolno" : g.state == State.WAITING ? "&ečeká " + g.players.size() + " hráčů" : "&chraje se (" + g.alive.size() + " na ploše)")));
                }
            }
            default -> { if (!admin || !admin(s, p, sub, a)) help(s, admin); }
        }
        return true;
    }

    private void help(CommandSender s, boolean admin) {
        send(s, "&fSpleef:");
        s.sendMessage(Text.c("  &b/spleef join <aréna> &7· &b/spleef leave &7· &b/spleef list"));
        if (!admin) return;
        s.sendMessage(Text.c("&6Admin – příprava:"));
        s.sendMessage(Text.c("  &e/spleef create <aréna> &7· &e/spleef delete <aréna>"));
        s.sendMessage(Text.c("  &e/spleef setlobby <aréna> &7– lobby = kde stojíš (sem jdou i vypadlí)"));
        s.sendMessage(Text.c("  &e/spleef floor circle <aréna> <poloměr> [postavit] &7– kruh se středem pod tebou; s &fpostavit&7 doplní sníh"));
        s.sendMessage(Text.c("  &e/spleef floor add <aréna> &7– celá navazující sněhová plocha, na které stojíš &7· &e/spleef floor remove <aréna> &7– odznačí patro pod tebou"));
        s.sendMessage(Text.c("  &e/spleef floor clear <aréna> &7· &e/spleef floor show <aréna> &7(částice 30 s)"));
        s.sendMessage(Text.c("  &e/spleef addspawn <aréna> &7· &e/spleef clearspawns <aréna> &7(bez spawnů = náhodně po ploše)"));
        s.sendMessage(Text.c("  &e/spleef setdeathy <aréna> &7– výška, pod kterou se vypadává (jinak 2 bloky pod podlahou)"));
        s.sendMessage(Text.c("&6Admin – hra:"));
        s.sendMessage(Text.c("  &e/spleef start <aréna> &7· &e/spleef stop <aréna> &7· &e/spleef reset <aréna> &7(obnoví plochu) &7· &e/spleef info <aréna> &7· &e/spleef reload"));
    }

    private Arena need(CommandSender s, String[] a) {
        if (a.length < 2) { send(s, "&cChybí název arény."); return null; }
        Arena ar = arenas.get(a[1].toLowerCase(Locale.ROOT));
        if (ar == null) send(s, "&cAréna neexistuje.");
        return ar;
    }

    private boolean admin(CommandSender s, Player p, String sub, String[] a) {
        switch (sub) {
            case "create" -> {
                if (p == null || a.length < 2) return false;
                String id = a[1].toLowerCase(Locale.ROOT);
                if (!id.matches("[a-z0-9_-]{1,32}")) { send(s, "&cNázev: malá písmena, čísla, _ a -."); return true; }
                if (arenas.containsKey(id)) { send(s, "&cAréna už existuje."); return true; }
                Arena ar = new Arena(id); ar.world = p.getWorld().getName();
                arenas.put(id, ar); save();
                send(s, "&aAréna &f" + id + " &avytvořena. Dál: &f/spleef setlobby " + id + "&a, &f/spleef floor add " + id);
            }
            case "delete" -> {
                Arena ar = need(s, a); if (ar == null) return true;
                Game g = games.get(ar.id); if (g != null) stopGame(g, "&cAréna byla smazána.");
                arenas.remove(ar.id); save(); send(s, "&aAréna smazána (bloky ve světě zůstaly).");
            }
            case "setlobby" -> {
                Arena ar = need(s, a); if (ar == null || p == null) return true;
                ar.lobby = p.getLocation().clone(); save(); send(s, "&aLobby nastaveno.");
            }
            case "addspawn" -> {
                Arena ar = need(s, a); if (ar == null || p == null) return true;
                ar.spawns.add(p.getLocation().clone()); save(); send(s, "&aSpawn #" + ar.spawns.size() + " přidán.");
            }
            case "clearspawns" -> {
                Arena ar = need(s, a); if (ar == null) return true;
                ar.spawns.clear(); save(); send(s, "&aSpawny smazány – hráči se rozmístí náhodně po ploše.");
            }
            case "setdeathy" -> {
                Arena ar = need(s, a); if (ar == null || p == null) return true;
                ar.deathY = p.getLocation().getBlockY(); save(); send(s, "&aVypadává se pod Y &f" + ar.deathY + "&a.");
            }
            case "floor" -> {
                if (a.length < 3) return false;
                String op = a[1].toLowerCase(Locale.ROOT);
                Arena ar = arenas.get(a[2].toLowerCase(Locale.ROOT));
                if (ar == null) { send(s, "&cAréna neexistuje."); return true; }
                switch (op) {
                    case "add" -> {
                        if (p == null) return true;
                        if (!p.getWorld().getName().equals(ar.world)) { send(s, "&cAréna je ve světě " + ar.world + "."); return true; }
                        Game g = games.get(ar.id);
                        if (g != null && g.state != State.WAITING) { send(s, "&cBěhem hry ne."); return true; }
                        Block b = floorBlockFor(p);
                        if (b == null) { send(s, "&cStoupni si na sníh (nebo se na něj podívej)."); return true; }
                        int n = addFloor(ar, b); save();
                        send(s, "&aPřidáno &f" + n + " &abloků podlahy (výška Y " + b.getY() + "). Celkem &f" + ar.floor.size() + "&a. Další patro: stoupni si na něj a znovu &f/spleef floor add " + ar.id);
                        showFloor.put(p.getUniqueId(), 200);
                    }
                    case "circle", "kruh" -> {
                        if (p == null || a.length < 4) { send(s, "&7Použití: &f/spleef floor circle <aréna> <poloměr> [postavit [blok]] &8– střed = blok, na kterém stojíš"); return true; }
                        if (!p.getWorld().getName().equals(ar.world)) { send(s, "&cAréna je ve světě " + ar.world + "."); return true; }
                        Game g = games.get(ar.id);
                        if (g != null && g.state != State.WAITING) { send(s, "&cBěhem hry ne."); return true; }
                        double r;
                        try { r = Double.parseDouble(a[3].replace(',', '.')); } catch (Exception ex) { send(s, "&cPoloměr musí být číslo."); return true; }
                        if (r < 1 || r > 120) { send(s, "&cPoloměr 1–120."); return true; }
                        boolean build = a.length > 4 && (a[4].equalsIgnoreCase("postavit") || a[4].equalsIgnoreCase("build"));
                        Material buildMat = Material.SNOW_BLOCK;
                        if (build && a.length > 5) {
                            Material m = Material.matchMaterial(a[5]);
                            if (m == null || !m.isBlock() || !m.isSolid()) { send(s, "&cNeznámý pevný blok: " + a[5]); return true; }
                            buildMat = m;
                        }
                        if (build && !floorMaterial(buildMat)) {   // ať jde nový materiál bořit
                            List<String> fm = new ArrayList<>(getConfig().getStringList("floor-materials"));
                            fm.add(buildMat.name()); getConfig().set("floor-materials", fm); saveConfig();
                            send(s, "&7Blok &f" + buildMat.name() + " &7přidán mezi bloky, které jdou ve spleefu bořit.");
                        }
                        Block c = p.getLocation().subtract(0, 0.2, 0).getBlock();
                        if (c.getType().isAir()) c = c.getRelative(BlockFace.DOWN);
                        int cx = c.getX(), cy = c.getY(), cz = c.getZ(), R = (int) Math.ceil(r);
                        int added = 0, built = 0, skipped = 0;
                        for (int dx = -R; dx <= R; dx++) for (int dz = -R; dz <= R; dz++) {
                            if (dx * dx + dz * dz > r * r + r * 0.5) continue;           // +půl bloku = hezčí kulatý okraj
                            Block b = p.getWorld().getBlockAt(cx + dx, cy, cz + dz);
                            if (build && (b.getType().isAir() || (buildMat != Material.SNOW_BLOCK && floorMaterial(b.getType()) && b.getType() != buildMat))) { b.setType(buildMat, false); built++; }
                            if (!floorMaterial(b.getType())) { skipped++; continue; }
                            if (ar.floor.put(Arena.key(b.getX(), b.getY(), b.getZ()), b.getBlockData().getAsString()) == null) added++;
                        }
                        save();
                        send(s, "&aKruh r=" + a[3] + " na Y " + cy + ": označeno &f" + added + " &abloků" + (build ? ", postaveno &f" + built + " &asněhu" : "")
                                + (skipped > 0 ? " &7(" + skipped + " bloků v kruhu není sníh – přeskočeno" + (build ? "" : "; přidej &fpostavit&7, ať se díry doplní sněhem") + ")" : "") + "&a. Celkem &f" + ar.floor.size());
                        showFloor.put(p.getUniqueId(), 200);
                    }
                    case "remove" -> {
                        if (p == null) return true;
                        Block b = floorBlockFor(p);
                        if (b == null || !ar.isFloor(b)) { send(s, "&cStoupni si na označenou podlahu (nebo se na ni koukni)."); return true; }
                        int y = b.getY(), n = 0;
                        for (Iterator<Long> it = ar.floor.keySet().iterator(); it.hasNext(); ) if (Arena.ky(it.next()) == y) { it.remove(); n++; }
                        save(); send(s, "&aOdznačeno patro Y " + y + " (" + n + " bloků).");
                    }
                    case "clear" -> { ar.floor.clear(); save(); send(s, "&aPodlaha odznačena."); }
                    case "show" -> { if (p != null) { showFloor.put(p.getUniqueId(), 600); send(s, "&aUkazuju podlahu 30 s (zelené částice)."); } }
                    default -> { return false; }
                }
            }
            case "start" -> {
                Arena ar = need(s, a); if (ar == null) return true;
                Game g = games.get(ar.id);
                if (g == null) { send(s, "&cNikdo nečeká. Hráči: &f/spleef join " + ar.id); return true; }
                startGame(s, g);
            }
            case "stop" -> {
                Arena ar = need(s, a); if (ar == null) return true;
                Game g = games.get(ar.id);
                if (g == null) { send(s, "&7Nic neběží."); return true; }
                stopGame(g, "&cHru ukončil admin."); send(s, "&aZastaveno a obnoveno.");
            }
            case "reset" -> {
                Arena ar = need(s, a); if (ar == null) return true;
                Game g = games.get(ar.id);
                if (g != null && g.state != State.WAITING) { send(s, "&cBěhem hry ne (použij stop)."); return true; }
                send(s, "&aObnoveno &f" + ar.restore() + " &abloků.");
            }
            case "info" -> {
                Arena ar = need(s, a); if (ar == null) return true;
                send(s, "&fAréna &b" + ar.id + "&f: svět &7" + ar.world + "&f, podlaha &7" + ar.floor.size() + " bloků (Y " + ar.minFloorY() + "–" + ar.maxFloorY() + ")"
                        + "&f, lobby " + (ar.lobby == null ? "&cchybí" : "&aok") + "&f, spawnů &7" + ar.spawns.size() + "&f, vypadává se pod Y &7"
                        + (int) Math.floor(ar.deathLine(getConfig().getInt("death-depth", 2))));
            }
            case "reload" -> { reloadConfig(); send(s, "&aConfig načten."); }
            default -> { return false; }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String al, String[] a) {
        List<String> out = new ArrayList<>();
        boolean admin = s.hasPermission("wylspleef.admin");
        if (a.length == 1) {
            out.addAll(List.of("join", "leave", "list"));
            if (admin) out.addAll(List.of("create", "delete", "setlobby", "floor", "addspawn", "clearspawns", "setdeathy", "start", "stop", "reset", "info", "reload"));
        } else if (a.length == 2) {
            if (a[0].equalsIgnoreCase("floor") && admin) out.addAll(List.of("circle", "add", "remove", "clear", "show"));
            else if (!a[0].equalsIgnoreCase("create")) out.addAll(arenas.keySet());
        } else if (a.length == 3 && a[0].equalsIgnoreCase("floor")) out.addAll(arenas.keySet());
        else if (a.length == 4 && a[0].equalsIgnoreCase("floor") && a[1].equalsIgnoreCase("circle")) out.addAll(List.of("10", "15", "20"));
        else if (a.length == 5 && a[0].equalsIgnoreCase("floor") && a[1].equalsIgnoreCase("circle")) out.add("postavit");
        else if (a.length == 6 && a[0].equalsIgnoreCase("floor") && a[1].equalsIgnoreCase("circle"))
            out.addAll(List.of("snow_block", "white_wool", "light_blue_wool", "white_concrete", "packed_ice", "ice", "clay", "sand", "red_wool", "tnt"));
        String last = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.startsWith(last));
        return out;
    }
}
