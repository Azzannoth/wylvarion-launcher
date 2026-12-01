package cz.wylvarion.pass;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

public final class Papi extends PlaceholderExpansion {
    private final WylPass pl;
    Papi(WylPass pl) { this.pl = pl; }
    @Override public String getIdentifier() { return "wylpass"; }
    @Override public String getAuthor() { return "Wylvarion"; }
    @Override public String getVersion() { return "1.0.0"; }
    @Override public boolean persist() { return true; }
    @Override
    public String onRequest(OfflinePlayer p, String id) {
        if (p == null) return "";
        WylPass.PData d = pl.pd(p);
        switch (id) {
            case "level": return String.valueOf(pl.level(d));
            case "xp": return String.valueOf(d.xp);
            case "xp_level": return String.valueOf(pl.level(d) >= pl.maxLevel() ? pl.xpPerLevel() : d.xp % pl.xpPerLevel());
            case "xp_needed": return String.valueOf(pl.xpPerLevel());
            case "premium": return p.isOnline() && pl.premium(p.getPlayer()) ? "ano" : "ne";
            case "season": return pl.seasonName();
            case "playtime_xp": return String.valueOf(pl.ptToday(d));
            case "playtime_cap": return String.valueOf(pl.ptCap());
        }
        return null;
    }
}
