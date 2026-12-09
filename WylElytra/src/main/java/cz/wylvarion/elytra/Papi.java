package cz.wylvarion.elytra;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

/** %wylelytra_track|time|points|total|next|nextdist|missed|best|racing% a %wylelytra_top_<trať>_<n>_name|time|points% */
final class Papi extends PlaceholderExpansion {
    private final WylElytra pl;
    Papi(WylElytra pl) { this.pl = pl; }
    @Override public String getIdentifier() { return "wylelytra"; }
    @Override public String getAuthor() { return "Wylvarion"; }
    @Override public String getVersion() { return pl.getPluginMeta().getVersion(); }
    @Override public boolean persist() { return true; }
    @Override public String onRequest(OfflinePlayer op, String params) {
        Player p = op != null ? op.getPlayer() : null;
        return pl.placeholder(p, params);
    }
}
