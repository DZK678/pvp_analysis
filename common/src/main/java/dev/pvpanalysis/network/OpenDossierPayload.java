package dev.pvpanalysis.network;

import dev.pvpanalysis.Constants;
import dev.pvpanalysis.core.review.DossierView;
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
 * announced the channel, so vanilla clients never see it.
 */
public record OpenDossierPayload(DossierView view) implements CustomPacketPayload {
    public static final Type<OpenDossierPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "open_dossier"));
    public static final StreamCodec<FriendlyByteBuf, OpenDossierPayload> CODEC =
            StreamCodec.of((buf, payload) -> write(buf, payload.view), buf -> new OpenDossierPayload(read(buf)));

    /** Limits for one string and one list; longer data is cut when written and refused when read. */
    static final int MAX_TEXT = 512;
    static final int MAX_ITEMS = 32;

    @Override
    public Type<OpenDossierPayload> type() {
        return TYPE;
    }

    static void write(FriendlyByteBuf buf, DossierView v) {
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
        list(buf, v.styleTags(), OpenDossierPayload::text);
        list(buf, v.metrics(), (b, m) -> {
            text(b, m.key());
            text(b, m.label());
            nullableText(b, m.value());
            nullableDouble(b, m.score());
            nullableText(b, m.detail());
        });
        list(buf, v.strengths(), OpenDossierPayload::insight);
        list(buf, v.weaknesses(), OpenDossierPayload::insight);
        list(buf, v.recommendations(), OpenDossierPayload::text);
    }

    static DossierView read(FriendlyByteBuf buf) {
        return new DossierView(buf.readUUID(), text(buf), text(buf), nullableText(buf),
                buf.readBoolean() ? buf.readVarInt() : null, nullableText(buf), text(buf), buf.readDouble(),
                nullableDouble(buf), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readDouble(),
                list(buf, OpenDossierPayload::text),
                list(buf, b -> new DossierView.Metric(text(b), text(b), nullableText(b), nullableDouble(b),
                        nullableText(b))),
                list(buf, OpenDossierPayload::insight), list(buf, OpenDossierPayload::insight),
                list(buf, OpenDossierPayload::text));
    }

    private static void insight(FriendlyByteBuf buf, DossierView.Insight i) {
        text(buf, i.key());
        text(buf, i.label());
        text(buf, i.value());
        text(buf, i.target());
        text(buf, i.gap());
    }

    private static DossierView.Insight insight(FriendlyByteBuf buf) {
        return new DossierView.Insight(text(buf), text(buf), text(buf), text(buf), text(buf));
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
