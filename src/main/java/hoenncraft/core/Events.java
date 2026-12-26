package hoenncraft.core;

import java.util.ArrayList;
import java.util.List;

/** What happens on one map: its people, the spots that set something off, and its scripts. */
public final class Events {
    /** @param id the number scripts use for them; hidden while the flag is set */
    public record Person(int id, int figure, int x, int z, int elevation, int movement, int rangeX, int rangeZ, int trainerType, int sight, int script, int flag) { }
    public record Trigger(int x, int z, int elevation, int var, int value, int script) { }
    /** @param kind 0 can be read from any side, 1 to 4 only from the south, north, west or east; item is something hidden */
    public record Sign(int x, int z, int kind, int script, int item, int flag) { }

    public final List<Person> people = new ArrayList<>();
    public final List<Trigger> triggers = new ArrayList<>();
    public final List<Sign> signs = new ArrayList<>();
    /** Scripts by when they run: 1 on load, 2 every frame, 3 on arrival, 4 after a door, 5 on return. */
    private final Rom rom;
    public final int[] scripts = new int[8];

    Events(Rom rom, int header) {
        int events = rom.ptr(header + 4), map = rom.ptr(header + 8);
        this.rom = rom;
        java.util.Arrays.fill(scripts, -1);
        for (int o = map; o > 0 && rom.u8(o) != 0 && o < map + 60; o += 5) if (rom.u8(o) < 8) scripts[rom.u8(o)] = rom.ptr(o + 1);
        if (events < 0) return;
        int at = rom.ptr(events + 4);
        for (int i = 0; at >= 0 && i < Math.min(64, rom.u8(events)); i++, at += 24)
            people.add(new Person(rom.u8(at), rom.u8(at + 1), rom.s16(at + 4), rom.s16(at + 6), rom.u8(at + 8), rom.u8(at + 9), rom.u8(at + 10) & 15, rom.u8(at + 10) >> 4,
                rom.u16(at + 12), rom.u16(at + 14), rom.ptr(at + 16), rom.u16(at + 20)));
        at = rom.ptr(events + 12);
        for (int i = 0; at >= 0 && i < rom.u8(events + 2); i++, at += 16) {
            int script = rom.ptr(at + 12);
            if (script >= 0) triggers.add(new Trigger(rom.s16(at), rom.s16(at + 2), rom.u8(at + 4), rom.u16(at + 6), rom.u16(at + 8), script));
        }
        at = rom.ptr(events + 16);
        for (int i = 0; at >= 0 && i < rom.u8(events + 3); i++, at += 12) {
            int kind = rom.u8(at + 5);
            if (kind <= 4) signs.add(new Sign(rom.u16(at), rom.u16(at + 2), kind, rom.ptr(at + 8), 0, 0));
            else if (kind == 7) signs.add(new Sign(rom.u16(at), rom.u16(at + 2), kind, -1, rom.u16(at + 8), 500 + rom.u16(at + 10)));
        }
    }

    /** The first script in one of the map's tables whose number has the right value, or -1. */
    public int due(int when, Story story) {
        for (int o = scripts[when], n = 0; o > 0 && n < 40 && rom.u16(o) != 0; o += 8, n++) {
            int value = rom.u16(o + 2);
            if (story.var(rom.u16(o)) == (value < 0x4000 ? value : story.var(value))) return rom.ptr(o + 4);
        }
        return -1;
    }
    /** Does this script begin with a challenge? Then its owner is a trainer. @return their number, or 0 */
    public int challenge(int script) { return script > 0 && rom.u8(script) == 0x5C ? rom.u16(script + 2) : 0; }
    /** The next of a list of steps, 254 at the end. */
    public int step(int at) { return at <= 0 ? 254 : rom.u8(at); }
}
