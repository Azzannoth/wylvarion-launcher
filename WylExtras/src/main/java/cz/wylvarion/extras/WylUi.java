package cz.wylvarion.extras;

import me.clip.placeholderapi.PlaceholderAPI;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import me.clip.placeholderapi.expansion.Relational;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.Map;

/**
 * %wylui_<ikona>% a %rel_wylui_<ikona>% – obrázek z ItemsAdderu (namespace wylui) pro hráče s resource packem,
 * jinak textová náhrada. Relační verze se řídí tím, jestli má pack DÍVAJÍCÍ SE hráč.
 * Ikony: logo, clock, pass, afk (afk jen když je hráč AFK).
 */
public final class WylUi extends PlaceholderExpansion implements Relational {
    private static final Map<String, String> FALLBACK = Map.of(
            "logo", "<#7fe7ff>&lW Y L V A R I O N</#6D28D9>",
            "clock", "§6⌚",
            "pass", "§d★",
            "afk", "§7ᶻᶻ");
    private final WylExtras pl;
    WylUi(WylExtras pl) { this.pl = pl; }
    @Override public String getIdentifier() { return "wylui"; }
    @Override public String getAuthor() { return "Wylvarion"; }
    @Override public String getVersion() { return "1.0.0"; }
    @Override public boolean persist() { return true; }

    private static boolean hasPack(Player p) {
        if (p == null) return false;
        try { return "yes".equalsIgnoreCase(PlaceholderAPI.setPlaceholders(p, "%wylpack_has%")); } catch (Throwable t) { return false; }
    }

    private static String img(Player p, String id) {
        String r = PlaceholderAPI.setPlaceholders(p, "%img_wylui_" + id + "%");
        if (r == null || r.contains("NOT_FOUND") || r.startsWith("%")) r = PlaceholderAPI.setPlaceholders(p, "%img_" + id + "%");
        return r == null || r.contains("NOT_FOUND") || r.startsWith("%") ? null : r;
    }

    private static boolean afk(Player target) {
        if (target == null) return false;
        String v = PlaceholderAPI.setPlaceholders(target, "%realmcore_afk%");
        return v != null && (v.equalsIgnoreCase("true") || v.equalsIgnoreCase("ano") || v.equalsIgnoreCase("yes"));
    }

    private String resolve(Player viewer, Player target, String id) {
        id = id.toLowerCase(java.util.Locale.ROOT);
        if (id.equals("afk") && !afk(target)) return "";
        if (hasPack(viewer)) { String i = img(viewer, id); if (i != null) return i; }
        return FALLBACK.getOrDefault(id, "");
    }

    @Override
    public String onRequest(OfflinePlayer p, String id) {
        Player pp = p != null ? p.getPlayer() : null;
        return resolve(pp, pp, id);
    }

    @Override
    public String onPlaceholderRequest(Player one, Player two, String id) {
        return resolve(one, two, id);
    }
}
