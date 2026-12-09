package cz.wylvarion.elytra;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.io.File;
import java.util.*;

/**
 * WylElytra – elytra závody kruhy.
 * Kruhy jsou postavené ručně; admin se postaví doprostřed kruhu a dá /er ring add <trať> –
 * plugin si sám najde rovinu kruhu, střed a poloměr. Hráč musí kruhy proletět v pořadí,
 * za každý proletěný kruh dostane bod, minutý kruh se nepočítá. Další kruh ukazuje actionbar
 * (číslo, vzdálenost, šipka) a částice, průběh je ve scoreboardu.
 */
public final class WylElytra extends JavaPlugin implements Listener, TabCompleter {

    final Map<String, Track> tracks = new LinkedHashMap<>();
    final Map<UUID, Race> races = new HashMap<>();
    private final Set<UUID> showAll = new HashSet<>();
    /** tratě, kde právě běží závod (po /er go) */
    private final Set<String> running = new HashSet<>();
    /** výsledky aktuální jízdy na trati + kdo v ní jel */
    private final Map<String, List<Track.Result>> heatResults = new HashMap<>();
    private final Map<String, Set<UUID>> heatPlayers = new HashMap<>();
    private Board board;
    private NamespacedKey tagKey;
    private long tick;

    // ---------------------------------------------------------------- závod jednoho hráče
    static final class Race {
        final Track track;
        int next = 0, points = 0, missed = 0;
        int countdown = -1;          // ticků do startu, -1 = čeká na admina
        long startMs = 0;            // 0 = ještě odpočet
        Vector last;
        int groundTicks = 0;
        ItemStack savedChest; boolean swappedChest;
        boolean internalTp;
        Race(Track t) { this.track = t; }
        long elapsed() { return startMs == 0 ? 0 : System.currentTimeMillis() - startMs; }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        tagKey = new NamespacedKey(this, "race_item");
        board = new Board(this);
        loadTracks();
        getServer().getPluginManager().registerEvents(this, this);
        var cmd = getCommand("elytrarun");
        if (cmd != null) { cmd.setExecutor(this); cmd.setTabCompleter(this); }
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            try { new Papi(this).register(); } catch (Throwable t) { getLogger().warning("PlaceholderAPI: " + t); }
        }
        getServer().getScheduler().runTaskTimer(this, this::tickAll, 1L, 1L);
        getLogger().info("WylElytra zapnut – tratí: " + tracks.size());
    }

    @Override
    public void onDisable() {
        for (UUID u : new ArrayList<>(races.keySet())) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) endRace(p, "Server se vypíná – závod zrušen.", false);
        }
        saveTracks();
    }

    // ---------------------------------------------------------------- data
    private File tracksFile() { return new File(getDataFolder(), "tracks.yml"); }

    void loadTracks() {
        tracks.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(tracksFile());
        ConfigurationSection s = y.getConfigurationSection("tracks");
        if (s != null) for (String id : s.getKeys(false)) tracks.put(id.toLowerCase(Locale.ROOT), Track.load(id.toLowerCase(Locale.ROOT), s.getConfigurationSection(id)));
    }

    void saveTracks() {
        YamlConfiguration y = new YamlConfiguration();
        for (Track t : tracks.values()) t.save(y.createSection("tracks." + t.id));
        try { y.save(tracksFile()); } catch (Exception e) { getLogger().severe("Nejde uložit tracks.yml: " + e); }
    }

    // ---------------------------------------------------------------- zprávy
    String msg(String key, String def) { return getConfig().getString("messages." + key, def); }
    void send(CommandSender s, String text) { s.sendMessage(Text.c(getConfig().getString("messages.prefix", "&b&lELYTRA &8» &7") + text)); }

    // ---------------------------------------------------------------- placeholdery (PAPI i Bukkit scoreboard)
    String placeholder(Player p, String id) {
        Race r = p == null ? null : races.get(p.getUniqueId());
        String low = id.toLowerCase(Locale.ROOT);
        if (low.startsWith("top_")) {               // top_<trať>_<n>_name|time|points
            String[] a = low.split("_");
            if (a.length >= 4) {
                String field = a[a.length - 1];
                int n; try { n = Integer.parseInt(a[a.length - 2]); } catch (Exception e) { return ""; }
                String tid = String.join("_", Arrays.copyOfRange(a, 1, a.length - 2));
                Track t = tracks.get(tid);
                if (t == null) return "";
                List<Track.Result> top = t.top(n);
                if (top.size() < n) return field.equals("name") ? "---" : "";
                Track.Result res = top.get(n - 1);
                return switch (field) {
                    case "name" -> res.name;
                    case "time" -> Text.time(res.millis);
                    case "points" -> res.points + "/" + t.rings.size();
                    default -> "";
                };
            }
            return "";
        }
        if (r == null) return switch (low) { case "racing" -> "no"; default -> ""; };
        Track t = r.track;
        return switch (low) {
            case "racing" -> "yes";
            case "track" -> t.displayName;
            case "time" -> Text.time(r.elapsed());
            case "points" -> String.valueOf(r.points);
            case "total" -> String.valueOf(t.rings.size());
            case "missed" -> String.valueOf(r.missed);
            case "next" -> r.next < t.rings.size() ? (r.next + 1) + "/" + t.rings.size() : "cíl";
            case "nextdist" -> r.next < t.rings.size() ? String.valueOf((int) Math.round(p.getLocation().toVector().distance(t.rings.get(r.next).center))) : "0";
            case "best" -> {
                Track.Result b = t.best.get(p.getUniqueId());
                yield b == null ? "—" : b.points + "/" + t.rings.size() + " · " + Text.time(b.millis);
            }
            default -> "";
        };
    }

    String placeholders(Player p, String line) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (true) {
            int a = line.indexOf("%wylelytra_", i);
            if (a < 0) { out.append(line.substring(i)); break; }
            int b = line.indexOf('%', a + 11);
            if (b < 0) { out.append(line.substring(i)); break; }
            out.append(line, i, a).append(placeholder(p, line.substring(a + 11, b)));
            i = b + 1;
        }
        return out.toString();
    }

    // ---------------------------------------------------------------- start / konec závodu
    void startRace(Player p, Track t) {
        if (races.containsKey(p.getUniqueId())) { send(p, "&cUž jsi přihlášený do závodu. &7/er leave"); return; }
        if (running.contains(t.id)) { send(p, "&cNa trati &f" + t.displayName + " &cprávě běží závod – počkej na další."); return; }
        if (!t.enabled) { send(p, "&cTahle trať je teď zavřená."); return; }
        if (t.start == null || t.world() == null || t.rings.isEmpty()) { send(p, "&cTrať ještě není připravená (chybí start nebo kruhy)."); return; }
        boolean provide = getConfig().getBoolean("provide-elytra", true);
        ItemStack chest = p.getInventory().getChestplate();
        boolean hasElytra = chest != null && chest.getType() == Material.ELYTRA;
        if (!hasElytra && !provide) { send(p, "&cNa závod potřebuješ mít nasazenou elytru."); return; }

        Race r = new Race(t);
        if (!hasElytra) {
            r.savedChest = chest == null ? null : chest.clone();
            r.swappedChest = true;
            ItemStack e = tagged(new ItemStack(Material.ELYTRA), "&b&lZávodní elytra");
            ItemMeta m = e.getItemMeta(); m.setUnbreakable(true); e.setItemMeta(m);
            p.getInventory().setChestplate(e);
        }
        int rockets = getConfig().getInt("rockets", 0);
        if (rockets > 0) {
            ItemStack fw = tagged(new ItemStack(Material.FIREWORK_ROCKET, Math.min(64, rockets)), "&e&lZávodní raketa");
            Map<Integer, ItemStack> left = p.getInventory().addItem(fw);
            if (!left.isEmpty()) send(p, "&eNemáš místo v inventáři na rakety.");
        }
        r.countdown = -1;
        races.put(p.getUniqueId(), r);
        r.internalTp = true;
        p.teleport(t.start);
        r.internalTp = false;
        r.last = p.getLocation().toVector();
        p.setGliding(false);
        board.show(p);
        send(p, "&fPřihlášen na trať &b" + t.displayName + "&f – &e" + t.rings.size() + " kruhů&f. Proleť je v pořadí, minutý kruh se nepočítá!");
        send(p, "&7Čekej na start – závod spustí admin. &8(/er leave = odejít)");
        for (Player o : Bukkit.getOnlinePlayers()) if (o.hasPermission("wylelytra.admin") && o != p)
            o.sendMessage(Text.c(getConfig().getString("messages.prefix", "&b&lELYTRA &8» &7") + "&f" + p.getName() + " &7se přihlásil na &b" + t.id + " &8(" + waiting(t).size() + " čeká)"));
    }

    void endRace(Player p, String reason, boolean record) {
        Race r = races.remove(p.getUniqueId());
        if (r == null) return;
        board.hide(p);
        cleanup(p, r);
        Track t = r.track;
        long ms = r.elapsed();
        boolean finished = r.next >= t.rings.size() && r.points > 0;
        if (reason != null) send(p, reason);
        if (r.startMs > 0 && heatPlayers.containsKey(t.id)) {
            heatResults.computeIfAbsent(t.id, k -> new ArrayList<>()).add(new Track.Result(p.getUniqueId(), p.getName(), r.points, record ? ms : Long.MAX_VALUE / 4, finished, System.currentTimeMillis()));
        }
        getServer().getScheduler().runTask(this, () -> checkHeatEnd(t));
        if (record && r.startMs > 0) {
            p.sendMessage(Text.c("&8&m                                        "));
            p.sendMessage(Text.c(" &b&l" + t.displayName + " &7– " + (finished ? "&a&lCÍL" : "&e&lNEDOKONČENO")));
            p.sendMessage(Text.c(" &7Body: &a" + r.points + "&7/&a" + t.rings.size() + "   &7Minuto: &c" + r.missed + "   &7Čas: &e" + Text.time(ms)));
            Track.Result res = new Track.Result(p.getUniqueId(), p.getName(), r.points, ms, finished, System.currentTimeMillis());
            Track.Result old = t.best.get(p.getUniqueId());
            if (r.points > 0 && (old == null || res.compareTo(old) < 0)) {
                Track.Result prevFirst = t.top(1).isEmpty() ? null : t.top(1).get(0);
                t.best.put(p.getUniqueId(), res);
                saveTracks();
                p.sendMessage(Text.c(" &6&l★ Nový osobní rekord!"));
                if (prevFirst == null || res.compareTo(prevFirst) < 0) {
                    Bukkit.broadcast(Text.c(getConfig().getString("messages.prefix", "&b&lELYTRA &8» &7") + "&e" + p.getName()
                            + " &fje nový &6&lrekordman &ftrati &b" + t.displayName + "&f: &a" + r.points + "/" + t.rings.size() + " &7· &e" + Text.time(ms)));
                }
            }
            int pos = 1;
            for (Track.Result x : t.top(1000)) { if (x.uuid.equals(p.getUniqueId())) break; pos++; }
            if (t.best.containsKey(p.getUniqueId())) p.sendMessage(Text.c(" &7Tvoje pozice v žebříčku: &f#" + pos));
            p.sendMessage(Text.c("&8&m                                        "));
            p.playSound(p.getLocation(), finished ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 1f);
        }
    }

    List<Player> waiting(Track t) {
        List<Player> l = new ArrayList<>();
        for (Map.Entry<UUID, Race> e : races.entrySet())
            if (e.getValue().track == t && e.getValue().startMs == 0 && e.getValue().countdown < 0) { Player p = Bukkit.getPlayer(e.getKey()); if (p != null) l.add(p); }
        return l;
    }

    /** admin: odstartuje všechny čekající na trati */
    void go(CommandSender s, Track t) {
        if (running.contains(t.id)) { send(s, "&cNa trati už závod běží."); return; }
        List<Player> ws = waiting(t);
        if (ws.isEmpty()) { send(s, "&cNa trati nikdo nečeká. Hráči se přihlásí přes &f/er join " + t.id); return; }
        running.add(t.id);
        heatResults.put(t.id, new ArrayList<>());
        Set<UUID> hp = new HashSet<>();
        int cd = Math.max(1, getConfig().getInt("countdown-seconds", 3)) * 20;
        for (Player p : ws) { races.get(p.getUniqueId()).countdown = cd; hp.add(p.getUniqueId()); }
        heatPlayers.put(t.id, hp);
        send(s, "&aStartuju závod na &f" + t.displayName + " &a– " + ws.size() + " hráčů.");
    }

    /** když dojel poslední hráč jízdy, pošle všem účastníkům pořadí */
    private void checkHeatEnd(Track t) {
        if (!running.contains(t.id)) return;
        for (Race r : races.values()) if (r.track == t) return;
        running.remove(t.id);
        Set<UUID> hp = heatPlayers.remove(t.id);
        List<Track.Result> res = heatResults.remove(t.id);
        if (hp == null || res == null || res.isEmpty()) return;
        Collections.sort(res);
        List<net.kyori.adventure.text.Component> lines = new ArrayList<>();
        lines.add(Text.c("&8&m                                        "));
        lines.add(Text.c(" &b&lVÝSLEDKY &7– &f" + t.displayName));
        int i = 1;
        for (Track.Result r : res) {
            String medal = i == 1 ? "&6&l1." : i == 2 ? "&7&l2." : i == 3 ? "&c&l3." : "&8" + i + ".";
            lines.add(Text.c(" " + medal + " &f" + r.name + " &7– &a" + r.points + "/" + t.rings.size()
                    + (r.millis >= Long.MAX_VALUE / 8 ? " &8(odešel)" : " &7· &e" + Text.time(r.millis)) + (r.finished ? "" : " &8(nedokončeno)")));
            i++;
        }
        lines.add(Text.c("&8&m                                        "));
        Set<UUID> to = new HashSet<>(hp);
        for (Player o : Bukkit.getOnlinePlayers()) if (o.hasPermission("wylelytra.admin")) to.add(o.getUniqueId());
        for (UUID u : to) { Player o = Bukkit.getPlayer(u); if (o != null) lines.forEach(o::sendMessage); }
    }

    /** admin: zruší vše na trati bez zápisu výsledků */
    void cancel(CommandSender s, Track t) {
        int n = 0;
        for (UUID u : new ArrayList<>(races.keySet())) {
            Race r = races.get(u); Player p = Bukkit.getPlayer(u);
            if (r != null && r.track == t && p != null) { heatPlayers.getOrDefault(t.id, new HashSet<>()).remove(u); endRace(p, "&cZávod zrušil admin.", false); n++; }
        }
        running.remove(t.id); heatPlayers.remove(t.id); heatResults.remove(t.id);
        send(s, "&eZrušeno – " + n + " hráčů.");
    }

    private ItemStack tagged(ItemStack it, String name) {
        ItemMeta m = it.getItemMeta();
        m.displayName(Text.c(name).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
        m.getPersistentDataContainer().set(tagKey, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(m);
        return it;
    }

    private boolean isTagged(ItemStack it) {
        return it != null && it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(tagKey, PersistentDataType.BYTE);
    }

    /** vrátí původní chestplate a odebere závodní věci */
    private void cleanup(Player p, Race r) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) if (isTagged(inv.getItem(i))) inv.setItem(i, null);
        if (isTagged(inv.getChestplate())) inv.setChestplate(null);
        if (r.swappedChest) {
            if (inv.getChestplate() == null) inv.setChestplate(r.savedChest);
            else if (r.savedChest != null) for (ItemStack left : inv.addItem(r.savedChest).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
            r.swappedChest = false;
        }
        if (isTagged(p.getItemOnCursor())) p.setItemOnCursor(null);
    }

    // ---------------------------------------------------------------- tick
    private void tickAll() {
        tick++;
        for (UUID u : new ArrayList<>(races.keySet())) {
            Player p = Bukkit.getPlayer(u);
            Race r = races.get(u);
            if (p == null || r == null) { races.remove(u); continue; }
            Track t = r.track;
            if (r.startMs == 0 && r.countdown < 0) {                // čeká na admina
                if (tick % 20 == 0) p.sendActionBar(Text.c("&e⏳ Čekáme na start od admina… &7(" + waiting(t).size() + " přihlášených) &8· /er leave"));
                continue;
            }
            if (r.startMs == 0) {                                   // odpočet
                if (r.countdown % 20 == 0) {
                    int s = r.countdown / 20;
                    p.showTitle(net.kyori.adventure.title.Title.title(Text.c("&e&l" + s), Text.c("&7Připrav se…"),
                            net.kyori.adventure.title.Title.Times.times(java.time.Duration.ZERO, java.time.Duration.ofMillis(900), java.time.Duration.ofMillis(100))));
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
                }
                if (--r.countdown <= 0) {
                    r.startMs = System.currentTimeMillis();
                    r.last = p.getLocation().toVector().add(new Vector(0, 0.9, 0));
                    p.showTitle(net.kyori.adventure.title.Title.title(Text.c("&a&lLEŤ!"), Text.c("&7Další kruh: &b1"),
                            net.kyori.adventure.title.Title.Times.times(java.time.Duration.ZERO, java.time.Duration.ofMillis(900), java.time.Duration.ofMillis(300))));
                    p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 1f, 1.2f);
                }
                continue;
            }
            long max = getConfig().getLong("max-seconds", 300) * 1000L;
            if (r.elapsed() > max) { endRace(p, "&cČas vypršel.", true); continue; }
            // přistání = konec
            boolean ground = (p.isOnGround() || p.isInWater() || p.isInLava()) && !p.isGliding();
            r.groundTicks = ground ? r.groundTicks + 1 : 0;
            if (r.groundTicks > getConfig().getInt("landing-ticks", 30) && r.elapsed() > 2000) { endRace(p, "&eDosedl jsi na zem – závod skončil.", true); continue; }
            if (p.getWorld() != t.world()) { endRace(p, "&cOdešel jsi z trati.", true); continue; }
            if (tick % 2 == 0) actionbar(p, r);
            if (tick % 4 == 0) particles(p, r);
            if (tick % 10 == 0) board.update(p);
        }
        if (tick % 10 == 0) for (UUID u : showAll) {
            Player p = Bukkit.getPlayer(u);
            if (p == null) continue;
            for (Track t : tracks.values()) {
                if (t.world() != p.getWorld()) continue;
                for (int i = 0; i < t.rings.size(); i++) {
                    Ring ring = t.rings.get(i);
                    if (ring.center.distanceSquared(p.getLocation().toVector()) > 160 * 160) continue;
                    drawRing(p, ring, i == 0 ? Color.LIME : Color.AQUA, 1.0f, 28);
                }
                if (t.start != null) p.spawnParticle(Particle.HAPPY_VILLAGER, t.start, 6, 0.3, 0.3, 0.3, 0);
            }
        }
    }

    private static final String[] ARROWS = {"⬆", "⬈", "➡", "⬊", "⬇", "⬋", "⬅", "⬉"};

    private void actionbar(Player p, Race r) {
        Track t = r.track;
        if (r.next >= t.rings.size()) return;
        Ring ring = t.rings.get(r.next);
        Location l = p.getLocation();
        Vector to = ring.center.clone().subtract(l.toVector());
        double dist = to.length();
        double yawTo = Math.toDegrees(Math.atan2(-to.getX(), to.getZ()));
        double rel = ((yawTo - l.getYaw()) % 360 + 540) % 360 - 180;
        String arrow = ARROWS[(int) Math.round(((rel + 360) % 360) / 45.0) % 8];
        String vert = to.getY() > 4 ? " &a▲" : to.getY() < -4 ? " &c▼" : "";
        p.sendActionBar(Text.c("&b➜ Kruh &f&l" + (r.next + 1) + "&7/" + t.rings.size() + "  &e" + arrow + vert + " &f" + (int) dist + " m"
                + "   &a✦ " + r.points + "   &7⏱ &f" + Text.time(r.elapsed())));
    }

    private void particles(Player p, Race r) {
        Track t = r.track;
        if (r.next < t.rings.size()) drawRing(p, t.rings.get(r.next), Color.LIME, 1.4f, 40);
        if (r.next + 1 < t.rings.size()) drawRing(p, t.rings.get(r.next + 1), Color.YELLOW, 0.9f, 24);
    }

    private void drawRing(Player p, Ring ring, Color c, float size, int points) {
        Vector n = ring.normal;
        Vector u = Math.abs(n.getY()) < 0.9 ? new Vector(0, 1, 0).crossProduct(n).normalize() : new Vector(1, 0, 0).crossProduct(n).normalize();
        Vector v = n.clone().crossProduct(u).normalize();
        Particle.DustOptions d = new Particle.DustOptions(c, size);
        World w = p.getWorld();
        double rad = Math.max(0.5, ring.radius - 0.3);
        for (int i = 0; i < points; i++) {
            double a = 2 * Math.PI * i / points;
            Vector pt = ring.center.clone().add(u.clone().multiply(Math.cos(a) * rad)).add(v.clone().multiply(Math.sin(a) * rad));
            p.spawnParticle(Particle.DUST, new Location(w, pt.getX(), pt.getY(), pt.getZ()), 1, 0, 0, 0, 0, d);
        }
    }

    // ---------------------------------------------------------------- průlety
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Race r = races.get(e.getPlayer().getUniqueId());
        if (r == null) return;
        Player p = e.getPlayer();
        if (r.startMs == 0) {                                      // během odpočtu stát na místě
            Location f = e.getFrom(), to = e.getTo();
            if (f.getX() != to.getX() || f.getY() != to.getY() || f.getZ() != to.getZ()) {
                Location back = f.clone(); back.setYaw(to.getYaw()); back.setPitch(to.getPitch());
                e.setTo(back);
            }
            return;
        }
        Vector b = e.getTo().toVector().add(new Vector(0, 0.9, 0));   // střed těla
        Vector a = r.last != null ? r.last : e.getFrom().toVector().add(new Vector(0, 0.9, 0));
        r.last = b;
        Track t = r.track;
        double margin = getConfig().getDouble("ring-margin", 0.6);
        int look = getConfig().getInt("skip-lookahead", 3);
        for (int j = r.next; j < Math.min(t.rings.size(), r.next + 1 + look); j++) {
            if (!t.rings.get(j).crossed(a, b, margin)) continue;
            int skipped = j - r.next;
            r.missed += skipped;
            r.points++;
            r.next = j + 1;
            if (skipped > 0) {
                p.sendMessage(Text.c(getConfig().getString("messages.prefix", "&b&lELYTRA &8» &7") + "&cMinul jsi " + (skipped == 1 ? "kruh" : skipped + " kruhy") + " – bez bodu."));
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.6f);
            }
            float pitch = 0.6f + 1.4f * Math.min(1f, (float) r.next / Math.max(1, t.rings.size()));
            p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, pitch);
            if (r.next >= t.rings.size()) { endRace(p, null, true); }
            else board.update(p);
            break;
        }
    }

    // ---------------------------------------------------------------- ochrana / konec
    @EventHandler public void onQuit(PlayerQuitEvent e) { if (races.containsKey(e.getPlayer().getUniqueId())) endRace(e.getPlayer(), null, false); }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        Race r = races.remove(p.getUniqueId());
        if (r == null) return;
        board.hide(p);
        e.getDrops().removeIf(this::isTagged);
        if (r.swappedChest) {
            if (e.getKeepInventory()) {
                p.getInventory().setChestplate(r.savedChest);
            } else if (r.savedChest != null) e.getDrops().add(r.savedChest);
            r.swappedChest = false;
        }
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) if (isTagged(inv.getItem(i))) inv.setItem(i, null);
        send(p, "&cZávod skončil – zemřel jsi.");
    }

    @EventHandler(ignoreCancelled = true)
    public void onTp(PlayerTeleportEvent e) {
        Race r = races.get(e.getPlayer().getUniqueId());
        if (r == null || r.internalTp) return;
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL) { e.setCancelled(true); return; }
        endRace(e.getPlayer(), "&cTeleportoval ses – závod skončil.", true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) { if (isTagged(e.getItemDrop().getItemStack())) e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (isTagged(e.getCurrentItem()) || isTagged(e.getCursor())) {
            if (e.getWhoClicked() instanceof Player p && races.containsKey(p.getUniqueId())) {
                // rakety v hotbaru přesouvat smí, jen ne z inventáře ven
                if (e.getClickedInventory() == p.getInventory() && e.getSlotType() != org.bukkit.event.inventory.InventoryType.SlotType.ARMOR) return;
            }
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCmd(PlayerCommandPreprocessEvent e) {
        if (!races.containsKey(e.getPlayer().getUniqueId())) return;
        String c = e.getMessage().toLowerCase(Locale.ROOT).split(" ")[0];
        if (c.equals("/er") || c.equals("/elytrarun") || c.equals("/elytra") || c.equals("/zavod")) return;
        if (e.getPlayer().hasPermission("wylelytra.admin")) return;
        e.setCancelled(true);
        send(e.getPlayer(), "&cBěhem závodu nejde používat příkazy. &7/er leave = ukončit");
    }

    // ---------------------------------------------------------------- automatické zaměření kruhu
    /** Najde kruh kolem bodu: zkusí 3 roviny (X, Y, Z), v každé pošle paprsky a vezme tu, kde jich nejvíc narazí. */
    Ring detectRing(Location at, double maxR) {
        World w = at.getWorld();
        Vector o = at.toVector();
        Vector[] normals = {new Vector(1, 0, 0), new Vector(0, 1, 0), new Vector(0, 0, 1)};
        Ring bestRing = null; int bestHits = 0; double bestSpread = 1e9;
        int rays = 32;
        for (Vector n : normals) {
            Vector u = Math.abs(n.getY()) < 0.9 ? new Vector(0, 1, 0).crossProduct(n).normalize() : new Vector(1, 0, 0);
            Vector v = n.clone().crossProduct(u).normalize();
            List<Vector> hits = new ArrayList<>();
            for (int i = 0; i < rays; i++) {
                double a = 2 * Math.PI * i / rays;
                Vector dir = u.clone().multiply(Math.cos(a)).add(v.clone().multiply(Math.sin(a))).normalize();
                RayTraceResult res = w.rayTraceBlocks(at, dir, maxR, FluidCollisionMode.NEVER, true);
                if (res != null && res.getHitBlock() != null) hits.add(res.getHitPosition());
            }
            if (hits.size() < rays * 0.6) continue;
            Vector c = new Vector();
            for (Vector h : hits) c.add(h);
            c.multiply(1.0 / hits.size());
            // střed jen v rovině kruhu – posun podél normály necháme podle hráče
            double off = c.clone().subtract(o).dot(n);
            c.subtract(n.clone().multiply(off));
            double sum = 0, sq = 0;
            for (Vector h : hits) { Vector d = h.clone().subtract(c); d.subtract(n.clone().multiply(d.dot(n))); double dd = d.length(); sum += dd; sq += dd * dd; }
            double mean = sum / hits.size();
            double spread = Math.sqrt(Math.max(0, sq / hits.size() - mean * mean));
            if (hits.size() > bestHits || (hits.size() == bestHits && spread < bestSpread)) {
                bestHits = hits.size(); bestSpread = spread;
                bestRing = new Ring(c, n, Math.max(1.0, mean - 0.2));
            }
        }
        return bestRing;
    }

    // ---------------------------------------------------------------- příkazy
    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String sub = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
        Player p = s instanceof Player pl ? pl : null;
        boolean admin = s.hasPermission("wylelytra.admin");
        switch (sub) {
            case "join", "start" -> {
                if (p == null) return true;
                if (a.length < 2) { send(s, "&7Použití: &f/er join <trať>  &8(/er list)"); return true; }
                Track t = tracks.get(a[1].toLowerCase(Locale.ROOT));
                if (t == null) { send(s, "&cTrať neexistuje. &7/er list"); return true; }
                startRace(p, t);
            }
            case "leave", "stop" -> {
                if (p == null) return true;
                if (!races.containsKey(p.getUniqueId())) { send(s, "&7Nezávodíš."); return true; }
                endRace(p, "&eZávod ukončen.", true);
            }
            case "list" -> {
                if (tracks.isEmpty()) { send(s, "&7Zatím žádné tratě."); return true; }
                send(s, "&fTratě:");
                for (Track t : tracks.values())
                    s.sendMessage(Text.c("  &b" + t.id + " &7– " + t.displayName + " &8(" + t.rings.size() + " kruhů" + (t.enabled ? "" : ", &czavřená&8") + ")"));
            }
            case "top" -> {
                if (a.length < 2) { send(s, "&7Použití: &f/er top <trať>"); return true; }
                Track t = tracks.get(a[1].toLowerCase(Locale.ROOT));
                if (t == null) { send(s, "&cTrať neexistuje."); return true; }
                List<Track.Result> top = t.top(10);
                send(s, "&fŽebříček &b" + t.displayName + "&f:");
                if (top.isEmpty()) s.sendMessage(Text.c("  &7Zatím nikdo."));
                int i = 1;
                for (Track.Result r : top)
                    s.sendMessage(Text.c("  &e#" + (i++) + " &f" + r.name + " &7– &a" + r.points + "/" + t.rings.size() + " &7· &e" + Text.time(r.millis) + (r.finished ? "" : " &8(nedokončeno)")));
            }
            default -> {
                if (!admin || !adminCommand(s, p, sub, a)) help(s, admin);
            }
        }
        return true;
    }

    private void help(CommandSender s, boolean admin) {
        send(s, "&fElytra závody:");
        s.sendMessage(Text.c("  &b/er join <trať> &7– přihlásit se, závod odstartuje admin"));
        s.sendMessage(Text.c("  &b/er leave &7– ukončit závod"));
        s.sendMessage(Text.c("  &b/er top <trať> &7– žebříček"));
        s.sendMessage(Text.c("  &b/er list &7– seznam tratí"));
        if (!admin) return;
        s.sendMessage(Text.c("&6Admin:"));
        s.sendMessage(Text.c("  &e/er go <trať> &7– odstartovat všechny přihlášené &7· &e/er players <trať> &7· &e/er cancel <trať>"));
        s.sendMessage(Text.c("  &e/er create <trať> [název…] &7· &e/er delete <trať> &7· &e/er rename <trať> <název…>"));
        s.sendMessage(Text.c("  &e/er setstart <trať> &7– start = kde stojíš (i směr pohledu)"));
        s.sendMessage(Text.c("  &e/er ring add <trať> [poloměr] &7– postav se doprostřed kruhu; bez poloměru se kruh najde sám"));
        s.sendMessage(Text.c("  &e/er ring insert <trať> <číslo> [poloměr] &7· &e/er ring set <trať> <číslo> [poloměr]"));
        s.sendMessage(Text.c("  &e/er ring remove <trať> <číslo> &7· &e/er ring list <trať> &7· &e/er ring tp <trať> <číslo>"));
        s.sendMessage(Text.c("  &e/er show &7– ukazovat všechny kruhy částicemi &7· &e/er toggle <trať> &7– otevřít/zavřít"));
        s.sendMessage(Text.c("  &e/er resettop <trať> &7· &e/er reload"));
    }

    private Ring ringHere(Player p, String radiusArg) {
        if (radiusArg != null) {
            double r;
            try { r = Double.parseDouble(radiusArg); } catch (Exception e) { send(p, "&cPoloměr musí být číslo."); return null; }
            Vector dir = p.getLocation().getDirection();
            return new Ring(p.getLocation().toVector().add(new Vector(0, 0.9, 0)), dir, r);
        }
        Ring r = detectRing(p.getEyeLocation(), getConfig().getDouble("detect-max-radius", 20));
        if (r == null) {
            send(p, "&cKolem tebe jsem nenašel kruh. Postav se doprostřed kruhu, nebo zadej poloměr: &f/er ring add <trať> <poloměr> &7(kruh pak bude kolmo na směr, kam koukáš)");
        }
        return r;
    }

    private boolean adminCommand(CommandSender s, Player p, String sub, String[] a) {
        switch (sub) {
            case "create" -> {
                if (p == null || a.length < 2) return false;
                String id = a[1].toLowerCase(Locale.ROOT);
                if (!id.matches("[a-z0-9_-]{1,32}")) { send(s, "&cID trati: jen malá písmena, čísla, _ a -."); return true; }
                if (tracks.containsKey(id)) { send(s, "&cTrať už existuje."); return true; }
                Track t = new Track(id);
                t.displayName = a.length > 2 ? String.join(" ", Arrays.copyOfRange(a, 2, a.length)) : id;
                t.world = p.getWorld().getName();
                tracks.put(id, t); saveTracks();
                send(s, "&aTrať &f" + id + " &avytvořena ve světě &f" + t.world + "&a. Teď &f/er setstart " + id + " &aa &f/er ring add " + id);
            }
            case "delete" -> {
                if (a.length < 2) return false;
                if (tracks.remove(a[1].toLowerCase(Locale.ROOT)) == null) { send(s, "&cTrať neexistuje."); return true; }
                saveTracks(); send(s, "&aTrať smazána.");
            }
            case "rename" -> {
                if (a.length < 3) return false;
                Track t = tracks.get(a[1].toLowerCase(Locale.ROOT));
                if (t == null) { send(s, "&cTrať neexistuje."); return true; }
                t.displayName = String.join(" ", Arrays.copyOfRange(a, 2, a.length)); saveTracks();
                send(s, "&aNázev změněn na &f" + t.displayName);
            }
            case "setstart" -> {
                if (p == null || a.length < 2) return false;
                Track t = tracks.get(a[1].toLowerCase(Locale.ROOT));
                if (t == null) { send(s, "&cTrať neexistuje."); return true; }
                t.start = p.getLocation().clone(); t.world = p.getWorld().getName(); saveTracks();
                send(s, "&aStart nastaven.");
            }
            case "go", "spustit" -> {
                if (a.length < 2) return false;
                Track t = tracks.get(a[1].toLowerCase(Locale.ROOT));
                if (t == null) { send(s, "&cTrať neexistuje."); return true; }
                go(s, t);
            }
            case "cancel", "zrusit" -> {
                if (a.length < 2) return false;
                Track t = tracks.get(a[1].toLowerCase(Locale.ROOT));
                if (t == null) { send(s, "&cTrať neexistuje."); return true; }
                cancel(s, t);
            }
            case "players", "hraci" -> {
                if (a.length < 2) return false;
                Track t = tracks.get(a[1].toLowerCase(Locale.ROOT));
                if (t == null) { send(s, "&cTrať neexistuje."); return true; }
                List<String> w = new ArrayList<>(), f = new ArrayList<>();
                for (Map.Entry<UUID, Race> e : races.entrySet()) {
                    if (e.getValue().track != t) continue;
                    Player o = Bukkit.getPlayer(e.getKey());
                    if (o == null) continue;
                    if (e.getValue().startMs == 0 && e.getValue().countdown < 0) w.add(o.getName()); else f.add(o.getName());
                }
                send(s, "&fČeká (" + w.size() + "): &e" + String.join(", ", w));
                send(s, "&fLetí (" + f.size() + "): &a" + String.join(", ", f));
            }
            case "toggle" -> {
                if (a.length < 2) return false;
                Track t = tracks.get(a[1].toLowerCase(Locale.ROOT));
                if (t == null) { send(s, "&cTrať neexistuje."); return true; }
                t.enabled = !t.enabled; saveTracks();
                send(s, "&fTrať je teď " + (t.enabled ? "&aotevřená" : "&czavřená") + "&f.");
            }
            case "resettop" -> {
                if (a.length < 2) return false;
                Track t = tracks.get(a[1].toLowerCase(Locale.ROOT));
                if (t == null) { send(s, "&cTrať neexistuje."); return true; }
                t.best.clear(); saveTracks(); send(s, "&aŽebříček vymazán.");
            }
            case "show" -> {
                if (p == null) return true;
                if (!showAll.add(p.getUniqueId())) { showAll.remove(p.getUniqueId()); send(s, "&7Zobrazení kruhů vypnuto."); }
                else send(s, "&aZobrazuju kruhy tratí v tomhle světě &7(&azelený&7 = první). &f/er show &7= vypnout");
            }
            case "reload" -> {
                reloadConfig(); board.reset();
                if (races.isEmpty()) loadTracks();
                send(s, "&aNastavení načteno." + (races.isEmpty() ? "" : " &7(tratě se nenačetly znovu – někdo závodí)"));
            }
            case "ring" -> {
                if (a.length < 3) return false;
                String op = a[1].toLowerCase(Locale.ROOT);
                Track t = tracks.get(a[2].toLowerCase(Locale.ROOT));
                if (t == null) { send(s, "&cTrať neexistuje."); return true; }
                switch (op) {
                    case "add" -> {
                        if (p == null) return true;
                        if (t.world != null && !t.world.equals(p.getWorld().getName())) { send(s, "&cTrať je ve světě " + t.world + "."); return true; }
                        Ring r = ringHere(p, a.length > 3 ? a[3] : null);
                        if (r == null) return true;
                        t.rings.add(r); saveTracks();
                        send(s, "&aKruh &f#" + t.rings.size() + " &apřidán &7(poloměr " + String.format(Locale.ROOT, "%.1f", r.radius) + ", osa " + axis(r) + ")");
                        drawRing(p, r, Color.LIME, 1.5f, 48);
                    }
                    case "insert", "set" -> {
                        if (p == null || a.length < 4) return false;
                        int i; try { i = Integer.parseInt(a[3]) - 1; } catch (Exception e) { return false; }
                        int max = op.equals("insert") ? t.rings.size() : t.rings.size() - 1;
                        if (i < 0 || i > max) { send(s, "&cŠpatné číslo kruhu."); return true; }
                        Ring r = ringHere(p, a.length > 4 ? a[4] : null);
                        if (r == null) return true;
                        if (op.equals("insert")) t.rings.add(i, r); else t.rings.set(i, r);
                        saveTracks();
                        send(s, "&aKruh &f#" + (i + 1) + (op.equals("insert") ? " &avložen." : " &apřepsán."));
                        drawRing(p, r, Color.LIME, 1.5f, 48);
                    }
                    case "remove" -> {
                        if (a.length < 4) return false;
                        int i; try { i = Integer.parseInt(a[3]) - 1; } catch (Exception e) { return false; }
                        if (i < 0 || i >= t.rings.size()) { send(s, "&cŠpatné číslo kruhu."); return true; }
                        t.rings.remove(i); saveTracks(); send(s, "&aKruh odebrán, zbývá " + t.rings.size() + ".");
                    }
                    case "list" -> {
                        send(s, "&fKruhy trati &b" + t.id + "&f:");
                        for (int i = 0; i < t.rings.size(); i++) {
                            Ring r = t.rings.get(i);
                            s.sendMessage(Text.c(String.format(Locale.ROOT, "  &e#%d &7%.0f %.0f %.0f &8· r=%.1f · %s", i + 1, r.center.getX(), r.center.getY(), r.center.getZ(), r.radius, axis(r))));
                        }
                    }
                    case "tp" -> {
                        if (p == null || a.length < 4) return false;
                        int i; try { i = Integer.parseInt(a[3]) - 1; } catch (Exception e) { return false; }
                        if (i < 0 || i >= t.rings.size() || t.world() == null) { send(s, "&cŠpatné číslo kruhu."); return true; }
                        Vector c = t.rings.get(i).center;
                        p.teleport(new Location(t.world(), c.getX(), c.getY() - 0.9, c.getZ(), p.getLocation().getYaw(), p.getLocation().getPitch()));
                    }
                    default -> { return false; }
                }
            }
            default -> { return false; }
        }
        return true;
    }

    private static String axis(Ring r) {
        Vector n = r.normal;
        double x = Math.abs(n.getX()), y = Math.abs(n.getY()), z = Math.abs(n.getZ());
        if (x > 0.99) return "X"; if (y > 0.99) return "Y"; if (z > 0.99) return "Z";
        return "šikmo";
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String alias, String[] a) {
        boolean admin = s.hasPermission("wylelytra.admin");
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            out.addAll(List.of("join", "leave", "top", "list"));
            if (admin) out.addAll(List.of("go", "cancel", "players", "create", "delete", "rename", "setstart", "ring", "show", "toggle", "resettop", "reload"));
        } else if (a.length == 2) {
            String sub = a[0].toLowerCase(Locale.ROOT);
            if (sub.equals("ring") && admin) out.addAll(List.of("add", "insert", "set", "remove", "list", "tp"));
            else if (!sub.equals("create")) out.addAll(tracks.keySet());
        } else if (a.length == 3 && a[0].equalsIgnoreCase("ring") && admin) out.addAll(tracks.keySet());
        String last = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.startsWith(last));
        return out;
    }
}
