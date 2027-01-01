package hoenncraft.story;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.api.Priority;
import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.api.battles.model.actor.ActorType;
import com.cobblemon.mod.common.api.battles.model.actor.EntityBackedBattleActor;
import com.cobblemon.mod.common.api.events.CobblemonEvents;
import com.cobblemon.mod.common.api.moves.BenchedMove;
import com.cobblemon.mod.common.api.moves.Move;
import com.cobblemon.mod.common.api.moves.MoveTemplate;
import com.cobblemon.mod.common.api.moves.Moves;
import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.api.storage.party.PlayerPartyStore;
import com.cobblemon.mod.common.api.storage.pc.PCPosition;
import com.cobblemon.mod.common.api.storage.pc.PCStore;
import com.cobblemon.mod.common.api.storage.pc.link.PCLink;
import com.cobblemon.mod.common.api.storage.pc.link.PCLinkManager;
import com.cobblemon.mod.common.battles.BattleFormat;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.battles.BattleSide;
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor;
import com.cobblemon.mod.common.battles.actor.PokemonBattleActor;
import com.cobblemon.mod.common.battles.actor.TrainerBattleActor;
import com.cobblemon.mod.common.battles.ai.RandomBattleAI;
import com.cobblemon.mod.common.battles.ai.StrongBattleAI;
import com.cobblemon.mod.common.battles.pokemon.BattlePokemon;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.net.messages.client.storage.pc.OpenPCPacket;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.cobblemon.mod.common.pokemon.Species;
import hoenncraft.HoennCraft;
import hoenncraft.core.Book;
import hoenncraft.core.SaveFile;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntConsumer;
import kotlin.Unit;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** The only class that knows Cobblemon. */
final class CobblemonMons implements Mons {
    private static final class Fight {
        final IntConsumer end;
        final Entity wild;
        int missing;
        Fight(IntConsumer end, Entity wild) { this.end = end; this.wild = wild; }
    }
    private final Map<UUID, Fight> fights = new HashMap<>();

    CobblemonMons() {
        CobblemonEvents.BATTLE_VICTORY.subscribe(Priority.NORMAL, e -> {
            boolean won = e.getWinners().stream().anyMatch(a -> a.getType() == ActorType.PLAYER);
            finish(e.getBattle().getBattleId(), e.getWasWildCapture() ? 7 : won ? 1 : 2);
            return Unit.INSTANCE;
        });
        CobblemonEvents.BATTLE_FLED.subscribe(Priority.NORMAL, e -> { finish(e.getBattle().getBattleId(), 4); return Unit.INSTANCE; });
        // In Hoenn, the game file decides what lives where.
        CobblemonEvents.POKEMON_ENTITY_SPAWN.subscribe(Priority.HIGHEST, e -> {
            if (e.getEntity().level().dimension() == HoennCraft.HOENN) e.cancel();
            return Unit.INSTANCE;
        });
    }

    private void finish(UUID battle, int how) {
        Fight f = fights.remove(battle);
        if (f == null) return;
        if (f.wild != null && how != 7 && f.wild.isAlive()) f.wild.discard();
        f.end.accept(how);
    }
    @Override public void tick() {
        for (UUID id : List.copyOf(fights.keySet())) {
            Fight f = fights.get(id);
            if (BattleRegistry.getBattle(id) != null) f.missing = 0;
            else if (++f.missing > 40) finish(id, 4);
        }
    }

    @Override public boolean stray(Entity e) { return e instanceof PokemonEntity p && p.getOwnerUUID() == null && p.getTethering() == null && p.getPokemon().isWild(); }

    private static PlayerPartyStore party(ServerPlayer p) { return Cobblemon.INSTANCE.getStorage().getParty(p); }
    private static List<Pokemon> all(ServerPlayer p) {
        List<Pokemon> out = new ArrayList<>();
        for (Pokemon m : party(p)) out.add(m);
        return out;
    }
    private static Pokemon at(ServerPlayer p, int slot) { List<Pokemon> all = all(p); return slot >= 0 && slot < all.size() ? all.get(slot) : null; }

    @Override public boolean exists(int number) { return PokemonSpecies.getByPokedexNumber(number, "cobblemon") != null; }
    @Override public int size(ServerPlayer p) { return all(p).size(); }
    @Override public int able(ServerPlayer p) { return (int) all(p).stream().filter(m -> m.getCurrentHealth() > 0).count(); }
    @Override public int number(ServerPlayer p, int slot) { Pokemon m = at(p, slot); return m == null ? 0 : m.getSpecies().getNationalPokedexNumber(); }
    @Override public String name(ServerPlayer p, int slot) { Pokemon m = at(p, slot); return m == null ? "?" : m.getDisplayName(false).getString(); }
    @Override public void rename(ServerPlayer p, int slot, String name) { Pokemon m = at(p, slot); if (m != null) m.setNickname(name.isBlank() ? null : Component.literal(name)); }
    @Override public void heal(ServerPlayer p) { party(p).heal(); }

    private static Pokemon make(int number, int level) {
        Species species = PokemonSpecies.getByPokedexNumber(number, "cobblemon");
        if (species == null) return null;
        return PokemonProperties.Companion.parse(species.getResourceIdentifier() + " level=" + Math.max(1, Math.min(100, level))).create();
    }

    @Override public boolean give(ServerPlayer p, int number, int level, ItemStack held, String nickname) {
        Pokemon m = make(number, level);
        if (m == null) return false;
        if (!held.isEmpty()) m.swapHeldItem(held, false, false);
        if (nickname != null) m.setNickname(Component.literal(nickname));
        return party(p).add(m);
    }
    @Override public void remove(ServerPlayer p, int slot) { Pokemon m = at(p, slot); if (m != null) party(p).remove(m); }

    @Override public int knows(ServerPlayer p, int move) {
        List<Pokemon> all = all(p);
        for (int i = 0; i < all.size(); i++) for (Move m : all.get(i).getMoveSet().getMoves()) if (m.getTemplate().getNum() == move) return i;
        return 6;
    }
    @Override public boolean teach(ServerPlayer p, int slot, int move) {
        Pokemon m = at(p, slot);
        MoveTemplate t = Moves.getByNumericalId(move);
        if (m == null || t == null) return false;
        if (m.getMoveSet().hasSpace()) m.getMoveSet().add(t.create());
        else m.getBenchedMoves().add(new BenchedMove(t, 0));
        return true;
    }
    @Override public void openStorage(ServerPlayer p) {
        PCStore pc = Cobblemon.INSTANCE.getStorage().getPC(p);
        PCLinkManager.INSTANCE.addLink(new PCLink(pc, p.getUUID()));
        new OpenPCPacket(pc).sendToPlayer(p);
    }

    private static final List<String> BALLS = List.of("master", "ultra", "great", "poke", "safari", "net", "dive", "nest", "repeat", "timer", "luxury", "premier");
    private static final List<String> NATURES = List.of("hardy", "lonely", "brave", "adamant", "naughty", "bold", "docile", "relaxed", "impish", "lax", "timid", "hasty", "serious", "jolly", "naive", "modest", "mild", "quiet", "bashful", "rash",
        "calm", "gentle", "sassy", "careful", "quirky");
    private static final com.cobblemon.mod.common.api.pokemon.stats.Stats[] STATS = {com.cobblemon.mod.common.api.pokemon.stats.Stats.HP, com.cobblemon.mod.common.api.pokemon.stats.Stats.ATTACK, com.cobblemon.mod.common.api.pokemon.stats.Stats.DEFENCE,
        com.cobblemon.mod.common.api.pokemon.stats.Stats.SPEED, com.cobblemon.mod.common.api.pokemon.stats.Stats.SPECIAL_ATTACK, com.cobblemon.mod.common.api.pokemon.stats.Stats.SPECIAL_DEFENCE};
    /** The same Pokemon as in the saved game, as far as Cobblemon knows such things. */
    private static Pokemon copy(Book book, SaveFile.Mon from) {
        Species species = PokemonSpecies.getByPokedexNumber(book.dex(from.species()), "cobblemon");
        if (species == null) return null;
        float male = species.getMaleRatio();
        // The game keeps the share of females as a number out of 256.
        int females = male >= 0.8F ? 31 : male >= 0.7F ? 63 : male >= 0.4F ? 127 : 191;
        String gender = male < 0 || male > 1 ? "genderless" : male == 0 || male < 1 && from.gender() < females ? "female" : "male";
        Pokemon m = PokemonProperties.Companion.parse(species.getResourceIdentifier() + " level=" + Math.max(1, from.level()) + " gender=" + gender + " shiny=" + (from.shiny() ? "yes" : "no") + " nature=" + NATURES.get(from.nature())
            + " friendship=" + from.friendship() + " pokeball=" + BALLS.get(from.ball() < 1 || from.ball() > 12 ? 3 : from.ball() - 1) + "_ball").create();
        m.setExperienceAndUpdateLevel(from.experience());
        for (int i = 0; i < 6; i++) { m.setIV(STATS[i], from.ivs()[i]); m.setEV(STATS[i], Math.min(252, from.evs()[i])); }
        m.getMoveSet().clear();
        for (int move : from.moves()) { MoveTemplate t = Moves.getByNumericalId(move); if (t != null) m.getMoveSet().add(t.create()); }
        if (m.getMoveSet().getMoves().isEmpty()) m.initializeMoveset(true);
        if (!from.egg() && !from.nickname().isEmpty() && !from.nickname().equals(book.species(from.species()))) m.setNickname(Component.literal(from.nickname()));
        net.minecraft.world.item.Item held = from.item() == 0 ? null : Goods.find(book.item(from.item()));
        if (held != null) m.swapHeldItem(new ItemStack(held), false, false);
        m.heal();
        return m;
    }
    @Override public int unpack(ServerPlayer p, Book book, SaveFile save) {
        int[] lost = {0};
        for (SaveFile.Mon from : save.party) { Pokemon m = copy(book, from); if (m == null) lost[0]++; else party(p).add(m); }
        PCStore pc = Cobblemon.INSTANCE.getStorage().getPC(p);
        save.boxes.forEach((at, from) -> {
            Pokemon m = copy(book, from);
            if (m == null) { lost[0]++; return; }
            PCPosition place = new PCPosition(at / SaveFile.BOX, at % SaveFile.BOX);
            if (place.getBox() < pc.getBoxes().size() && pc.get(place) == null) pc.set(place, m); else pc.add(m);
        });
        return lost[0];
    }

    @Override public void noStarter(ServerPlayer p) {
        // By name: this corner of Cobblemon has moved around between versions, and nothing breaks without it.
        try {
            Object manager = Cobblemon.INSTANCE.getClass().getMethod("getPlayerDataManager").invoke(Cobblemon.INSTANCE), data = null;
            for (var m : manager.getClass().getMethods()) if (m.getName().equals("getGenericData") && m.getParameterCount() == 1 && m.getParameterTypes()[0].isInstance(p)) data = m.invoke(manager, p);
            if (data == null) return;
            boolean changed = !(boolean) data.getClass().getMethod("getStarterPrompted").invoke(data) || !(boolean) data.getClass().getMethod("getStarterSelected").invoke(data);
            if (!changed) return;
            for (String what : List.of("setStarterPrompted", "setStarterLocked", "setStarterSelected")) data.getClass().getMethod(what, boolean.class).invoke(data, true);
            for (var m : data.getClass().getMethods()) if (m.getName().equals("sendToPlayer") && m.getParameterCount() == 1) { m.invoke(data, p); break; }
            HoennCraft.LOG.info("Cobblemon will not offer a starter");
        } catch (ReflectiveOperationException | RuntimeException e) {
            HoennCraft.LOG.info("Could not turn off Cobblemon's own starter: {}", e.toString());
        }
    }

    /** A trainer who stands in the world, so their Pokemon have somewhere to come out. */
    private static final class Challenger extends TrainerBattleActor implements EntityBackedBattleActor<LivingEntity> {
        private final LivingEntity body;
        Challenger(String name, List<BattlePokemon> team, int skill, LivingEntity body) { super(name, UUID.randomUUID(), team, new StrongBattleAI(skill)); this.body = body; }
        @Override public LivingEntity getEntity() { return body != null && body.isAlive() ? body : null; }
        @Override public Vec3 getInitialPos() { return body == null ? null : body.position(); }
    }

    private static BattlePokemon ready(Pokemon m) { return new BattlePokemon(m, m, entity -> Unit.INSTANCE); }

    private static PlayerBattleActor side(ServerPlayer p) {
        List<BattlePokemon> team = new ArrayList<>(party(p).toBattleTeam(false, false, null));
        team.sort(java.util.Comparator.comparing(b -> b.getHealth() <= 0));
        return new PlayerBattleActor(p.getUUID(), team);
    }

    private boolean start(BattleFormat format, PlayerBattleActor player, com.cobblemon.mod.common.api.battles.model.actor.BattleActor other, IntConsumer end, PokemonEntity wild) {
        boolean[] began = {false};
        BattleRegistry.startBattle(format, new BattleSide(player), new BattleSide(other), true).ifSuccessful(battle -> {
            began[0] = true;
            fights.put(((PokemonBattle) battle).getBattleId(), new Fight(end, wild));
            if (wild != null) wild.setBattleId(((PokemonBattle) battle).getBattleId());
            return Unit.INSTANCE;
        });
        return began[0];
    }

    @Override public boolean fight(ServerPlayer p, Book book, Book.Trainer t, LivingEntity body, IntConsumer end) {
        List<BattlePokemon> team = new ArrayList<>();
        for (Book.Fighter f : t.team()) {
            Pokemon m = make(book.dex(f.species()), f.level());
            if (m == null) continue;
            if (!f.moves().isEmpty()) {
                m.getMoveSet().clear();
                for (int move : f.moves()) { MoveTemplate known = Moves.getByNumericalId(move); if (known != null) m.getMoveSet().add(known.create()); }
                if (m.getMoveSet().getMoves().isEmpty()) m.initializeMoveset(true);
            }
            net.minecraft.world.item.Item held = f.item() == 0 ? null : Goods.find(book.item(f.item()));
            if (held != null) m.swapHeldItem(new ItemStack(held), false, false);
            m.heal();
            team.add(ready(m));
        }
        if (team.isEmpty() || fighting(p)) return false;
        boolean pair = t.pair() && team.size() > 1 && able(p) > 1;
        return start(pair ? BattleFormat.Companion.getGEN_9_DOUBLES() : BattleFormat.Companion.getGEN_9_SINGLES(), side(p), new Challenger(t.title(), team, t.skill(), body), end, null);
    }
    @Override public boolean fightWild(ServerPlayer p, int number, int level, IntConsumer end) {
        if (fighting(p)) return false;
        Vec3 look = Vec3.directionFromRotation(0, p.getYRot()).scale(4);
        PokemonEntity e = (PokemonEntity) spawn(p.serverLevel(), p.getX() + look.x, ground(p, p.getX() + look.x, p.getZ() + look.z), p.getZ() + look.z, number, level);
        if (e == null) return false;
        return start(BattleFormat.Companion.getGEN_9_SINGLES(), side(p), new PokemonBattleActor(e.getPokemon().getUuid(), ready(e.getPokemon()), -1F, new RandomBattleAI()), end, e);
    }
    /** The ground a few steps away, which may be a little higher or lower than here. */
    private static double ground(ServerPlayer p, double x, double z) {
        double y = p.getY();
        for (int i = 0; i < 6 && !free(p, x, y, z); i++) y += 0.5;
        if (!free(p, x, y, z)) return p.getY();
        for (int i = 0; i < 8 && y == Math.max(y, p.getY() - 3) && free(p, x, y - 0.5, z); i++) y -= 0.5;
        return y;
    }
    private static boolean free(ServerPlayer p, double x, double y, double z) {
        return p.serverLevel().noCollision(new net.minecraft.world.phys.AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1, z + 0.3));
    }
    @Override public boolean fighting(ServerPlayer p) { return BattleRegistry.getBattleByParticipatingPlayer(p) != null; }

    @Override public Entity spawn(ServerLevel level, double x, double y, double z, int number, int strength) {
        Pokemon m = make(number, strength);
        if (m == null) return null;
        PokemonEntity e = new PokemonEntity(level, m, com.cobblemon.mod.common.CobblemonEntities.POKEMON);
        e.moveTo(x, y, z, level.random.nextFloat() * 360, 0);
        return level.addFreshEntity(e) ? e : null;
    }
}
