package hoenncraft.core;

import java.util.function.IntFunction;

/** Reads the game's own text format. A form feed separates what the game shows in one text box from the next. */
public final class Text {
    private static final String PUNCTUATION = "!?.-·…“”‘’♂♀$,×/";
    /** How many extra bytes follow each formatting code. */
    private static final int[] FORMAT = {0, 1, 1, 1, 3, 1, 1, 0, 1, 0, 0, 2, 1, 1, 1, 0, 2, 1, 1, 1, 1, 0, 0, 0, 0};
    private static final String ACCENTS = "ÀÁÂÇÈÉÊËÌ ÎÏÒÓÔŒÙÚÛÑßàá çèéêëì îïòóôœùúûñºª";

    /** The text shown by a simple "read this sign" script, or null if the script does something else. */
    static String fromScript(Rom rom, int script) {
        if (script < 0) return null;
        for (int o = script; o < script + 32; o++) {
            // "load this text, then show a message box"
            if (rom.u8(o) == 0x0F && rom.u8(o + 1) == 0 && rom.ptr(o + 2) > 0 && rom.u8(o + 6) == 0x09) return plain(rom, rom.ptr(o + 2));
        }
        return null;
    }

    /** One run of text without line breaks or boxes. */
    static String plain(Rom rom, int o) { return decode(rom, o, 600, n -> n == 1 ? "you" : "...").replaceAll("\\s+", " ").strip(); }

    /** @param words fills in names and numbers: 1 the player, 2 to 4 whatever the script put aside, 6 the rival */
    static String decode(Rom rom, int o, int longest, IntFunction<String> words) {
        StringBuilder s = new StringBuilder();
        for (int n = 0; n < longest && o >= 0; n++) {
            int c = rom.u8(o + n);
            if (c == 0xFF) break;
            if (c >= 0xBB && c <= 0xD4) s.append((char) ('A' + c - 0xBB));
            else if (c >= 0xD5 && c <= 0xEE) s.append((char) ('a' + c - 0xD5));
            else if (c >= 0xA1 && c <= 0xAA) s.append((char) ('0' + c - 0xA1));
            else if (c >= 0xAB && c <= 0xBA) s.append(PUNCTUATION.charAt(c - 0xAB));
            else if (c == 0x00) s.append(' ');
            else if (c >= 0x01 && c <= ACCENTS.length()) s.append(ACCENTS.charAt(c - 1));
            else if (c == 0xFE || c == 0xFA) s.append('\n');
            else if (c == 0xFB) s.append('\f');
            else if (c == 0xFD) s.append(words.apply(rom.u8(o + ++n)));
            else if (c == 0xFC) { int code = rom.u8(o + ++n); n += code < FORMAT.length ? FORMAT[code] : 0; }
            else if (c == 0xF7 || c == 0xF8 || c == 0xF9) n++;
            else s.append(switch (c) {
                case 0x2D -> "&"; case 0x2E -> "+"; case 0x34 -> "Lv."; case 0x35 -> "="; case 0x36 -> ";";
                case 0x51 -> "¿"; case 0x52 -> "¡"; case 0x53 -> "PK"; case 0x54 -> "MN"; case 0x55 -> "PO"; case 0x56 -> "Ké";
                case 0x5B -> "%"; case 0x5C -> "("; case 0x5D -> ")"; case 0x79 -> "↑"; case 0x7A -> "↓"; case 0x7B -> "←"; case 0x7C -> "→";
                case 0xEF -> "▶"; case 0xF0 -> ":"; default -> "";
            });
        }
        return s.toString();
    }
}
