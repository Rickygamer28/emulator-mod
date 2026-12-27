package hoenncraft.core;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Reads through every script without running it, to learn beforehand which tiles the story will change. */
final class Crawler {
    /** For each map, the tiles its scripts put down: number * 2, plus 1 when you cannot walk there. */
    static Map<Integer, Set<Integer>> tiles(World world) {
        Map<Integer, Set<Integer>> out = new HashMap<>();
        Rom rom = world.book.rom;
        for (GameMap m : world.maps) {
            ArrayDeque<Integer> todo = new ArrayDeque<>();
            Set<Integer> seen = new HashSet<>(), found = new HashSet<>();
            for (int when = 1; when < 8; when++) {
                int s = m.events.scripts[when];
                if (s < 0) continue;
                if (when == 2 || when == 4) for (int o = s; rom.u16(o) != 0 && o < s + 400; o += 8) todo.add(rom.ptr(o + 4));
                else todo.add(s);
            }
            m.events.people.forEach(p -> todo.add(p.script()));
            m.events.triggers.forEach(t -> todo.add(t.script()));
            m.events.signs.forEach(s -> todo.add(s.script()));
            while (!todo.isEmpty() && seen.size() < 20000) {
                int at = todo.poll();
                while (at > 0 && rom.inside(at) && seen.add(at)) {
                    int op = rom.u8(at);
                    if (op >= Script.SHAPE.length) break;
                    int size = 1;
                    for (char c : Script.SHAPE[op].toCharArray()) size += c == 'b' ? 1 : c == 'h' ? 2 : 4;
                    if (op == 0x04 || op == 0x05) todo.add(rom.ptr(at + 1));
                    if (op == 0x06 || op == 0x07) todo.add(rom.ptr(at + 2));
                    if (op == 0x5C) { int type = rom.u8(at + 1), texts = Script.texts(type); if (type == 1 || type == 2 || type == 6 || type == 8) todo.add(rom.ptr(at + 6 + texts * 4 - 4)); size += texts * 4; }
                    if (op == 0xA2 && rom.u16(at + 5) < 0x400) found.add(rom.u16(at + 5) * 2 + (rom.u16(at + 7) != 0 ? 1 : 0));
                    if (op == 0xA7) for (int[] c : world.variant(m, rom.u16(at + 1))) found.add(c[2] * 2 + c[3]);
                    if (op == 0x02 || op == 0x03 || op == 0x05 || op == 0x08) break;
                    at += size;
                }
            }
            if (!found.isEmpty()) out.put(m.key(), found);
        }
        return out;
    }
}
