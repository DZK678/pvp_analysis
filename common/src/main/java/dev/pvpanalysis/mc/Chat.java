package dev.pvpanalysis.mc;

import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Texts;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

/**
 * Turns core messages into chat components. A translatable component carries its English fallback, so a client
 * without the mod shows English and a client with it shows its own language.
 */
public final class Chat {
    private Chat() {
    }

    public static MutableComponent of(Msg msg) {
        if (msg.isLiteral()) return Component.literal(msg.fallback());
        Object[] args = msg.args().stream().map(a -> a instanceof Msg m ? of(m) : a).toArray();
        return Component.translatableWithFallback(msg.key(), msg.fallback(), args);
    }

    public static MutableComponent header(Msg text) {
        return Component.literal("— ").append(of(text)).append(" —").withStyle(ChatFormatting.GOLD);
    }

    public static MutableComponent line(Msg label, Msg value) {
        return of(label).append(": ").withStyle(ChatFormatting.GRAY).append(of(value).withStyle(ChatFormatting.WHITE));
    }

    /** A line whose value has its own colour, such as that of a tier. */
    public static MutableComponent line(Msg label, Msg value, int color) {
        return of(label).append(": ").withStyle(ChatFormatting.GRAY)
                .append(of(value).withStyle(style -> style.withColor(color)));
    }

    /** One row of {@code /pvp top}: "1. Alex [MT3]: ...", with the bracket in the tier's colour. */
    public static MutableComponent topRow(int rank, String name, PvpTier tier, Msg value) {
        MutableComponent bracket = Component.literal("[" + tier.name() + "]")
                .withStyle(style -> style.withColor(tier.color()));
        return Component.literal(rank + ". " + name + " ").append(bracket).append(": ")
                .withStyle(ChatFormatting.GRAY).append(of(value).withStyle(ChatFormatting.WHITE));
    }

    /** One piece of advice. */
    public static MutableComponent tip(Msg text) {
        return Component.literal("» ").withStyle(ChatFormatting.AQUA).append(of(text).withStyle(ChatFormatting.GRAY));
    }

    /** Text that runs a command when clicked. */
    public static MutableComponent button(Msg text, String command, ChatFormatting color) {
        return of(text).withStyle(style -> style.withColor(color).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(command))));
    }

    /** A message sent without being asked for, marked as coming from this mod. */
    public static MutableComponent notification(Msg text) {
        return of(Texts.NOTIFY_PREFIX.of()).withStyle(ChatFormatting.GRAY)
                .append(Component.literal(" ")).append(of(text).withStyle(ChatFormatting.WHITE));
    }

    public static MutableComponent sparInvite(String from) {
        return notification(Texts.SPAR_INVITE.of(from))
                .append(Component.literal(" "))
                .append(button(Texts.SPAR_ACCEPT.of(), "/pvp spar accept " + from, ChatFormatting.GREEN))
                .append(Component.literal(" "))
                .append(button(Texts.SPAR_DECLINE.of(), "/pvp spar decline " + from, ChatFormatting.RED));
    }
}
