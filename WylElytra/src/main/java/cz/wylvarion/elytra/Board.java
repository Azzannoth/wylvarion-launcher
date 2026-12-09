package cz.wylvarion.elytra;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.lang.reflect.Method;
import java.util.*;

/**
 * Scoreboard závodu. Když je na serveru TAB, ukáže se jako vlastní TAB scoreboard (řádky s PlaceholderAPI
 * placeholdery %wylelytra_...%), takže se nepere s TABem. Bez TABu se použije obyčejný Bukkit sidebar.
 */
final class Board {
    private final WylElytra pl;
    private Object tabBoard;               // me.neznamy.tab.api.scoreboard.Scoreboard
    private boolean tabTried, tabOk;
    private final Map<UUID, Scoreboard> bukkitPrev = new HashMap<>();
    private final Map<UUID, Scoreboard> bukkitOwn = new HashMap<>();

    Board(WylElytra pl) { this.pl = pl; }

    private Object tabApi() throws Exception {
        Class<?> c = Class.forName("me.neznamy.tab.api.TabAPI");
        return c.getMethod("getInstance").invoke(null);
    }

    private boolean initTab() {
        if (tabTried) return tabOk;
        tabTried = true;
        try {
            if (Bukkit.getPluginManager().getPlugin("TAB") == null || Bukkit.getPluginManager().getPlugin("PlaceholderAPI") == null) return false;
            Object api = tabApi();
            Object mgr = api.getClass().getMethod("getScoreboardManager").invoke(api);
            if (mgr == null) return false;
            List<String> lines = pl.getConfig().getStringList("scoreboard.lines");
            String title = pl.getConfig().getString("scoreboard.title", "&b&lELYTRA ZÁVOD");
            Method create = mgr.getClass().getMethod("createScoreboard", String.class, String.class, List.class);
            tabBoard = create.invoke(mgr, "wylelytra", title, lines);
            tabOk = tabBoard != null;
        } catch (Throwable t) {
            pl.getLogger().warning("TAB scoreboard nejde použít, beru Bukkit sidebar: " + t);
            tabOk = false;
        }
        return tabOk;
    }

    void show(Player p) {
        if (initTab()) {
            try {
                Object api = tabApi();
                Object tp = api.getClass().getMethod("getPlayer", UUID.class).invoke(api, p.getUniqueId());
                Object mgr = api.getClass().getMethod("getScoreboardManager").invoke(api);
                for (Method m : mgr.getClass().getMethods())
                    if (m.getName().equals("showScoreboard") && m.getParameterCount() == 2) { m.invoke(mgr, tp, tabBoard); return; }
            } catch (Throwable t) { pl.getLogger().warning("TAB showScoreboard: " + t); }
        }
        // Bukkit fallback
        Scoreboard sb = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective o = sb.registerNewObjective("wylelytra", org.bukkit.scoreboard.Criteria.DUMMY, Text.c(pl.getConfig().getString("scoreboard.title", "&b&lELYTRA ZÁVOD")));
        o.setDisplaySlot(DisplaySlot.SIDEBAR);
        bukkitPrev.put(p.getUniqueId(), p.getScoreboard());
        bukkitOwn.put(p.getUniqueId(), sb);
        p.setScoreboard(sb);
        update(p);
    }

    /** jen pro Bukkit fallback – TAB si placeholdery obnovuje sám */
    void update(Player p) {
        Scoreboard sb = bukkitOwn.get(p.getUniqueId());
        if (sb == null) return;
        Objective o = sb.getObjective("wylelytra");
        if (o == null) return;
        for (String e : new ArrayList<>(sb.getEntries())) sb.resetScores(e);
        List<String> lines = pl.getConfig().getStringList("scoreboard.lines");
        int score = lines.size();
        Set<String> used = new HashSet<>();
        for (String l : lines) {
            String s = Text.legacy(pl.placeholders(p, l));
            while (!used.add(s)) s += "§r";
            o.getScore(s).setScore(score--);
        }
    }

    void hide(Player p) {
        if (tabOk) {
            try {
                Object api = tabApi();
                Object tp = api.getClass().getMethod("getPlayer", UUID.class).invoke(api, p.getUniqueId());
                Object mgr = api.getClass().getMethod("getScoreboardManager").invoke(api);
                if (tp != null) mgr.getClass().getMethod("resetScoreboard", Class.forName("me.neznamy.tab.api.TabPlayer")).invoke(mgr, tp);
            } catch (Throwable t) { pl.getLogger().warning("TAB resetScoreboard: " + t); }
        }
        Scoreboard prev = bukkitPrev.remove(p.getUniqueId());
        if (bukkitOwn.remove(p.getUniqueId()) != null) p.setScoreboard(prev != null ? prev : Bukkit.getScoreboardManager().getMainScoreboard());
    }

    void reset() { tabTried = false; tabOk = false; tabBoard = null; }
}
