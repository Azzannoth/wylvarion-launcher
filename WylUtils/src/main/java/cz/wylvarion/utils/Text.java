package cz.wylvarion.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

final class Text {
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&').hexColors().useUnusualXRepeatedCharacterHexFormat().build();
    private Text() {}
    /** &-kódy, &#rrggbb i &x&r&r&g&g&b&b. */
    static Component legacy(String s) { return LEGACY.deserialize(s == null ? "" : s); }
}
