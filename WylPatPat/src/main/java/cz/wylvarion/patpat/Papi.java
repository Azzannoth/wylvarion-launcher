package cz.wylvarion.patpat;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** %patpat_count% %patpat_total% %patpat_received% %patpat_rank% %patpat_server% %patpat_goal%
 *  %patpat_top_<1-10>_name% %patpat_top_<1-10>_count%
 *  %patpat_alltop_<1-10>_name% %patpat_alltop_<1-10>_count% %patpat_totalrank% */
final class Papi extends PlaceholderExpansion {
    private final WylPatPat pl;
    Papi(WylPatPat pl) { this.pl = pl; }
    @Override public String getIdentifier() { return "patpat"; }
    @Override public String getAuthor() { return "Wylvarion"; }
    @Override public String getVersion() { return "1.0.0"; }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer p, String id) {
        switch (id) {
            case "server": return String.valueOf(pl.server());
            case "goal": { Integer g = pl.nextGoal(); return g == null ? "✔" : String.valueOf(g); }
            default: break;
        }
        if (id.startsWith("alltop_")) {
            String[] s = id.split("_");
            if (s.length < 3) return "";
            int n;
            try { n = Integer.parseInt(s[1]); } catch (NumberFormatException e) { return ""; }
            List<Map.Entry<UUID, Integer>> t = pl.topTotal(Math.max(1, Math.min(10, n)));
            if (n < 1 || n > t.size()) return s[2].equals("name") ? "–" : "0";
            return s[2].equals("name") ? pl.name(t.get(n - 1).getKey()) : String.valueOf(t.get(n - 1).getValue());
        }
        if (id.startsWith("top_")) {
            String[] s = id.split("_");
            if (s.length < 3) return "";
            int n;
            try { n = Integer.parseInt(s[1]); } catch (NumberFormatException e) { return ""; }
            List<Map.Entry<UUID, Integer>> t = pl.top(Math.max(1, Math.min(10, n)));
            if (n < 1 || n > t.size()) return s[2].equals("name") ? "–" : "0";
            return s[2].equals("name") ? pl.name(t.get(n - 1).getKey()) : String.valueOf(t.get(n - 1).getValue());
        }
        if (p == null) return "";
        UUID u = p.getUniqueId();
        return switch (id) {
            case "count" -> String.valueOf(pl.monthOf(u));
            case "total" -> String.valueOf(pl.totalOf(u));
            case "received" -> String.valueOf(pl.receivedOf(u));
            case "totalrank" -> { int r = pl.totalRankOf(u); yield r == 0 ? "–" : String.valueOf(r); }
            case "rank" -> { int r = pl.rankOf(u); yield r == 0 ? "–" : String.valueOf(r); }
            default -> null;
        };
    }
}
