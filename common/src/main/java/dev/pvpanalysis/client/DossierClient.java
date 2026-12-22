package dev.pvpanalysis.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.pvpanalysis.network.OpenDossierPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Client side of the dossier: the hotkey and the handler of {@link OpenDossierPayload}. Loaded only by the loaders'
 * client entrypoints, never on a dedicated server.
 */
public final class DossierClient {
    /** Unbound by default, so it clashes with nothing; players pick a key in Controls. */
    public static final KeyMapping OPEN_KEY = new KeyMapping("key.pvp_analysis.open_dossier",
            InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), "key.categories.pvp_analysis");

    /** Sends {@code RequestDossierPayload}; installed by the loader. */
    public interface RequestSender {
        /** True when the server announced the request channel, that is, runs the mod. */
        boolean canSend();

        void send();
    }

    private static RequestSender sender;

    private DossierClient() {
    }

    public static void init(RequestSender requestSender) {
        sender = requestSender;
    }

    /** Called at the end of every client tick. */
    public static void tick(Minecraft mc) {
        while (OPEN_KEY.consumeClick()) {
            if (mc.player == null || mc.screen != null) continue;
            if (sender != null && sender.canSend()) {
                sender.send();
            } else {
                mc.player.displayClientMessage(Component.translatable("message.pvp_analysis.unsupported"), true);
            }
        }
    }

    /** Client thread. */
    public static void open(OpenDossierPayload payload) {
        Minecraft.getInstance().setScreen(new PvpDossierScreen(payload.dossiers()));
    }
}
