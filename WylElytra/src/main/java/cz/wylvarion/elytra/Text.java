package cz.wylvarion.elytra;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

final class Text {
    private static final LegacyComponentSerializer AMP = LegacyComponentSerializer.builder().character('&').hexColors().useUnusualXRepeatedCharacterHexFormat().build();
    private Text() { }
    static Component c(String s) { return AMP.deserialize(s == null ? "" : s); }
    /** &-kódy -> §-kódy (pro Bukkit scoreboard) */
    static String legacy(String s) { return LegacyComponentSerializer.legacySection().serialize(c(s)); }

    static String time(long ms) {
        long m = ms / 60000, s = (ms / 1000) % 60, cs = (ms / 10) % 100;
        return String.format("%02d:%02d.%02d", m, s, cs);
    }
}
