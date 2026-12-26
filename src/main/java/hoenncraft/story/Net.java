package hoenncraft.story;

import hoenncraft.HoennCraft;
import java.util.function.BiConsumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** What the two halves of the game tell each other about the story. */
public final class Net {
    /** Something to show: text, a question, a shop, a step to walk. */
    public record Tell(String what, CompoundTag data) implements CustomPacketPayload {
        static final Type<Tell> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(HoennCraft.ID, "tell"));
        static final StreamCodec<RegistryFriendlyByteBuf, Tell> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Tell::what, ByteBufCodecs.COMPOUND_TAG, Tell::data, Tell::new);
        @Override public Type<Tell> type() { return TYPE; }
    }
    /** What the player did with it. */
    public record Reply(String what, int number, String text) implements CustomPacketPayload {
        static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(HoennCraft.ID, "reply"));
        static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Reply::what, ByteBufCodecs.VAR_INT, Reply::number, ByteBufCodecs.stringUtf8(64), Reply::text, Reply::new);
        @Override public Type<Reply> type() { return TYPE; }
    }

    /** Set by the client half, which a server does not have. */
    public static BiConsumer<String, CompoundTag> screen = (what, data) -> { };

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playToClient(Tell.TYPE, Tell.CODEC, (m, c) -> c.enqueueWork(() -> screen.accept(m.what(), m.data())));
        r.playToServer(Reply.TYPE, Reply.CODEC, (m, c) -> c.enqueueWork(() -> { if (c.player() instanceof ServerPlayer p) Adventure.of(p).reply(m.what(), m.number(), m.text()); }));
    }
    static void tell(ServerPlayer player, String what, CompoundTag data) { PacketDistributor.sendToPlayer(player, new Tell(what, data)); }
    public static void reply(String what, int number, String text) { PacketDistributor.sendToServer(new Reply(what, number, text)); }
}
