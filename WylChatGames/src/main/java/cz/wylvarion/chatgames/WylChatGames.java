package cz.wylvarion.chatgames;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.text.Normalizer;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * Wylvarion chat hry. Odpovědi se porovnávají tolerantně (velká/malá písmena, háčky, čárky,
 * mezery a interpunkce nevadí) – kromě her na opisování (reaction, random), ty musí sedět přesně.
 */
public final class WylChatGames extends JavaPlugin implements Listener {
    static final MiniMessage MM = MiniMessage.miniMessage();
    static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    static final List<String> GAMES = List.of("unscramble", "unreverse", "reaction", "fillout", "random", "math", "variable", "trivia");
    static final Map<String, String> NAMES = Map.of(
            "unscramble", "Rozluštění", "unreverse", "Pozpátku", "reaction", "Opiš slovo", "fillout", "Doplň písmena",
            "random", "Opiš kód", "math", "Počítání", "variable", "Vyřeš symbol", "trivia", "Kvíz");
    static final Map<String, String> TASKS = Map.of(
            "unscramble", "Rozlušti přeházené slovo:", "unreverse", "Napiš slovo správně (je pozpátku):",
            "reaction", "Opiš přesně tohle slovo:", "fillout", "Doplň chybějící písmena:",
            "random", "Opiš přesně tenhle kód:", "math", "Vypočítej:", "variable", "Kolik je symbol?", "trivia", "Kvíz:");

    private YamlConfiguration words, trivia, points;
    private File wordsF, triviaF, pointsF;
    private BukkitTask timer, timeout;
    private volatile Game current;

    record Game(String type, String shown, String answer, boolean exact, long started) { }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        wordsF = new File(getDataFolder(), "words.yml");
        triviaF = new File(getDataFolder(), "trivia.yml");
        pointsF = new File(getDataFolder(), "points.yml");
        importOld();
        loadData();
        Bukkit.getPluginManager().registerEvents(this, this);
        schedule();
        getLogger().info("Chat hry zapnuty – " + words.getStringList("unscramble").size() + " slov, " + triviaQuestions().size() + " kvízových otázek.");
    }

    @Override
    public void onDisable() { savePoints(); }

    // ---------- data ----------
    private void loadData() {
        words = YamlConfiguration.loadConfiguration(wordsF);
        trivia = YamlConfiguration.loadConfiguration(triviaF);
        points = YamlConfiguration.loadConfiguration(pointsF);
    }

    private void savePoints() { try { points.save(pointsF); } catch (Exception e) { getLogger().warning("points.yml: " + e.getMessage()); } }

    /** Při prvním spuštění převezme otázky, slova, odměny a body ze starého pluginu ChatGames. */
    private void importOld() {
        File old = new File(getDataFolder().getParentFile(), "ChatGames");
        if (!old.isDirectory() || triviaF.exists()) return;
        try {
            YamlConfiguration oc = YamlConfiguration.loadConfiguration(new File(old, "config.yml"));
            YamlConfiguration ow = YamlConfiguration.loadConfiguration(new File(old, "words.yml"));
            YamlConfiguration orw = YamlConfiguration.loadConfiguration(new File(old, "rewards.yml"));
            YamlConfiguration op = YamlConfiguration.loadConfiguration(new File(old, "pointsdata.yml"));
            YamlConfiguration w = new YamlConfiguration();
            for (String g : List.of("unscramble", "unreverse", "reaction", "fillout"))
                w.set(g, ow.getStringList(g + ".Words"));
            w.save(wordsF);
            YamlConfiguration t = new YamlConfiguration();
            ConfigurationSection td = oc.getConfigurationSection("trivia.data");
            List<Map<String, Object>> qs = new ArrayList<>();
            if (td != null) for (String k : td.getKeys(false)) {
                Map<String, Object> q = new LinkedHashMap<>();
                q.put("question", td.getString(k + ".question", "").replaceAll("\\s*\\(bez diakritiky\\)", ""));
                q.put("answers", List.of(td.getString(k + ".answer", "")));
                qs.add(q);
            }
            t.set("questions", qs);
            t.save(triviaF);
            // nastavení a odměny
            getConfig().set("interval-minutes", oc.getInt("time_minutes", 40));
            getConfig().set("time-to-guess-seconds", oc.getInt("timeToGuess_seconds", 45));
            getConfig().set("min-players", oc.getInt("min_players_online", 1));
            getConfig().set("disabled-worlds", oc.getStringList("disabled-worlds"));
            for (String g : GAMES) {
                getConfig().set("games." + g + ".enabled", oc.getBoolean(g + ".enable", true));
                List<String> rw = new ArrayList<>();
                ConfigurationSection rs = orw.getConfigurationSection(g + ".rewards");
                if (rs != null) for (String rk : rs.getKeys(false)) {
                    double ch = rs.getDouble(rk + ".chance", 100);
                    for (String line : rs.getStringList(rk + ".data"))
                        rw.add(ch < 100 && !line.matches("^\\s*[\\d.]+%~.*") ? ch + "%~ " + line : line);
                }
                if (!rw.isEmpty()) getConfig().set("games." + g + ".rewards", rw);
            }
            getConfig().set("games.random.length", oc.getInt("random.length", 6));
            getConfig().set("games.math.difficulty", oc.getInt("math.difficulty", 2));
            getConfig().set("games.variable.result-min", oc.getInt("variable.result-min", 20));
            getConfig().set("games.variable.result-max", oc.getInt("variable.result-max", 100));
            saveConfig();
            YamlConfiguration p = new YamlConfiguration();
            ConfigurationSection ps = op.getConfigurationSection("Points");
            if (ps != null) for (String n : ps.getKeys(false)) {
                p.set("players." + n + ".points", ps.getInt(n + ".amount"));
                p.set("players." + n + ".show", ps.getBoolean(n + ".toggled", true));
            }
            p.save(pointsF);
            getLogger().info("Převzata data ze starého ChatGames (" + qs.size() + " otázek, " + (ps == null ? 0 : ps.getKeys(false).size()) + " hráčů s body).");
        } catch (Exception e) {
            getLogger().warning("Import ChatGames selhal: " + e.getMessage());
        }
    }

    private List<Map<?, ?>> triviaQuestions() { return trivia.getMapList("questions"); }

    // ---------- plánování ----------
    private void schedule() {
        if (timer != null) timer.cancel();
        long every = Math.max(1, getConfig().getInt("interval-minutes", 40)) * 60L * 20L;
        timer = Bukkit.getScheduler().runTaskTimer(this, () -> {
            if (current != null) return;
            if (Bukkit.getOnlinePlayers().size() < getConfig().getInt("min-players", 1)) return;
            start(null);
        }, every, every);
    }

    private List<String> enabledGames() {
        List<String> l = new ArrayList<>();
        for (String g : GAMES) if (getConfig().getBoolean("games." + g + ".enabled", true)) l.add(g);
        return l;
    }

    boolean start(String type) {
        if (current != null) return false;
        List<String> en = enabledGames();
        if (type == null) { if (en.isEmpty()) return false; type = en.get(ThreadLocalRandom.current().nextInt(en.size())); }
        Game g = create(type);
        if (g == null) return false;
        current = g;
        int secs = getConfig().getInt("time-to-guess-seconds", 45);
        announce(g, secs);
        if (timeout != null) timeout.cancel();
        timeout = Bukkit.getScheduler().runTaskLater(this, () -> expire(g), secs * 20L);
        return true;
    }

    // ---------- tvorba her ----------
    private String randomWord(String list) {
        List<String> l = words.getStringList(list);
        if (l.isEmpty()) l = words.getStringList("unscramble");
        return l.isEmpty() ? null : l.get(ThreadLocalRandom.current().nextInt(l.size()));
    }

    private Game create(String type) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        long now = System.currentTimeMillis();
        switch (type) {
            case "unscramble": {
                String w = randomWord("unscramble"); if (w == null) return null;
                String s = w;
                for (int i = 0; i < 12 && s.equalsIgnoreCase(w); i++) {
                    List<Character> cs = w.chars().mapToObj(c -> (char) c).collect(Collectors.toList());
                    Collections.shuffle(cs);
                    s = cs.stream().map(String::valueOf).collect(Collectors.joining());
                }
                return new Game(type, s.toLowerCase(Locale.ROOT), w, false, now);
            }
            case "unreverse": {
                String w = randomWord("unreverse"); if (w == null) return null;
                return new Game(type, new StringBuilder(w).reverse().toString().toLowerCase(Locale.ROOT), w, false, now);
            }
            case "reaction": {
                String w = randomWord("reaction"); if (w == null) return null;
                return new Game(type, w, w, true, now);
            }
            case "fillout": {
                String w = randomWord("fillout"); if (w == null) return null;
                char[] c = w.toCharArray();
                int hide = Math.max(1, (int) Math.round(c.length * 0.4));
                List<Integer> idx = new ArrayList<>();
                for (int i = 1; i < c.length; i++) if (Character.isLetter(c[i])) idx.add(i);
                Collections.shuffle(idx);
                for (int i = 0; i < Math.min(hide, idx.size()); i++) c[idx.get(i)] = '_';
                return new Game(type, new String(c), w, false, now);
            }
            case "random": {
                int len = Math.max(3, getConfig().getInt("games.random.length", 6));
                String abc = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789";
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < len; i++) sb.append(abc.charAt(r.nextInt(abc.length())));
                return new Game(type, sb.toString(), sb.toString(), true, now);
            }
            case "math": {
                int max = (int) Math.pow(10, Math.max(1, Math.min(5, getConfig().getInt("games.math.difficulty", 2)))) - 1;
                int op = r.nextInt(4);
                long a = r.nextInt(1, max + 1), b = r.nextInt(1, max + 1), res;
                String sym;
                if (op == 0) { res = a + b; sym = "+"; }
                else if (op == 1) { if (b > a) { long t = a; a = b; b = t; } res = a - b; sym = "-"; }
                else if (op == 2) { b = r.nextInt(1, Math.min(max, 12) + 1); res = a * b; sym = "×"; }
                else { b = r.nextInt(1, Math.min(max, 12) + 1); res = r.nextInt(1, Math.min(max, 20) + 1); a = res * b; sym = "÷"; }
                return new Game(type, a + " " + sym + " " + b, String.valueOf(res), false, now);
            }
            case "variable": {
                List<String> syms = getConfig().getStringList("games.variable.symbols");
                if (syms.isEmpty()) syms = List.of("✦", "✯", "♛", "❅", "♫", "✿", "✪");
                String s = syms.get(r.nextInt(syms.size()));
                int min = getConfig().getInt("games.variable.result-min", 20), max = Math.max(min + 2, getConfig().getInt("games.variable.result-max", 100));
                int res = r.nextInt(min, max + 1), v = r.nextInt(1, res);
                String shown = r.nextBoolean() ? s + " + " + (res - v) + " = " + res : (res + " - " + s + " = " + (res - v));
                return new Game(type, shown + "   (kolik je " + s + "?)", String.valueOf(v), false, now);
            }
            case "trivia": {
                List<Map<?, ?>> qs = triviaQuestions();
                if (qs.isEmpty()) return null;
                Map<?, ?> q = qs.get(r.nextInt(qs.size()));
                Object an = q.get("answers");
                List<String> answers = new ArrayList<>();
                if (an instanceof List<?> l) for (Object o : l) answers.add(String.valueOf(o));
                else if (q.get("answer") != null) answers.add(String.valueOf(q.get("answer")));
                if (answers.isEmpty()) return null;
                return new Game(type, String.valueOf(q.get("question")), String.join("|", answers), false, now);
            }
            default: return null;
        }
    }

    // ---------- porovnání odpovědí ----------
    static String norm(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "");
    }

    static boolean matches(Game g, String msg) {
        String m = msg.trim();
        if (g.exact()) return m.equals(g.answer());
        String nm = norm(m);
        if (nm.isEmpty()) return false;
        for (String a : g.answer().split("\\|")) if (norm(a).equals(nm)) return true;
        return false;
    }

    // ---------- zprávy ----------
    private String prefix() { return getConfig().getString("prefix", "<gradient:#3b82f6:#a855f7><b>Chat Games</b></gradient>"); }

    private boolean shows(Player p) {
        if (getConfig().getStringList("disabled-worlds").contains(p.getWorld().getName())) return false;
        return points.getBoolean("players." + p.getName() + ".show", true);
    }

    private void send(Component c) {
        for (Player p : Bukkit.getOnlinePlayers()) if (shows(p)) p.sendMessage(c);
        Bukkit.getConsoleSender().sendMessage(c);
    }

    private static String esc(String s) { return MM.escapeTags(s); }

    private void announce(Game g, int secs) {
        String line = "<dark_gray><st>                                                  </st>";
        String hint = g.exact() ? "<gray>Musí sedět <white>přesně</white> (velká/malá písmena)." : "<gray>Na velkých písmenech ani háčcích nezáleží.";
        Component c = MM.deserialize(line + "\n" + prefix() + " <dark_gray>»</dark_gray> <#a855f7><b>" + NAMES.get(g.type()) + "</b>\n"
                + "<gray>" + TASKS.get(g.type()) + " <white>(" + secs + " s)</white>\n"
                + "  <white><b>" + esc(g.shown()) + "</b>\n" + hint + "\n" + line);
        send(c);
        Title t = Title.title(MM.deserialize("<white><b>" + esc(g.type().equals("trivia") ? "Kvíz" : g.shown()) + "</b>"),
                MM.deserialize("<gray>" + (g.type().equals("trivia") ? "Koukni do chatu!" : NAMES.get(g.type()))),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofMillis(500)));
        boolean snd = getConfig().getBoolean("sound", true);
        for (Player p : Bukkit.getOnlinePlayers()) if (shows(p)) {
            if (getConfig().getBoolean("titles", true)) p.showTitle(t);
            if (snd) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 1.4f);
        }
    }

    private static String shownAnswer(Game g) { return g.answer().split("\\|")[0]; }

    private void expire(Game g) {
        if (current != g) return;
        current = null;
        send(MM.deserialize(prefix() + " <dark_gray>»</dark_gray> <gray>Nikdo neuhodl včas. Správná odpověď: <white><b>" + esc(shownAnswer(g)) + "</b>"));
    }

    private void win(Player p, Game g) {
        if (current != g) return;
        current = null;
        if (timeout != null) timeout.cancel();
        double secs = (System.currentTimeMillis() - g.started()) / 1000.0;
        String key = "players." + p.getName() + ".points";
        points.set(key, points.getInt(key) + 1);
        savePoints();
        send(MM.deserialize(prefix() + " <dark_gray>»</dark_gray> <gray>Hráč <#5bc8ff><b>" + esc(p.getName()) + "</b></#5bc8ff> vyhrál za <white>"
                + String.format(Locale.ROOT, "%.1f", secs) + " s</white>! Odpověď: <white><b>" + esc(shownAnswer(g)) + "</b>"));
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
        rewards(p, g.type());
    }

    private void rewards(Player p, String type) {
        for (String raw : getConfig().getStringList("games." + type + ".rewards")) {
            String line = raw.trim();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^([\\d.]+)%~\\s*(.*)$").matcher(line);
            if (m.matches()) {
                if (ThreadLocalRandom.current().nextDouble(100) >= Double.parseDouble(m.group(1))) continue;
                line = m.group(2);
            }
            int has = line.lastIndexOf(" has:");
            if (has > 0) { String perm = line.substring(has + 5).trim(); line = line.substring(0, has); if (!p.hasPermission(perm)) continue; }
            line = line.replace("%player%", p.getName());
            if (line.startsWith("[consolecmd]")) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line.substring(12).trim());
            else if (line.startsWith("[playercmd]")) p.performCommand(line.substring(11).trim());
            else if (line.startsWith("[playermsg]")) p.sendMessage(LEGACY.deserialize(line.substring(11).trim()));
            else if (line.startsWith("[broadcast]")) send(LEGACY.deserialize(line.substring(11).trim()));
            else Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line);
        }
    }

    // ---------- chat ----------
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        Game g = current;
        if (g == null) return;
        String msg = PlainTextComponentSerializer.plainText().serialize(e.originalMessage());
        if (!matches(g, msg)) return;
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(this, () -> win(p, g));
    }

    // ---------- příkazy ----------
    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String sub = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
        boolean admin = s.hasPermission("wylchatgames.admin");
        switch (sub) {
            case "toggle" -> {
                if (!(s instanceof Player p)) { s.sendMessage("Jen ve hře."); return true; }
                String k = "players." + p.getName() + ".show";
                boolean nv = !points.getBoolean(k, true);
                points.set(k, nv); savePoints();
                p.sendMessage(MM.deserialize(prefix() + " <dark_gray>»</dark_gray> <gray>Chat hry: " + (nv ? "<green>zapnuté" : "<red>vypnuté")));
            }
            case "top" -> {
                ConfigurationSection ps = points.getConfigurationSection("players");
                List<Map.Entry<String, Integer>> l = new ArrayList<>();
                if (ps != null) for (String n : ps.getKeys(false)) l.add(Map.entry(n, ps.getInt(n + ".points")));
                l.sort((x, y) -> y.getValue() - x.getValue());
                StringBuilder sb = new StringBuilder(prefix() + " <dark_gray>»</dark_gray> <gray>Nejlepší hráči:");
                for (int i = 0; i < Math.min(10, l.size()); i++)
                    sb.append("\n <#a855f7>").append(i + 1).append(". <white>").append(esc(l.get(i).getKey())).append(" <gray>– ").append(l.get(i).getValue()).append(" b.");
                s.sendMessage(MM.deserialize(sb.toString()));
            }
            case "start" -> {
                if (!admin) return noPerm(s);
                String t = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : null;
                if (t != null && !GAMES.contains(t)) { s.sendMessage("Hry: " + String.join(", ", GAMES)); return true; }
                s.sendMessage(start(t) ? "Hra spuštěna." : "Nejde spustit (už běží jiná hra?).");
            }
            case "stop" -> {
                if (!admin) return noPerm(s);
                Game g = current; current = null; if (timeout != null) timeout.cancel();
                s.sendMessage(g == null ? "Žádná hra neběží." : "Hra zastavena (odpověď: " + shownAnswer(g) + ").");
            }
            case "test" -> {
                if (!admin) return noPerm(s);
                if (a.length < 3) { s.sendMessage("/chatgames test <správná> <napsaná>"); return true; }
                Game g = new Game("trivia", "", a[1].replace('_', ' '), false, 0);
                s.sendMessage("Shoda: " + matches(g, a[2].replace('_', ' ')) + "  (" + norm(a[1]) + " vs " + norm(a[2]) + ")");
            }
            case "reload" -> {
                if (!admin) return noPerm(s);
                reloadConfig(); loadData(); schedule();
                s.sendMessage("Chat hry načteny (" + triviaQuestions().size() + " otázek).");
            }
            default -> s.sendMessage(MM.deserialize(prefix() + " <dark_gray>»</dark_gray> <gray>/chatgames toggle <dark_gray>– </dark_gray>skrýt/zobrazit hry, <white>/chatgames top</white> <dark_gray>– </dark_gray>žebříček"
                    + (admin ? "\n<gray>Admin: <white>/chatgames start [hra] | stop | reload | test" : "")));
        }
        return true;
    }

    private boolean noPerm(CommandSender s) { s.sendMessage("Na tohle nemáš oprávnění."); return true; }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String alias, String[] a) {
        if (a.length == 1) {
            List<String> l = new ArrayList<>(List.of("toggle", "top"));
            if (s.hasPermission("wylchatgames.admin")) l.addAll(List.of("start", "stop", "reload", "test"));
            return l.stream().filter(x -> x.startsWith(a[0].toLowerCase(Locale.ROOT))).toList();
        }
        if (a.length == 2 && a[0].equalsIgnoreCase("start")) return GAMES.stream().filter(x -> x.startsWith(a[1].toLowerCase(Locale.ROOT))).toList();
        return List.of();
    }
}
