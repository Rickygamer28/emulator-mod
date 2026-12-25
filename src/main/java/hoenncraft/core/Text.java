package hoenncraft.core;

/** Reads the game's own text format. */
final class Text {
    private static final String PUNCTUATION = "!?.-·…“”‘’♂♀$,×/";

    /** The text shown by a simple "read this sign" script, or null if the script does something else. */
    static String fromScript(Rom rom, int script) {
        if (script < 0) return null;
        for (int o = script; o < script + 32; o++) {
            // "load this text, then show a message box"
            if (rom.u8(o) == 0x0F && rom.u8(o + 1) == 0 && rom.ptr(o + 2) > 0 && rom.u8(o + 6) == 0x09) return decode(rom, rom.ptr(o + 2));
        }
        return null;
    }

    private static String decode(Rom rom, int o) {
        StringBuilder s = new StringBuilder();
        for (int n = 0; n < 600; n++) {
            int c = rom.u8(o + n);
            if (c == 0xFF) break;
            if (c >= 0xBB && c <= 0xD4) s.append((char) ('A' + c - 0xBB));
            else if (c >= 0xD5 && c <= 0xEE) s.append((char) ('a' + c - 0xD5));
            else if (c >= 0xA1 && c <= 0xAA) s.append((char) ('0' + c - 0xA1));
            else if (c >= 0xAB && c <= 0xBA) s.append(PUNCTUATION.charAt(c - 0xAB));
            else if (c == 0x00 || c == 0xFE || c == 0xFA) s.append(' ');
            else if (c == 0xFB) s.append('\n');
            else if (c == 0x1B) s.append('é');
            else if (c == 0xF0) s.append(':');
            else if (c == 0x5C) s.append('(');
            else if (c == 0x5D) s.append(')');
            else if (c == 0x53) s.append("PK");
            else if (c == 0x54) s.append("MN");
            else if (c == 0xFD) { n++; s.append(rom.u8(o + n) == 1 ? "you" : "..."); }
            else if (c == 0xFC) n++;
        }
        return s.toString().strip();
    }
}
