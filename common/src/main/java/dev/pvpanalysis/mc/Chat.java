package dev.pvpanalysis.mc;

import dev.pvpanalysis.core.text.Msg;
import net.minecraft.network.chat.Component;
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
}
