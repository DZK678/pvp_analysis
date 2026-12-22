package dev.pvpanalysis.network;

import dev.pvpanalysis.Constants;
import dev.pvpanalysis.core.review.DossierView;
import dev.pvpanalysis.core.review.KitDossiers;
import dev.pvpanalysis.core.text.Msg;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Server to client: open the dossier screen. Registered as optional on both loaders and only sent to clients that
 * announced the channel, so vanilla clients never see it. All tabs travel at once: switching needs no server.
 */
public record OpenDossierPayload(KitDossiers dossiers) implements CustomPacketPayload {
    /** A change of the format needs a new id: clients with another version then get the chest menu, not a kick. */
    public static final Type<OpenDossierPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "open_dossier_v3"));
    public static final StreamCodec<FriendlyByteBuf, OpenDossierPayload> CODEC =
            StreamCodec.of((buf, payload) -> write(buf, payload.dossiers), buf -> new OpenDossierPayload(dossiers(buf)));

    /** Limits for one string and one list; longer data is cut when written and refused when read. */
    static final int MAX_TEXT = 512;
    static final int MAX_ITEMS = 32;
    static final int MAX_ARGS = 8;
    static final int MAX_DEPTH = 4;

    @Override
    public Type<OpenDossierPayload> type() {
        return TYPE;
    }

    private static void write(FriendlyByteBuf buf, KitDossiers d) {
        text(buf, d.selected());
        write(buf, d.overall());
        list(buf, d.kits(), (b, tab) -> {
            text(b, tab.key());
            msg(b, tab.label());
            text(b, tab.confidence());
            write(b, tab.view());
        });
    }

    /** A selected key without a tab becomes the overall one in {@link KitDossiers}. */
    private static KitDossiers dossiers(FriendlyByteBuf buf) {
        String selected = text(buf);
        DossierView overall = read(buf);
        return new KitDossiers(overall,
                list(buf, b -> new KitDossiers.KitTab(text(b), msg(b), text(b), read(b))), selected);
    }

    private static void write(FriendlyByteBuf buf, DossierView v) {
        buf.writeUUID(v.uuid());
        text(buf, v.name());
        text(buf, v.tier());
        nullableText(buf, v.provisionalTier());
        buf.writeBoolean(v.fightsToRank() != null);
        if (v.fightsToRank() != null) buf.writeVarInt(v.fightsToRank());
        nullableText(buf, v.nextTier());
        text(buf, v.targetTier());
        buf.writeDouble(v.tierProgress());
        nullableDouble(buf, v.pointsToNextTier());
        buf.writeDouble(v.skill());
        buf.writeDouble(v.elo());
        buf.writeDouble(v.peakElo());
        buf.writeVarInt(v.validFights());
        buf.writeVarInt(v.wins());
        buf.writeVarInt(v.losses());
        buf.writeVarInt(v.draws());
        buf.writeDouble(v.targetScore());
        list(buf, v.styleTags(), OpenDossierPayload::msg);
        list(buf, v.metrics(), (b, m) -> {
            text(b, m.key());
            msg(b, m.label());
            b.writeBoolean(m.value() != null);
            if (m.value() != null) msg(b, m.value());
            nullableDouble(b, m.score());
            list(b, m.details(), OpenDossierPayload::msg);
        });
        list(buf, v.strengths(), OpenDossierPayload::insight);
        list(buf, v.weaknesses(), OpenDossierPayload::insight);
        list(buf, v.recommendations(), OpenDossierPayload::msg);
    }

    private static DossierView read(FriendlyByteBuf buf) {
        return new DossierView(buf.readUUID(), text(buf), text(buf), nullableText(buf),
                buf.readBoolean() ? buf.readVarInt() : null, nullableText(buf), text(buf), buf.readDouble(),
                nullableDouble(buf), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readDouble(),
                list(buf, OpenDossierPayload::msg),
                list(buf, b -> new DossierView.Metric(text(b), msg(b), b.readBoolean() ? msg(b) : null,
                        nullableDouble(b), list(b, OpenDossierPayload::msg))),
                list(buf, OpenDossierPayload::insight), list(buf, OpenDossierPayload::insight),
                list(buf, OpenDossierPayload::msg));
    }

    private static void insight(FriendlyByteBuf buf, DossierView.Insight i) {
        text(buf, i.key());
        msg(buf, i.label());
        msg(buf, i.value());
        msg(buf, i.target());
        msg(buf, i.gap());
    }

    private static DossierView.Insight insight(FriendlyByteBuf buf) {
        return new DossierView.Insight(text(buf), msg(buf), msg(buf), msg(buf), msg(buf));
    }

    private static void msg(FriendlyByteBuf buf, Msg m) {
        msg(buf, m, 0);
    }

    /** Key, English fallback and arguments; too deep or too many arguments is sent as English text.
     * The last level is always plain text, so the reader never meets a level it refuses. */
    private static void msg(FriendlyByteBuf buf, Msg m, int depth) {
        if (depth >= MAX_DEPTH - 1 || m.args().size() > MAX_ARGS) m = Msg.literal(m.english());
        text(buf, m.key());
        text(buf, m.fallback());
        buf.writeVarInt(m.args().size());
        for (Object arg : m.args()) {
            buf.writeBoolean(arg instanceof Msg);
            if (arg instanceof Msg inner) msg(buf, inner, depth + 1);
            else text(buf, (String) arg);
        }
    }

    private static Msg msg(FriendlyByteBuf buf) {
        return msg(buf, 0);
    }

    private static Msg msg(FriendlyByteBuf buf, int depth) {
        if (depth >= MAX_DEPTH) throw new DecoderException("Dossier text nested too deep");
        String key = text(buf);
        String fallback = text(buf);
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_ARGS) throw new DecoderException("Too many text arguments: " + size);
        List<Object> args = new ArrayList<>(size);
        for (int i = 0; i < size; i++) args.add(buf.readBoolean() ? msg(buf, depth + 1) : text(buf));
        return new Msg(key, fallback, args);
    }

    private static void text(FriendlyByteBuf buf, String s) {
        buf.writeUtf(s.length() > MAX_TEXT ? s.substring(0, MAX_TEXT) : s, MAX_TEXT);
    }

    private static String text(FriendlyByteBuf buf) {
        return buf.readUtf(MAX_TEXT);
    }

    private static void nullableText(FriendlyByteBuf buf, String s) {
        buf.writeBoolean(s != null);
        if (s != null) text(buf, s);
    }

    private static String nullableText(FriendlyByteBuf buf) {
        return buf.readBoolean() ? text(buf) : null;
    }

    private static void nullableDouble(FriendlyByteBuf buf, Double d) {
        buf.writeBoolean(d != null);
        if (d != null) buf.writeDouble(d);
    }

    private static Double nullableDouble(FriendlyByteBuf buf) {
        return buf.readBoolean() ? buf.readDouble() : null;
    }

    private static <T> void list(FriendlyByteBuf buf, List<T> items, BiConsumer<FriendlyByteBuf, T> writer) {
        int size = Math.min(items.size(), MAX_ITEMS);
        buf.writeVarInt(size);
        for (int i = 0; i < size; i++) writer.accept(buf, items.get(i));
    }

    private static <T> List<T> list(FriendlyByteBuf buf, Function<FriendlyByteBuf, T> reader) {
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_ITEMS) throw new DecoderException("Dossier list too long: " + size);
        List<T> items = new ArrayList<>(size);
        for (int i = 0; i < size; i++) items.add(reader.apply(buf));
        return List.copyOf(items);
    }
}
