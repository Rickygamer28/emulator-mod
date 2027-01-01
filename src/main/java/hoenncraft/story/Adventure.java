package hoenncraft.story;

import hoenncraft.GameFile;
import hoenncraft.HoennCraft;
import hoenncraft.HoennGenerator;
import hoenncraft.core.Book;
import hoenncraft.core.Events;
import hoenncraft.core.GameMap;
import hoenncraft.core.Script;
import hoenncraft.core.Stage;
import hoenncraft.core.Story;
import hoenncraft.core.World;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** One player's story while they are in Hoenn: the people around them, and the script that is running. */
public final class Adventure implements Stage {
    private static final Map<UUID, Adventure> ACTIVE = new HashMap<>();
    private static final int BERRY_TREE = 60, BOULDER = 87, NEAR = 52, FAR = 72, HM_SURF = Book.FIRST_HM + 2;

    /** Somebody on a map, whether or not they are close enough to be seen. */
    private static final class Someone {
        final GameMap map;
        final Events.Person who;
        int x, z, homeX, homeZ, facing, habit;
        boolean hidden, locked, scripted;
        Actor body;
        // Walking: a list of steps, and the one being taken.
        int steps = -1, left, total, lag, goal = -1;
        double[] from, to;
        double hop;
        Someone(GameMap map, Events.Person who) { this.map = map; this.who = who; }
        boolean busy() { return steps >= 0 || left > 0 || goal >= 0; }
    }

    private ServerPlayer player;
    private final World world;
    private final Book book;
    private Story story;
    private final Map<Integer, Map<Integer, Someone>> folk = new HashMap<>();
    private final Map<Integer, int[]> moved = new HashMap<>();
    /** Tiles that scripts have changed on this map since the player came in. */
    private final Map<Long, Integer> laid = new HashMap<>();
    private boolean sneaking;
    private int diveHint;
    private final Map<Integer, Integer> habits = new HashMap<>();
    /** Tiles changed by scripts, so a map can be put back in order. Shared, because the blocks are. */
    private static final Map<Integer, Set<Long>> CHANGED = new HashMap<>();
    /** A wild Pokemon, what it lives on, and the last place where it was where it belongs. */
    private static final class Roamer {
        final Entity body;
        final GameMap map;
        final boolean sea;
        double x, y, z;
        Roamer(Entity body, GameMap map, boolean sea, World.Spot at) { this.body = body; this.map = map; this.sea = sea; x = at.x(); y = at.y(); z = at.z(); }
    }
    private final List<Roamer> wild = new ArrayList<>();
    /** The wild Pokemon of an earlier visit are not kept: nobody would look after them any more. */
    public static boolean stray(Entity e) { return Mons.HERE != null && Mons.HERE.stray(e); }
    private Someone self;
    private Script script;
    private Someone challenger;
    private int clock, lastX = -9999, lastZ, waitChallenge, pushing;
    /** The person the running scene is about. */
    private int speaker;
    private boolean welcomed, unread, frozen, warped, offered, dark, quiet;
    private IntConsumer question;
    private double dryX, dryY, dryZ;
    private boolean dry;

    private Adventure(ServerPlayer player, World world) {
        this.player = player;
        this.world = world;
        this.book = world.book;
        this.story = Saves.of(player.server).load(player.getUUID());
        story.place = -1;
    }

    /** The story of this player. Without a usable game file there is none. */
    public static Adventure of(ServerPlayer player) {
        World world = GameFile.world();
        Adventure a = ACTIVE.get(player.getUUID());
        if (a == null || a.world != world) {
            if (a != null) a.leave();
            if (world == null) throw new IllegalStateException("no game file");
            ACTIVE.put(player.getUUID(), a = new Adventure(player, world));
        }
        a.player = player;
        return a;
    }
    public static void forget(ServerPlayer player) {
        Adventure a = ACTIVE.remove(player.getUUID());
        if (a != null) a.leave();
    }
    /** The last part of the self-test: does Cobblemon have every Pokemon and item that the story uses? */
    public static void compare(net.minecraft.server.MinecraftServer server) {
        var test = GameFile.takeTest();
        World world = GameFile.world();
        if (test == null || world == null) return;
        StringBuilder out = new StringBuilder("\n== Cobblemon ==\n");
        if (Mons.HERE == null) out.append("not installed\n");
        else {
            out.append(test.species.size()).append(" Pokemon used, unknown (national numbers):");
            for (int s : test.species) if (!Mons.HERE.exists(world.book.dex(s))) out.append(' ').append(world.book.dex(s));
            out.append("\n").append(test.items.size()).append(" items used, kept in the story's bag:");
            for (int i : test.items) { Book.Item it = world.book.item(i); if (it.pocket() != 3 && it.pocket() != 5 && Goods.find(it) == null) out.append(' ').append(i); }
            out.append('\n');
        }
        try {
            java.nio.file.Files.writeString(GameFile.report(), out, java.nio.file.StandardOpenOption.APPEND);
        } catch (java.io.IOException e) {
            HoennCraft.LOG.warn("Could not finish the self-test report", e);
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) p.sendSystemMessage(Component.literal("HoennCraft checked the whole story. The report is in your pokemon folder: selftest.txt"));
    }
    public static void serverTick() { if (!ACTIVE.isEmpty() && Mons.HERE != null) Mons.HERE.tick(); }
    /** Settings of Cobblemon that the story needs; before anybody joins, so that everyone gets them. */
    public static void starting() { Mons.names(); }
    public static void clear() { ACTIVE.clear(); CHANGED.clear(); }
    static boolean isStray(Actor actor) {
        Adventure a = ACTIVE.get(actor.owner);
        if (a == null) return true;
        Someone s = a.folk.getOrDefault(actor.map, Map.of()).get(actor.person);
        return s == null || s.body != actor;
    }
    static float yaw(int direction) { return direction == 0 ? 0 : direction == 1 ? 180 : direction == 2 ? 90 : -90; }

    /** What the player was shown last and still has to react to. */
    private String waitingFor = "", said = "";
    private CompoundTag waitingWith;
    private void window(String what, CompoundTag data) {
        waitingFor = what;
        waitingWith = data.copy();
        waitingWith.putBoolean("again", true);
        Net.tell(player, what, data);
    }
    private void answered() { waitingWith = null; }

    /** Where things stood before the running scene, in case the player leaves in the middle of it. */
    private String before;
    private double[] stood;
    /** Has this scene handed out something that cannot be taken back? Is it being finished without anyone watching? */
    private boolean spent, rushing, battling;

    /** Leaving halfway: either the scene starts over next time, or the rest of it happens right now. */
    private void wrapUp() {
        if (script == null) return;
        Script now = script;
        if (!spent && before != null) {
            story = Story.load(before);
            if (stood != null && player.level().dimension() == HoennCraft.HOENN) player.setPos(stood[0], stood[1], stood[2]);
            HoennCraft.LOG.info("Left in the middle of a scene; it will start over");
        } else {
            rushing = true;
            for (int n = 0; n < 20000 && !now.ended(); n++) {
                now.tick();
                if (now.waitsForAnswer()) { boolean won = battling; battling = false; now.resume(won ? 1 : 0); }
            }
            rushing = false;
            HoennCraft.LOG.info("Left in the middle of a scene; the rest of it was skipped");
        }
        script = null;
    }

    /** Who a scene has moved, and where they are now. */
    private void remember() {
        story.standing.clear();
        story.standingOn = story.place;
        for (Someone s : folk.getOrDefault(story.place, Map.of()).values()) if (s.scripted && s.x >= 0 && s.z >= 0) story.standing.put(s.who.id(), s.x << 16 | s.z << 4 | s.facing);
    }
    private void save() { if (script == null && story.place >= 0) remember(); Saves.of(player.server).store(player.getUUID(), story); }
    private void leave() {
        boolean open = waitingWith != null, middle = script != null;
        wrapUp();
        if (middle) Saves.of(player.server).store(player.getUUID(), story); else save();
        saveNow();
        if (open) closeText();
        folk.values().forEach(m -> m.values().forEach(this::vanish));
        folk.clear();
        wild.forEach(r -> { if (r.body.isAlive() && Mons.HERE != null) r.body.discard(); });
        wild.clear();
        if (frozen || dark) { freeze(false); fade(false); }
        script = null;
        question = null;
        challenger = null;
        story.place = -1;
        fresh = true;
        lastX = -9999;
    }

    // ---- every tick ----

    public void outside() { if (story.place >= 0 || !folk.isEmpty()) leave(); }

    public void tick() {
        clock++;
        if (clock == 100) GameFile.entered();
        if (waitingWith != null && clock % 30 == 0 && (Mons.HERE == null || !Mons.HERE.fighting(player))) Net.tell(player, waitingFor, waitingWith);
        if (!welcomed && clock > 40) {
            welcomed = true;
            if (story.started && Mons.HERE != null) Mons.HERE.noStarter(player);
            if (story.started) tell("Welcome back, " + playerName() + "! Your adventure continues: " + story.badges() + (story.badges() == 1 ? " badge" : " badges") + ", $" + story.money + ".");
        }
        if (!book.complete || player.isDeadOrDying()) return;
        if (!story.started) {
            if (!offered && clock > 60) { offered = true; offer(); }
            return;
        }
        World.Cell cell = world.cell(player.getBlockX(), player.getBlockZ());
        if (Mons.HERE != null && Mons.HERE.fighting(player)) return;
        if (script == null && challenger == null && question == null && astray(cell)) return;
        if (cell == null) return;
        if (outcome != 0) { int how = outcome; outcome = 0; if (script != null) script.resume(how); }
        if (script == null && challenger == null && !boat(cell)) return;
        if (cell.map().key() != story.place || warped) enter(cell.map(), warped);
        if (clock % 10 == 0) gather();
        if (self != null) walk(self);
        for (Map<Integer, Someone> m : folk.values()) for (Someone s : m.values()) walk(s);
        if (challenger != null) { approach(); return; }
        if (script != null) {
            Script now = script;
            now.tick();
            if (now.ended() && script == now) finish();
            return;
        }
        if (question != null) return;
        int due = cell.map().events.due(2, story);
        if (due > 0) { start(due, 0); return; }
        if (cell.x() != lastX || cell.z() != lastZ) {
            lastX = cell.x();
            lastZ = cell.z();
            if (story.footsteps == 4 && cell.map().behaviour(lastX, lastZ) == 38 && !laid.containsKey(key(lastX, lastZ))) {
                // Thin ice cracks, and the stairs of the ice gym open once every piece has. Nobody falls through here.
                story.var(ICE_STEPS, story.var(ICE_STEPS) + 1);
                tile(lastX, lastZ, CRACKED_ICE, false);
                player.playNotifySound(SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.4F, 1.4F);
                return;
            }
            for (Events.Trigger t : cell.map().events.triggers) if (t.x() == lastX && t.z() == lastZ) {
                if (t.var() == 0) { new Script(world, story, this, t.script(), 0).runNow(); continue; }
                if (story.var(t.var()) == t.value()) { start(t.script(), 0); return; }
            }
        }
        if (waitChallenge > 0) waitChallenge--;
        else if (clock % 3 == 0 && lookOut(cell)) return;
        for (Map<Integer, Someone> m : folk.values()) for (Someone s : m.values()) live(s);
        push(cell);
        if (down(cell)) return;
        if (clock % 5 == 0) herd();
        if (clock % 30 == 0) nature(cell);
        if (clock % 1200 == 0) save();
    }

    private void start(int at, int person) {
        if (at <= 0) return;
        speaker = person;
        remember();
        before = story.save();
        stood = new double[] {player.getX(), player.getY(), player.getZ()};
        spent = battling = false;
        script = new Script(world, story, this, at, person);
    }
    private void finish() {
        script = null;
        safe = null;
        closeText();
        if (frozen) freeze(false);
        if (dark && !warped) fade(false);
        World.Cell cell = world.cell(player.getBlockX(), player.getBlockZ());
        if (cell != null) { lastX = cell.x(); lastZ = cell.z(); }
        if (story.flag(Story.HAS_DEX) && !story.flag(0x7FF0)) {
            story.flag(0x7FF0, true);
            var dex = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("cobblemon", "pokedex_red"));
            if (dex != net.minecraft.world.item.Items.AIR) player.getInventory().add(new ItemStack(dex));
        }
        waitChallenge = 20;
        save();
        saveNow();
    }
    /** Writes the progress to disk, so it survives whatever happens to the game. */
    private void saveNow() { player.server.overworld().getDataStorage().save(); }

    // ---- beginning ----

    private void offer() {
        if (Mons.HERE == null) {
            player.sendSystemMessage(Component.literal("Install Cobblemon to play the Pokémon Emerald story here. Without it you can still look around."));
            return;
        }
        question("Do you want to play the story of Pokémon Emerald?", List.of("Yes, as a boy", "Yes, as a girl", "Just look around"), r -> {
            if (r == 0 || r == 1) begin(r == 1);
            else tell("All right! To start the story later, press Escape and choose My adventure.");
        });
    }
    /** Has the player been here for a moment, so that the adventure can begin? */
    public boolean settled() { return clock > 20; }
    /** Where to wake up after an accident. */
    public World.Spot refuge() {
        Book.HealPlace h = book.healPlace(story.heal);
        World.Spot at = story.started && book.complete ? world.entrance(h.group(), h.map(), 255, h.x(), h.z()) : null;
        return at == null ? world.start() : at;
    }
    /** What was chosen in the menu when this world was made. */
    public void begin(String start) {
        if (story.started) return;
        if (Mons.HERE == null || !book.complete || start.equals(hoenncraft.PokemonWorld.LOOK)) { offered = start.equals(hoenncraft.PokemonWorld.LOOK); return; }
        question = null;
        closeText();
        if (!start.startsWith(hoenncraft.PokemonWorld.SAVE)) { offered = true; begin(start.equals(hoenncraft.PokemonWorld.GIRL)); return; }
        String file = start.substring(hoenncraft.PokemonWorld.SAVE.length());
        try {
            resume(hoenncraft.core.SaveFile.open(GameFile.folder().resolve(file)));
        } catch (java.io.IOException | RuntimeException e) {
            HoennCraft.LOG.error("Could not continue from {}", file, e);
            tell("Could not continue from " + file + ": " + e.getMessage());
        }
    }
    /** Carries on where a saved game of the real cartridge left off. */
    private void resume(hoenncraft.core.SaveFile save) {
        story = save.story(book);
        offered = welcomed = true;
        Mons.HERE.noStarter(player);
        int lost = Mons.HERE.unpack(player, book, save);
        for (var s : save.bag) stow(s.item(), s.count(), true);
        for (var s : save.stored) stow(s.item(), s.count(), false);
        GameMap m = world.map(save.group, save.map);
        boolean fine = m != null && m.index(save.x, save.z) >= 0 && (m.walkable(save.x, save.z) || m.isOpenWater(save.x, save.z));
        story.place = -1;
        HoennCraft.send(player, player.serverLevel(), fine ? world.spot(m, save.x, save.z) : refuge());
        save();
        saveNow();
        HoennCraft.LOG.info("Continued a saved game: {} badges, {} in the party, {} in the PC, {} unknown, at {}.{} {},{} {}", story.badges(), save.party.size(), save.boxes.size(), lost, save.group, save.map, save.x, save.z, fine);
        tell("Welcome back, " + save.name + "! You have " + story.badges() + (story.badges() == 1 ? " badge" : " badges") + " and $" + story.money + ".");
        if (lost > 0) tell(lost + " of your Pokémon could not be brought along, because Cobblemon does not have them.");
    }
    /** Puts something in the inventory while there is room to spare, and otherwise in the story's own bag. */
    private void stow(int item, int count, boolean hand) {
        int free = 0;
        for (ItemStack s : player.getInventory().items) if (s.isEmpty()) free++;
        if (!hand || free < 8 || !Goods.give(player, book.item(item), count)) story.bag.merge(item, count, Integer::sum);
    }
    private void begin(boolean girl) {
        story.started = welcomed = true;
        story.girl = girl;
        if (Mons.HERE != null) Mons.HERE.noStarter(player);
        new Script(world, story, this, book.newGameScript(), 0).runNow();
        // The game starts inside the moving truck; what happens there only decides which house is yours.
        GameMap truck = world.map(25, 40);
        if (truck != null && !truck.events.triggers.isEmpty()) {
            new Script(world, story, this, truck.events.triggers.get(0).script(), 0).runNow();
            int[] d = story.door;
            if (d[0] >= 0) warp(d[0], d[1], d[2], d[3], d[4]);
        }
        if (!warped) { warped = true; HoennCraft.send(player, player.serverLevel(), world.start()); }
        save();
    }

    // ---- maps ----

    /** Tells the story that the player went through a door by themselves. */
    public void arrived() { warped = true; }
    /** Doors that lead somewhere else each time, such as the way out of a lift. */
    public World.Spot door() { int[] d = story.door; return story.started && d[0] >= 0 ? world.entrance(d[0], d[1], d[2], d[3], d[4]) : null; }
    public boolean held() { return script != null || challenger != null || question != null; }

    /** Has the player only just come into the game? */
    private boolean fresh = true;
    private void enter(GameMap map, boolean throughDoor) {
        boolean back = fresh && story.standingOn == map.key();
        fresh = false;
        warped = false;
        story.place = map.key();
        story.forget();
        story.flag(Story.STRENGTH, false);
        moved.clear();
        habits.clear();
        laid.clear();
        putBack(map);
        int last = story.var(Story.LAST_TALKED);
        quiet = true;
        int[] order = throughDoor ? new int[] {3, 1, 4, 5} : new int[] {3, 1, 5};
        for (int when : order) {
            int at = when == 4 ? map.events.due(4, story) : map.events.scripts[when];
            if (at > 0) new Script(world, story, this, at, 0).runNow();
        }
        quiet = false;
        story.var(Story.LAST_TALKED, last);
        // Everybody who should be here, where they should be.
        Map<Integer, Someone> here = folk.computeIfAbsent(map.key(), k -> new HashMap<>());
        if (throughDoor) { here.values().forEach(this::vanish); here.clear(); }
        fill(map, here);
        for (Events.Person p : map.events.people) if (story.flag(p.flag()) && here.containsKey(p.id())) vanish(here.remove(p.id()));
        moved.forEach((id, at) -> { Someone s = here.get(id); if (s != null) put(s, at[0], at[1]); });
        habits.forEach((id, h) -> { Someone s = here.get(id); if (s != null) { s.habit = h; look(s, book.facing(h)); } });
        if (back) story.standing.forEach((id, at) -> {
            Someone s = here.get(id);
            if (s == null) return;
            put(s, at >> 16, at >> 4 & 0xFFF);
            s.scripted = true;
            look(s, at & 3);
        });
        gather();
        if (dark) fade(false);
        if (map.outdoors && !player.isCreative()) player.fallDistance = 0;
    }

    private void fill(GameMap map, Map<Integer, Someone> here) {
        for (Events.Person p : map.events.people) if (!story.flag(p.flag()) && !here.containsKey(p.id())) here.put(p.id(), make(map, p));
    }
    private Someone make(GameMap map, Events.Person p) {
        Someone s = new Someone(map, p);
        s.x = s.homeX = p.x();
        s.z = s.homeZ = p.z();
        s.habit = p.movement();
        s.facing = book.facing(p.movement());
        s.hidden = p.movement() == 0x4C;
        return s;
    }

    /** Brings the people of nearby maps, and gives a body to those who are close enough to be seen. */
    private void gather() {
        double px = player.getX(), pz = player.getZ();
        for (GameMap m : world.maps) {
            double x0 = m.worldX * 2, z0 = m.worldZ * 2, dx = Math.max(0, Math.max(x0 - px, px - x0 - m.width * 2)), dz = Math.max(0, Math.max(z0 - pz, pz - z0 - m.depth * 2)), far = Math.max(dx, dz);
            Map<Integer, Someone> there = folk.get(m.key());
            if (there == null && far < NEAR && (m.outdoors || m.key() == story.place)) fill(m, folk.computeIfAbsent(m.key(), k -> new HashMap<>()));
            else if (there != null && far > FAR && m.key() != story.place && (script == null || there.values().stream().noneMatch(s -> s.steps >= 0))) { there.values().forEach(this::vanish); folk.remove(m.key()); }
        }
        ServerLevel level = player.serverLevel();
        for (Map<Integer, Someone> m : folk.values()) for (Someone s : m.values()) {
            World.Spot spot = world.spot(s.map, s.x, s.z);
            double far = Math.max(Math.abs(spot.x() - px), Math.abs(spot.z() - pz));
            if (s.body != null && (s.body.isRemoved() || far > FAR || s.body.level() != level)) vanish(s);
            if (s.body == null && far < NEAR && level.hasChunkAt(BlockPos.containing(spot.x(), spot.y(), spot.z()))) embody(s, level, spot);
        }
    }
    private void embody(Someone s, ServerLevel level, World.Spot spot) {
        Actor a = HoennCraft.ACTOR.get().create(level);
        if (a == null) return;
        a.owner = player.getUUID();
        a.map = s.map.key();
        a.person = s.who.id();
        int f = s.who.figure();
        a.figure(f >= 240 ? story.var(0x4010 + f - 240) : f);
        a.hidden(s.hidden || f == BERRY_TREE && !ripe(s.who.sight()));
        a.moveTo(spot.x(), spot.y(), spot.z(), yaw(s.facing), 0);
        a.direction(s.facing);
        s.body = a;
        level.addFreshEntity(a);
    }
    private void vanish(Someone s) {
        if (s == null || s.body == null) return;
        s.body.discard();
        s.body = null;
    }
    private void put(Someone s, int x, int z) {
        s.x = s.homeX = x;
        s.z = s.homeZ = z;
        s.left = 0;
        World.Spot spot = world.spot(s.map, x, z);
        if (s == self) { HoennCraft.send(player, player.serverLevel(), spot); return; }
        if (s.body != null) s.body.teleportTo(spot.x(), spot.y(), spot.z());
    }
    private void look(Someone s, int direction) {
        s.facing = direction;
        if (s == self) step(s, player.getX(), player.getY(), player.getZ(), 0, 0);
        else if (s.body != null) s.body.direction(direction);
    }
    private Someone someone(int id) {
        if (id == PLAYER) {
            if (self != null && self.busy()) return self;
            World.Cell c = world.cell(player.getBlockX(), player.getBlockZ());
            if (c == null) return null;
            self = new Someone(c.map(), new Events.Person(PLAYER, 0, c.x(), c.z(), 3, 0, 0, 0, 0, 0, -1, 0));
            self.x = c.x();
            self.z = c.z();
            self.facing = playerFacing();
            return self;
        }
        Map<Integer, Someone> here = folk.get(named >= 0 ? named : story.place);
        return here == null ? null : here.get(id);
    }
    private Someone standing(GameMap map, int x, int z) {
        for (Someone s : folk.getOrDefault(map.key(), Map.of()).values()) if (s.x == x && s.z == z && !s.hidden) return s;
        return null;
    }
    private boolean free(GameMap map, int x, int z) {
        World.Cell me = world.cell(player.getBlockX(), player.getBlockZ());
        return map.walkable(x, z) && !map.isWarpCell(x, z) && standing(map, x, z) == null && !(me != null && me.map() == map && me.x() == x && me.z() == z);
    }

    // ---- walking ----

    private static final int[] DX = {0, 0, -1, 1}, DZ = {1, -1, 0, 0};

    private void walk(Someone s) {
        if (s.left > 0) {
            s.left--;
            double t = 1 - (double) s.left / s.total;
            if (s.body != null && s.to != null) s.body.setPos(Mth.lerp(t, s.from[0], s.to[0]), Mth.lerp(t, s.from[1], s.to[1]) + Math.sin(t * Math.PI) * s.hop, Mth.lerp(t, s.from[2], s.to[2]));
            if (s.left > 0) return;
            if (s.body != null) s.body.emote(0);
            if (s == self && s.to != null && player.distanceToSqr(s.to[0], s.to[1], s.to[2]) > 0.3) player.connection.teleport(s.to[0], s.to[1], s.to[2], yaw(s.facing), player.getXRot());
            s.to = null;
        }
        if (s.goal >= 0) { s.goal = -1; return; }
        for (int n = 0; n < 40 && s.steps >= 0 && s.left == 0; n++) {
            int what = s.map.events.step(s.steps++);
            if (what >= 254) { s.steps = -1; return; }
            act(s, what);
        }
    }

    /** One of the game's own steps. */
    private void act(Someone s, int what) {
        if (what < 4) turn(s, what);
        else if (what < 8) go(s, what - 4, 1, 12, 0);
        else if (what < 12) go(s, what - 8, 1, 7, 0);
        else if (what < 16) go(s, what - 12, 2, 10, 1);
        else if (what < 21) { s.lag += 1 << what - 16; if (s.lag >= 3) { pause(s, s.lag / 3); s.lag %= 3; } }
        else if (what < 25) go(s, what - 21, 1, 4, 0);
        else if (what < 41) { turn(s, (what - 25) % 4); pause(s, new int[] {10, 6, 3, 2}[(what - 25) / 4]); }
        else if (what < 57) go(s, (what - 41) % 4, 1, what < 45 || what >= 53 ? 4 : 3, 0);
        else if (what >= 0x3A && what < 0x3E) go(s, what - 0x3A, 1, 8, 0.6);
        else if (what == 0x3E) turn(s, towards(s));
        else if (what == 0x3F) turn(s, towards(s) ^ 1);
        else if (what == 0x40) s.locked = true;
        else if (what == 0x41) s.locked = false;
        else if (what >= 0x42 && what < 0x46) go(s, what - 0x42, 1, 7, 0.6);
        else if (what >= 0x46 && what < 0x4E) { turn(s, (what - 0x46) % 4); hop(s); }
        else if (what == 0x4E) turn(s, book.facing(s.who.movement()));
        else if (what == 0x54 || what == 0x55) hide(s, what == 0x54);
        else if (what >= 0x56 && what <= 0x58) { if (s.body != null) s.body.emote(what - 0x55); pause(s, 16); }
        else if (what == 0x5A || what == 0x5B) { sound(0, false); pause(s, 6); hide(s, true); }
        else if (what >= 0x8C && what < 0x94) {
            int k = (what - 0x8C) % 4;
            s.facing = k < 2 ? 1 : 0;
            to(s, s.x + (k % 2 == 0 ? -1 : 1), s.z + (k < 2 ? -1 : 1), what < 0x90 ? 7 : 12, 0);
        }
    }
    private void turn(Someone s, int direction) { if (!s.locked) look(s, direction); }
    private void pause(Someone s, int ticks) { s.left = s.total = Math.max(1, ticks); s.to = null; }
    private void hop(Someone s) { double[] at = where(s); s.from = at; s.to = at; s.hop = 0.6; s.left = s.total = 7; if (s == self) step(s, at[0], at[1], at[2], 7, 0.6); }
    private void go(Someone s, int direction, int tiles, int ticks, double hop) { turn(s, direction); to(s, s.x + DX[direction] * tiles, s.z + DZ[direction] * tiles, ticks, hop); }
    private double[] where(Someone s) {
        if (s == self) return new double[] {player.getX(), player.getY(), player.getZ()};
        if (s.body != null) return new double[] {s.body.getX(), s.body.getY(), s.body.getZ()};
        World.Spot p = world.spot(s.map, s.x, s.z);
        return new double[] {p.x(), p.y(), p.z()};
    }
    private void to(Someone s, int x, int z, int ticks, double hop) {
        s.from = where(s);
        s.x = x;
        s.z = z;
        World.Spot p = world.spot(s.map, x, z);
        // Off the edge of the map the ground belongs to the neighbour.
        World.Cell c = world.beyond(s.map, x, z);
        if (c == null) c = world.cell((int) Math.floor(p.x()), (int) Math.floor(p.z()));
        if (c != null && c.map() != s.map) p = world.spot(c.map(), c.x(), c.z());
        s.to = new double[] {p.x(), p.y(), p.z()};
        s.hop = hop;
        s.left = s.total = ticks;
        if (s == self) step(s, p.x(), p.y(), p.z(), ticks, hop);
    }
    /** The player's own game moves the player, or it would stutter. */
    private void step(Someone s, double x, double y, double z, int ticks, double hop) {
        CompoundTag t = new CompoundTag();
        t.putDouble("x", x);
        t.putDouble("y", y);
        t.putDouble("z", z);
        t.putInt("ticks", ticks);
        t.putDouble("hop", hop);
        t.putFloat("yaw", yaw(s.facing));
        t.putBoolean("turn", !s.locked);
        Net.tell(player, "walk", t);
    }
    private void hide(Someone s, boolean hidden) {
        s.hidden = hidden;
        if (s == self) player.setInvisible(hidden);
        else if (s.body != null) s.body.hidden(hidden);
    }
    private int towards(Someone s) {
        double dx = player.getX() - (s.map.worldX + s.x) * 2 - 1, dz = player.getZ() - (s.map.worldZ + s.z) * 2 - 1;
        return Math.abs(dx) > Math.abs(dz) ? dx < 0 ? 2 : 3 : dz < 0 ? 1 : 0;
    }

    /** What people do by themselves. */
    private void live(Someone s) {
        if (s.busy() || s.body == null || s.hidden) return;
        var random = player.getRandom();
        int h = s.habit;
        if (h == 0x17 || h == 0x18) { if (clock % 24 == s.who.id() % 24) look(s, new int[][] {{3, 2, 0, 1}, {2, 3, 1, 0}}[h - 0x17][s.facing]); return; }
        if (random.nextInt(50) != 0) return;
        int[] ways = switch (h) {
            case 1, 2 -> new int[] {0, 1, 2, 3};
            case 3, 4, 0x0D, 0x19, 0x1A -> new int[] {0, 1};
            case 5, 6, 0x0E, 0x1B, 0x1C -> new int[] {2, 3};
            case 0x0F -> new int[] {1, 2}; case 0x10 -> new int[] {1, 3}; case 0x11 -> new int[] {0, 2}; case 0x12 -> new int[] {0, 3};
            case 0x13 -> new int[] {0, 1, 2}; case 0x14 -> new int[] {0, 1, 3}; case 0x15 -> new int[] {1, 2, 3}; case 0x16 -> new int[] {0, 2, 3};
            default -> h >= 0x1D && h <= 0x34 ? new int[] {0, 1, 2, 3} : null;
        };
        if (ways == null) return;
        int d = ways[random.nextInt(ways.length)], x = s.x + DX[d], z = s.z + DZ[d];
        look(s, d);
        boolean walks = h >= 2 && h <= 6 || h >= 0x19 && h <= 0x34;
        if (walks && Math.abs(x - s.homeX) <= Math.max(1, s.who.rangeX()) && Math.abs(z - s.homeZ) <= Math.max(1, s.who.rangeZ()) && free(s.map, x, z)) { to(s, x, z, 9, 0); s.goal = 1; }
    }

    // ---- meeting people ----

    void talk(int map, int id) {
        if (!story.started || held() || Mons.HERE != null && Mons.HERE.fighting(player)) return;
        World.Cell cell = world.cell(player.getBlockX(), player.getBlockZ());
        if (cell == null) return;
        if (map != story.place) {
            if (cell.map().key() != map) return;
            enter(cell.map(), false);
        }
        Someone s = someone(id);
        if (s == null || s.hidden) return;
        s.left = 0;
        s.steps = -1;
        if (s.who.figure() == BERRY_TREE) { berries(s); return; }
        start(s.who.script(), id);
    }

    /** Looking at something that is not a person: a sign, a computer, or somebody behind a counter. */
    public boolean use(BlockPos pos) {
        if (!story.started) return false;
        if (held()) return true;
        World.Cell c = world.cell(pos.getX(), pos.getZ());
        if (c == null || c.map().key() != story.place) return false;
        GameMap m = c.map();
        int f = playerFacing(), what = m.behaviour(c.x(), c.z());
        if (what == 128) {
            Someone s = standing(m, c.x() + DX[f], c.z() + DZ[f]);
            if (s != null) { talk(m.key(), s.who.id()); return true; }
        }
        for (Events.Sign s : m.events.signs) if (s.x() == c.x() && s.z() == c.z()) {
            if (s.item() > 0) {
                if (story.flag(s.flag())) return false;
                story.flag(s.flag(), true);
                give(s.item(), 1);
                sound(0, true);
                tell("You found one " + book.item(s.item()).name() + "!");
                return true;
            }
            if (s.script() > 0) { start(s.script(), 0); return true; }
        }
        if (what == 131 && Mons.HERE != null) { Mons.HERE.openStorage(player); return true; }
        int furniture = book.furnitureScript(what);
        if (furniture > 0) { start(furniture, 0); return true; }
        return false;
    }

    /** Trainers who can see you come over. */
    private boolean lookOut(World.Cell me) {
        if (Mons.HERE == null || Mons.HERE.able(player) == 0) return false;
        for (Someone s : folk.getOrDefault(story.place, Map.of()).values()) {
            if (s.who.trainerType() == 0 || s.who.sight() == 0 || s.body == null || s.hidden || s.left > 0) continue;
            int id = s.map.events.challenge(s.who.script());
            if (id == 0 || story.beaten(id)) continue;
            Book.Trainer t = book.trainer(id);
            if (t == null || t.pair() && Mons.HERE.able(player) < 2) continue;
            for (int d = 0; d < 4; d++) {
                if (d != s.facing && s.who.trainerType() == 1) continue;
                for (int n = 1; n <= s.who.sight(); n++) {
                    int x = s.x + DX[d] * n, z = s.z + DZ[d] * n;
                    if (x == me.x() && z == me.z()) {
                        look(s, d);
                        challenger = s;
                        s.body.emote(1);
                        player.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.NEUTRAL, 1, 1.4F);
                        pause(s, 16);
                        freeze(true);
                        return true;
                    }
                    if (!s.map.walkable(x, z) || standing(s.map, x, z) != null) break;
                }
            }
        }
        return false;
    }
    private void approach() {
        Someone s = challenger;
        if (s.left > 0) return;
        World.Cell me = world.cell(player.getBlockX(), player.getBlockZ());
        int far = me == null || me.map() != s.map ? 0 : Math.abs(me.x() - s.x) + Math.abs(me.z() - s.z);
        if (far > 1 && far < 20) { to(s, s.x + DX[s.facing], s.z + DZ[s.facing], 7, 0); return; }
        challenger = null;
        start(s.who.script(), s.who.id());
    }

    // ---- nature ----

    private boolean ripe(int tree) { return story.trees.getOrDefault(tree, 0) > 0 && story.picked.getOrDefault(tree, -9) < (int) day(); }
    private void berries(Someone s) {
        int tree = s.who.sight();
        if (!ripe(tree)) return;
        int berry = story.trees.get(tree), n = 2 + player.getRandom().nextInt(2);
        story.picked.put(tree, (int) day());
        give(Book.FIRST_BERRY + berry - 1, n);
        hide(s, true);
        tell("You picked " + n + " " + book.berry(berry) + " BERRIES! They will grow back tomorrow.");
    }

    /** Boulders give way once you have been told how. */
    private void push(World.Cell me) {
        if (!story.flag(Story.STRENGTH)) return;
        int d = playerFacing();
        Someone s = standing(me.map(), me.x() + DX[d], me.z() + DZ[d]);
        if (s == null || s.who.figure() != BOULDER || s.busy() || s.body == null || s.body.distanceToSqr(player) > 3.4) { pushing = 0; return; }
        if (++pushing < 8 || !free(s.map, s.x + DX[d], s.z + DZ[d])) return;
        pushing = 0;
        to(s, s.x + DX[d], s.z + DZ[d], 8, 0);
        s.goal = 1;
    }

    private static final int ICE_STEPS = 0x4022, CRACKED_ICE = 0x20E, HM_DIVE = Book.FIRST_HM + 7, CRACKED_FLOOR = 210;
    private static long key(int x, int z) { return (long) x << 32 | z; }
    private boolean canDive() { return story.flag(Story.BADGES + 6) && (story.bag.containsKey(HM_DIVE) || Mons.HERE != null && Mons.HERE.knows(player, 291) < 6); }
    /** Sneaking takes you down: under water where the sea is deep, back up from there, and through a cracked floor. */
    private boolean down(World.Cell cell) {
        boolean pressed = player.isShiftKeyDown() && !sneaking;
        sneaking = player.isShiftKeyDown();
        GameMap m = cell.map();
        if (story.footsteps == 7 && story.hole != null && m.behaviour(cell.x(), cell.z()) == CRACKED_FLOOR) {
            if (!pressed) { if (clock % 40 == 0) hint("The floor is cracked. Sneak to break through it."); return false; }
            int[] h = story.hole;
            warp(h[0], h[1], h[2], h[3] < 0 ? cell.x() : h[3], h[4] < 0 ? cell.z() : h[4]);
            return true;
        }
        if (!m.divable(cell.x(), cell.z()) || !canDive()) return false;
        GameMap.Link to = m.under();
        if (to == null && story.dive == null && m.events.scripts[6] > 0) new Script(world, story, this, m.events.scripts[6], 0).runNow();
        if (to == null && story.dive == null) return false;
        if (!pressed) { if (clock % 40 == 0 && diveHint++ < 12) hint(m.underwater() ? "Sneak to come back up." : "The sea is deep here. Sneak to dive."); return false; }
        diveHint = 0;
        if (to != null) warp(to.group(), to.map(), 255, cell.x(), cell.z());
        else warp(story.dive[0], story.dive[1], story.dive[2], story.dive[3], story.dive[4]);
        return true;
    }
    private void hint(String text) { player.displayClientMessage(Component.literal(text), true); }

    private boolean canSurf() { return story.flag(Story.BADGES + 4) && (story.bag.containsKey(HM_SURF) || Mons.HERE != null && Mons.HERE.knows(player, 57) < 6); }
    /** Water is the edge of the world until you can surf. @return false when the player was just put back */
    private boolean boat(World.Cell cell) {
        if (!cell.map().isOpenWater(cell.x(), cell.z()) || player.isCreative() || warped) {
            if (player.onGround()) { dry = true; dryX = player.getX(); dryY = player.getY(); dryZ = player.getZ(); }
            return true;
        }
        if (canSurf() || !dry || player.distanceToSqr(dryX, dryY, dryZ) > 900) return true;
        player.connection.teleport(dryX, dryY, dryZ, player.getYRot(), player.getXRot());
        player.displayClientMessage(Component.literal("The water is deep. You need SURF and five badges to cross it."), true);
        return false;
    }

    /** Wild Pokemon in the grass, in caves and on the water, as listed for this map. */
    private void nature(World.Cell me) {
        if (Mons.HERE == null || Mons.HERE.size(player) == 0) return;
        for (Iterator<Roamer> i = wild.iterator(); i.hasNext(); ) {
            Entity e = i.next().body;
            if (!e.isAlive()) i.remove();
            else if (e.distanceToSqr(player) > 60 * 60) { if (!Mons.HERE.fighting(player)) e.discard(); i.remove(); }
        }
        Book.Habitat h = book.habitat(me.map().group, me.map().num);
        if (h == null || wild.size() >= 7) return;
        var random = player.getRandom();
        java.util.BitSet near = near(me);
        for (int tries = 0; tries < 40; tries++) {
            int x = me.x() + random.nextInt(25) - 12, z = me.z() + random.nextInt(25) - 12;
            int at = me.map().index(x, z);
            if (Math.abs(x - me.x()) + Math.abs(z - me.z()) < 4 || at < 0 || !near.get(at)) continue;
            boolean land = me.map().wildLand(x, z), sea = me.map().wildSea(x, z);
            List<Book.Wild> list = land ? h.land() : sea ? h.water() : List.of();
            if (list.isEmpty()) continue;
            Book.Wild w = pick(list);
            World.Spot spot = world.spot(me.map(), x, z);
            if (!player.serverLevel().hasChunkAt(BlockPos.containing(spot.x(), spot.y(), spot.z()))) continue;
            Entity e = Mons.HERE.spawn(player.serverLevel(), spot.x(), spot.y(), spot.z(), book.dex(w.species()), w.low() + random.nextInt(w.high() - w.low() + 1));
            if (e == null) return;
            // Too big for this spot, or half inside a rock.
            if (!e.level().noCollision(e, e.getBoundingBox().move(0, 0.1, 0).deflate(0.05))) { e.discard(); continue; }
            wild.add(new Roamer(e, me.map(), sea, spot));
            return;
        }
    }
    /** Every cell of this map around the player that one can get to from here. */
    private java.util.BitSet near(World.Cell me) {
        GameMap m = me.map();
        java.util.BitSet seen = new java.util.BitSet();
        ArrayDeque<Integer> todo = new ArrayDeque<>();
        int start = m.index(me.x(), me.z());
        seen.set(start);
        todo.add(start);
        while (!todo.isEmpty()) {
            int i = todo.poll(), x = i % m.width, z = i / m.width;
            for (int k = 0; k < 4; k++) {
                int j = m.index(x + DX[k], z + DZ[k]);
                if (j < 0 || seen.get(j) || Math.abs(x + DX[k] - me.x()) > 13 || Math.abs(z + DZ[k] - me.z()) > 13) continue;
                if (m.isWarpCell(x + DX[k], z + DZ[k]) || !World.crosses(m, i, m, j, k)) continue;
                seen.set(j);
                todo.add(j);
            }
        }
        return seen;
    }
    /** Is a wild Pokemon still on its own map, on the kind of ground it lives on, and not up on a roof? */
    private boolean belongs(Roamer r) {
        World.Cell c = world.cell(r.body.getBlockX(), r.body.getBlockZ());
        if (c == null || c.map() != r.map || c.map().isWarpCell(c.x(), c.z())) return false;
        if (r.sea ? !c.map().swims(c.x(), c.z()) : c.map().isOpenWater(c.x(), c.z()) || !c.map().walkable(c.x(), c.z())) return false;
        double up = r.body.getY() - World.groundHeight(c.map(), c.x(), c.z());
        return up > (r.sea ? -12 : -1) && up < 4.5;
    }
    /** Wild Pokemon that got somewhere they do not belong go back to where they were. */
    private void herd() {
        for (Roamer r : wild) {
            if (!r.body.isAlive()) continue;
            if (belongs(r)) { if (r.body.onGround() || r.body.isInWater()) { r.x = r.body.getX(); r.y = r.body.getY(); r.z = r.body.getZ(); } continue; }
            r.body.teleportTo(r.x, r.y, r.z);
            r.body.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            if (r.body instanceof net.minecraft.world.entity.Mob m) m.getNavigation().stop();
        }
    }
    /** For the tests: how many wild Pokemon there are, and how many of them are out of bounds. */
    public String wildlife() { return wild.size() + " wild, " + wild.stream().filter(r -> r.body.isAlive() && !belongs(r)).count() + " out of bounds"; }

    private double[] safe;
    private int astray;
    /** The invisible walls keep everybody in. Should somebody still get out, by a horse or an ender pearl, they are put back. */
    private boolean astray(World.Cell c) {
        if (player.isCreative() || player.isSpectator() || warped) { astray = 0; safe = null; return false; }
        int put = c == null ? 0 : laid.getOrDefault(key(c.x(), c.z()), 0), i = c == null ? -1 : c.map().index(c.x(), c.z());
        boolean fine = c != null && (World.passable(c.map(), i) || c.map().isWarpCell(c.x(), c.z()) || put != 0 && put < 0x400);
        if (fine) {
            astray = 0;
            if (player.onGround() || player.isInWater()) safe = new double[] {player.getX(), player.getY(), player.getZ()};
            return false;
        }
        if (safe == null || ++astray < 10) return false;
        astray = 0;
        player.stopRiding();
        player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        player.connection.teleport(safe[0], safe[1], safe[2], player.getYRot(), player.getXRot());
        player.resetFallDistance();
        return true;
    }
    private Book.Wild pick(List<Book.Wild> all) {
        int n = player.getRandom().nextInt(all.stream().mapToInt(Book.Wild::chance).sum());
        for (Book.Wild w : all) if ((n -= w.chance()) < 0) return w;
        return all.get(0);
    }

    // ---- answers from the player ----

    void reply(String what, int number, String text) {
        switch (what) {
            case "read" -> { unread = false; answered(); }
            case "answer" -> {
                answered();
                if (question != null) { IntConsumer q = question; question = null; q.accept(number); }
                else if (script != null) script.resume(number);
            }
            case "name" -> {
                if (script == null || !script.waitsForAnswer()) return;
                answered();
                if (!text.isBlank()) nickname(story.var(0x8004), text.strip());
                script.resume(0);
            }
            case "buy" -> trade(number, text, true);
            case "sell" -> trade(number, text, false);
            case "done" -> { answered(); if (script != null) script.resume(0); }
            case "menu" -> menu();
            case "use" -> useItem(number);
            case "story" -> { if (!story.started) offer(); }
            default -> { }
        }
    }

    private List<Integer> goods = List.of();
    private void trade(int id, String amount, boolean buying) {
        int n;
        try { n = Mth.clamp(Integer.parseInt(amount), 1, 64); } catch (NumberFormatException e) { return; }
        Book.Item it = book.item(id);
        if (script == null || goods.isEmpty() || it.price() == 0) return;
        if (buying) {
            if (!goods.contains(id) || story.money < it.price() * n) return;
            story.money -= it.price() * n;
            give(id, n);
        } else if (take(id, n)) story.money += it.price() / 2 * n;
        player.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.6F, 1);
        shopWindow();
    }
    private void shopWindow() {
        CompoundTag t = new CompoundTag();
        ListTag list = new ListTag();
        for (int id : goods) list.add(line(id, book.item(id).price(), has(id, 1) ? Goods.count(player, book.item(id)) + story.bag.getOrDefault(id, 0) : 0));
        t.put("goods", list);
        ListTag own = new ListTag();
        for (int id = 1; id < 260; id++) {
            Book.Item it = book.item(id);
            int n = it.price() == 0 ? 0 : Goods.count(player, it) + story.bag.getOrDefault(id, 0);
            if (n > 0) own.add(line(id, it.price() / 2, n));
        }
        t.put("own", own);
        t.putInt("money", story.money);
        window("shop", t);
    }
    private CompoundTag line(int id, int price, int count) {
        CompoundTag t = new CompoundTag();
        t.putInt("id", id);
        t.putString("name", book.item(id).name() + (book.taughtBy(id) > 0 ? " " + book.move(book.taughtBy(id)) : ""));
        t.putString("about", book.item(id).about());
        t.putInt("price", price);
        t.putInt("count", count);
        t.putString("item", Goods.picture(book.item(id)));
        return t;
    }
    private void menu() {
        CompoundTag t = new CompoundTag();
        t.putBoolean("started", story.started);
        t.putBoolean("ready", Mons.HERE != null);
        t.putInt("money", story.money);
        t.putInt("badges", story.badges());
        ListTag list = new ListTag();
        story.bag.forEach((id, n) -> list.add(line(id, 0, n)));
        t.put("bag", list);
        Net.tell(player, "menu", t);
    }
    private void useItem(int id) {
        if (held() || !story.bag.containsKey(id)) return;
        int move = book.taughtBy(id);
        if (move == 0 && Goods.find(book.item(id)) != null) {
            int n = Math.min(64, story.bag.get(id));
            if (player.getInventory().getFreeSlot() < 0) { tell("Your inventory is full."); return; }
            if (!Goods.give(player, book.item(id), n)) return;
            story.bag.merge(id, -n, (a, b) -> a + b <= 0 ? null : a + b);
            tell("You took " + n + " " + book.item(id).name() + " out of your bag.");
            save();
            return;
        }
        if (move == 0 || Mons.HERE == null || Mons.HERE.size(player) == 0) { tell("This isn't the time to use that!"); return; }
        List<String> names = new ArrayList<>();
        for (int i = 0; i < Mons.HERE.size(player); i++) names.add(Mons.HERE.name(player, i));
        question("Who should learn " + book.move(move) + "?", names, r -> {
            if (r < 0) return;
            if (!Mons.HERE.teach(player, r, move)) { tell("That didn't work."); return; }
            tell(names.get(r) + " learned " + book.move(move) + "! You can swap its moves in its summary.");
            if (id < Book.FIRST_HM) story.bag.merge(id, -1, (a, b) -> a + b <= 0 ? null : a + b);
        });
    }
    private void question(String text, List<String> answers, IntConsumer then) { ask(text, answers, true); question = then; }
    private void tell(String text) { player.displayClientMessage(Component.literal(text), false); }

    // ---- the stage ----

    @Override public String playerName() { return player.getGameProfile().getName(); }
    @Override public void say(String text) {
        if (quiet || rushing) return;
        CompoundTag t = new CompoundTag();
        t.putString("text", text);
        Someone who = speaking();
        if (who != null) {
            double[] at = where(who);
            t.putDouble("x", at[0]);
            t.putDouble("y", at[1] + (who.who.figure() == 59 ? 0.3 : 1.45));
            t.putDouble("z", at[2]);
        }
        unread = true;
        said = text;
        window("say", t);
    }
    /** Who the text belongs to: the one that was spoken to, or in a scene the one who moved last. */
    private Someone speaking() {
        if (script == null) return null;
        Someone s = speaker > 0 && speaker != PLAYER ? someone(speaker) : null;
        return s == null || s.hidden || s.map.key() != story.place || player.distanceToSqr(where(s)[0], where(s)[1], where(s)[2]) > 24 * 24 ? null : s;
    }
    @Override public boolean read() { return !unread; }
    @Override public void closeText() { unread = false; answered(); if (!quiet) Net.tell(player, "close", new CompoundTag()); }
    @Override public void ask(String text, List<String> answers, boolean canCancel) {
        battling = false;
        if (rushing) return;
        CompoundTag t = new CompoundTag();
        if (text != null) t.putString("text", text);
        ListTag list = new ListTag();
        for (String a : answers) list.add(StringTag.valueOf(a));
        t.put("answers", list);
        t.putBoolean("cancel", canCancel);
        window("ask", t);
        if (text == null && !said.isEmpty()) waitingWith.putString("text", said.substring(said.lastIndexOf('\f') + 1));
    }
    @Override public void askStarter(String text, List<String> names, int[] species) {
        battling = false;
        if (rushing) return;
        CompoundTag t = new CompoundTag();
        ListTag list = new ListTag();
        for (String a : names) list.add(StringTag.valueOf(a));
        t.put("answers", list);
        t.putIntArray("numbers", java.util.Arrays.stream(species).map(book::dex).toArray());
        window("starter", t);
    }
    @Override public void askName(String title) { battling = false; if (rushing) return; CompoundTag t = new CompoundTag(); t.putString("text", title); window("name", t); }
    @Override public void freeze(boolean on) {
        if (quiet) return;
        frozen = on;
        CompoundTag t = new CompoundTag();
        t.putBoolean("on", on);
        Net.tell(player, "freeze", t);
    }
    @Override public void fade(boolean on) {
        if (quiet) return;
        dark = on;
        CompoundTag t = new CompoundTag();
        t.putBoolean("on", on);
        Net.tell(player, "fade", t);
    }
    @Override public void sound(int id, boolean fanfare) {
        if (quiet) return;
        if (fanfare) player.playNotifySound(SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.5F, 1.2F);
        else if (id == 0) player.playNotifySound(SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, 0.8F, 1);
    }
    @Override public void cry(int species) { }

    private int named = -1;
    @Override public void on(int map) { named = map; }
    @Override public void move(int person, int steps) {
        if (person != PLAYER) speaker = person;
        Someone s = someone(person);
        if (s == null || steps < 0 || rushing) return;
        s.left = 0;
        s.goal = -1;
        s.steps = steps;
        s.scripted = true;
        if (s != self && s.body != null) { World.Spot p = world.spot(s.map, s.x, s.z); s.body.setPos(p.x(), p.y(), p.z()); }
    }
    @Override public boolean moving(int person) {
        if (rushing) return false;
        if (person == PLAYER) return self != null && self.busy();
        Someone s = someone(person);
        return s != null && s.busy();
    }
    @Override public void face(int person, int direction) { Someone s = someone(person); if (s != null) look(s, direction); }
    @Override public void facePlayer(int person) { if (person != PLAYER) speaker = person; Someone s = someone(person); if (s != null && s != self) look(s, towards(s)); }
    @Override public void show(int person, boolean visible) { Someone s = someone(person); if (s != null) hide(s, !visible); }
    @Override public void add(int person) {
        GameMap m = map();
        if (m == null || someone(person) != null) return;
        for (Events.Person p : m.events.people) if (p.id() == person) {
            Someone s = make(m, p);
            int[] at = moved.get(person);
            if (at != null) { s.x = s.homeX = at[0]; s.z = s.homeZ = at[1]; }
            if (habits.containsKey(person)) { s.habit = habits.get(person); s.facing = book.facing(s.habit); }
            folk.computeIfAbsent(m.key(), k -> new HashMap<>()).put(person, s);
            gather();
        }
    }
    @Override public void remove(int person) {
        Map<Integer, Someone> here = folk.get(named >= 0 ? named : story.place);
        if (here != null) vanish(here.remove(person));
    }
    @Override public void place(int person, int x, int z, boolean forGood) {
        if (forGood) moved.put(person, new int[] {x, z});
        Someone s = someone(person);
        if (s != null && !(forGood && !quiet)) { put(s, x, z); s.scripted = true; }
    }
    @Override public void habit(int person, int movement) {
        habits.put(person, movement);
        Someone s = someone(person);
        if (s != null && s != self) { s.habit = movement; look(s, book.facing(movement)); }
    }
    private GameMap map() { int at = named >= 0 ? named : story.place; return at < 0 ? null : world.map(at >> 8, at & 255); }
    @Override public int flagOf(int person) {
        GameMap m = map();
        if (m != null) for (Events.Person p : m.events.people) if (p.id() == person) return p.flag();
        return 0;
    }
    private World.Cell cell() { return world.cell(player.getBlockX(), player.getBlockZ()); }
    @Override public int playerX() { World.Cell c = cell(); return c == null ? 0 : c.x(); }
    @Override public int playerZ() { World.Cell c = cell(); return c == null ? 0 : c.z(); }
    @Override public int playerFacing() {
        float y = Mth.wrapDegrees(player.getYRot());
        return y > -45 && y <= 45 ? 0 : y > 45 && y <= 135 ? 2 : y > -135 && y <= -45 ? 3 : 1;
    }

    @Override public void warp(int group, int map, int door, int x, int z) {
        World.Spot to = world.entrance(group, map, door, x, z);
        if (to == null) { log("no way to " + group + "." + map); return; }
        if (door == 255 && x >= 0 && z >= 0) { GameMap m = world.map(group, map); to = world.spot(m, x, z); }
        self = null;
        dry = false;
        if (rushing) { player.setPos(to.x(), to.y(), to.z()); return; }
        warped = true;
        HoennCraft.send(player, player.serverLevel(), to);
    }
    @Override public void tile(int x, int z, int id, boolean solid) {
        GameMap m = map();
        if (m == null) return;
        laid.put(key(x, z), id | (solid ? 0x400 : 0));
        for (int q = 0; q < 4; q++) column(m, x, z, q, world.replaced(m, x, z, id, solid, q >> 1, q & 1));
        CHANGED.computeIfAbsent(m.key(), k -> new HashSet<>()).add((long) x << 32 | z);
    }
    /** Is there a door here right now? Scripts can open new ones. */
    public boolean doorAt(int blockX, int blockZ) {
        World.Cell c = world.cell(blockX, blockZ);
        Integer now = c == null || c.map().key() != story.place ? null : laid.get(key(c.x(), c.z()));
        return now == null ? world.isWarp(blockX, blockZ) : c.map().isWarpTile(now) && world.destination(blockX, blockZ) != null;
    }
    @Override public int tileAt(int x, int z) {
        GameMap m = map();
        return m == null ? 0 : laid.getOrDefault(key(x, z), m.tile(x, z)) & 0x3FF;
    }
    private void putBack(GameMap m) {
        Set<Long> cells = CHANGED.remove(m.key());
        if (cells != null) for (long c : cells) for (int q = 0; q < 4; q++) {
            int x = (int) (c >> 32), z = (int) c;
            column(m, x, z, q, world.column((m.worldX + x) * 2 + (q >> 1), (m.worldZ + z) * 2 + (q & 1)));
        }
    }
    private void column(GameMap m, int x, int z, int q, String[] want) {
        ServerLevel level = player.serverLevel();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int top = world.groundHeight(m, x, z);
        for (int y = top; y < Math.min(want.length, top + 12); y++) {
            pos.set((m.worldX + x) * 2 + (q >> 1), y, (m.worldZ + z) * 2 + (q & 1));
            BlockState state = HoennGenerator.state(want[y]);
            if (level.getBlockState(pos) != state) level.setBlock(pos, state, 2);
        }
    }

    @Override public boolean give(int item, int count) {
        if (item <= 0) return false;
        spent = true;
        Book.Item it = book.item(item);
        if (!Goods.give(player, it, count)) story.bag.merge(item, count, Integer::sum);
        return true;
    }
    @Override public boolean take(int item, int count) {
        if (story.bag.getOrDefault(item, 0) >= count) { story.bag.merge(item, -count, (a, b) -> a + b <= 0 ? null : a + b); return true; }
        return Goods.take(player, book.item(item), count);
    }
    @Override public boolean has(int item, int count) { return story.bag.getOrDefault(item, 0) >= count || Goods.count(player, book.item(item)) >= Math.max(1, count); }
    @Override public void shop(List<Integer> items) { battling = false; if (rushing) return; goods = items; closeText(); shopWindow(); }

    @Override public int partySize() { return Mons.HERE == null ? 0 : Mons.HERE.size(player); }
    @Override public int ableToFight() { return Mons.HERE == null ? 0 : Mons.HERE.able(player); }
    @Override public void heal() { if (Mons.HERE != null) Mons.HERE.heal(player); player.heal(player.getMaxHealth()); }
    @Override public int givePokemon(int species, int level, int item, boolean egg) {
        if (Mons.HERE == null) return 2;
        spent = true;
        var held = item == 0 ? null : Goods.find(book.item(item));
        boolean room = Mons.HERE.size(player) < 6;
        if (!Mons.HERE.give(player, book.dex(species), level, held == null ? ItemStack.EMPTY : new ItemStack(held), null)) return 2;
        return room ? 0 : 1;
    }
    @Override public int slotWithMove(int move) {
        if (Mons.HERE == null || Mons.HERE.size(player) == 0) return 6;
        // Owning the HM is enough; nobody has to waste a move on it.
        for (int hm = Book.FIRST_HM; hm <= Book.LAST_HM; hm++) if (story.bag.containsKey(hm) && book.taughtBy(hm) == move) return 0;
        return Mons.HERE.knows(player, move);
    }
    @Override public int speciesAt(int slot) { return Mons.HERE == null ? 0 : book.speciesOf(Mons.HERE.number(player, slot)); }
    @Override public String nameAt(int slot) { return Mons.HERE == null ? "?" : Mons.HERE.name(player, slot); }
    @Override public void storage() { closeText(); if (Mons.HERE != null) Mons.HERE.openStorage(player); }
    @Override public void choosePokemon() {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < partySize(); i++) names.add(nameAt(i));
        ask("Which Pokémon?", names, true);
    }
    @Override public void trade(int slot, Book.Trade t) {
        if (Mons.HERE == null) return;
        spent = true;
        int level = 20;
        Mons.HERE.remove(player, slot);
        Mons.HERE.give(player, book.dex(t.gives()), level, ItemStack.EMPTY, t.nickname());
    }
    @Override public void nickname(int slot, String name) { if (Mons.HERE != null) Mons.HERE.rename(player, slot, name); }

    @Override public void fight(Book.Trainer trainer) {
        battling = true;
        if (rushing) return;
        Script now = script;
        Someone s = now == null ? null : someone(story.var(Story.LAST_TALKED));
        closeText();
        if (Mons.HERE == null || !Mons.HERE.fight(player, book, trainer, s == null ? null : s.body, how -> over(now, how))) outcome = 4;
    }
    @Override public void fightWild(int species, int level, int item) {
        battling = true;
        if (rushing) return;
        Script now = script;
        closeText();
        if (dark) fade(false);
        if (Mons.HERE == null || !Mons.HERE.fightWild(player, book.dex(species), level, how -> over(now, how))) outcome = 4;
    }
    /** The battle is decided; the script hears of it once the battle has left the screen. */
    private void over(Script which, int how) { battling = false; spent |= how == 1 || how == 7; if (which != null && which == script) outcome = how; }
    private int outcome;

    @Override public void whiteOut() {
        heal();
        Book.HealPlace h = book.healPlace(story.heal);
        warp(h.group(), h.map(), 255, h.x(), h.z());
        tell("You have no more Pokémon that can fight! You hurried back to safety.");
        int lost = Math.min(story.money, story.money / 2);
        story.money -= lost;
        freeze(false);
    }
    @Override public long day() { return player.server.overworld().getDayTime() / 24000; }
    @Override public void log(String text) { HoennCraft.LOG.info("Story of {}: {}", playerName(), text); }

    // ---- for the tests ----
    public void meet(int id) { talk(story.place, id); }
    public String state() {
        return "place " + story.place + " people " + bodies() + " " + wildlife() + " script " + (script != null) + " party " + partySize() + " able " + ableToFight() + " fighting " + (Mons.HERE != null && Mons.HERE.fighting(player)) + " money " + story.money;
    }
    public Story story() { return story; }
    public void startNow(boolean girl) { offered = true; begin(girl); }
    public int bodies() { int n = 0; for (var m : folk.values()) for (Someone s : m.values()) if (s.body != null) n++; return n; }
}
