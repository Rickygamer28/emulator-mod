package hoenncraft.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads JSON into maps, lists, strings, doubles, booleans and null. */
final class Json {
    private final String s;
    private int at, depth;
    private Json(String s) { this.s = s; }

    static Object read(String text) {
        Json j = new Json(text);
        if (text.startsWith("\uFEFF")) j.at = 1;
        Object o = j.value();
        j.space();
        if (j.at < text.length()) throw j.wrong();
        return o;
    }

    private IllegalArgumentException wrong() { return new IllegalArgumentException("the file is damaged near character " + at); }
    private void space() { while (at < s.length() && s.charAt(at) <= ' ') at++; }
    private char peek() { space(); if (at >= s.length()) throw wrong(); return s.charAt(at); }
    private boolean next(char c) { if (peek() != c) return false; at++; return true; }
    private void need(char c) { if (!next(c)) throw wrong(); }

    private Object value() {
        if (++depth > 200) throw wrong();
        try {
            char c = peek();
            if (c == '"') return string();
            if (next('{')) {
                Map<String, Object> map = new LinkedHashMap<>();
                if (next('}')) return map;
                do { peek(); String key = string(); need(':'); map.put(key, value()); } while (next(','));
                need('}');
                return map;
            }
            if (next('[')) {
                List<Object> list = new ArrayList<>();
                if (next(']')) return list;
                do list.add(value()); while (next(','));
                need(']');
                return list;
            }
            for (String word : new String[] {"true", "false", "null"}) if (s.startsWith(word, at)) { at += word.length(); return word.equals("null") ? null : (Object) word.equals("true"); }
            int start = at;
            while (at < s.length() && "+-.eE0123456789".indexOf(s.charAt(at)) >= 0) at++;
            try { return Double.valueOf(s.substring(start, at)); } catch (NumberFormatException e) { throw wrong(); }
        } finally {
            depth--;
        }
    }

    private String string() {
        if (at >= s.length() || s.charAt(at) != '"') throw wrong();
        int start = ++at, plain = s.indexOf('"', at);
        if (plain < 0) throw wrong();
        if (s.substring(start, plain).indexOf('\\') < 0) { at = plain + 1; return s.substring(start, plain); }
        StringBuilder b = new StringBuilder();
        while (at < s.length()) {
            char c = s.charAt(at++);
            if (c == '"') return b.toString();
            if (c != '\\') { b.append(c); continue; }
            if (at >= s.length()) break;
            char e = s.charAt(at++);
            switch (e) {
                case 'n' -> b.append('\n');
                case 't' -> b.append('\t');
                case 'r' -> b.append('\r');
                case 'b' -> b.append('\b');
                case 'f' -> b.append('\f');
                case 'u' -> {
                    if (at + 4 > s.length()) throw wrong();
                    try { b.append((char) Integer.parseInt(s.substring(at, at + 4), 16)); } catch (NumberFormatException x) { throw wrong(); }
                    at += 4;
                }
                default -> b.append(e);
            }
        }
        throw wrong();
    }
}
