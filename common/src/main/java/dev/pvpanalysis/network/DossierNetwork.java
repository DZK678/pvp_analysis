package dev.pvpanalysis.network;

import net.minecraft.server.level.ServerPlayer;

/**
 * Server side of the optional dossier channel. Common code cannot see the loader networking APIs, so each loader
 * installs a {@link Sender}; without one (or for a vanilla client) {@link #canSend} is false and the chest menu is
 * used instead.
 */
public final class DossierNetwork {
    public interface Sender {
        /** True when the player's client announced the {@link OpenDossierPayload} channel. */
        boolean canSend(ServerPlayer player);

        void send(ServerPlayer player, OpenDossierPayload payload);
    }

    private static final Sender NONE = new Sender() {
        @Override
        public boolean canSend(ServerPlayer player) {
            return false;
        }

        @Override
        public void send(ServerPlayer player, OpenDossierPayload payload) {
        }
    };

    private static volatile Sender sender = NONE;

    private DossierNetwork() {
    }

    public static void setSender(Sender s) {
        sender = s == null ? NONE : s;
    }

    public static boolean canSend(ServerPlayer player) {
        return player.connection != null && sender.canSend(player);
    }

    public static void send(ServerPlayer player, OpenDossierPayload payload) {
        sender.send(player, payload);
    }
}
