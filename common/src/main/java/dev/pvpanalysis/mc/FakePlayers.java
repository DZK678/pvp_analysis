package dev.pvpanalysis.mc;

import dev.pvpanalysis.mixin.ServerCommonPacketListenerImplAccessor;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;

/**
 * Tells server-side bodies without a real client (bots, the NeoForge and Fabric {@code FakePlayer}) from players.
 * A real player is exactly a {@link ServerPlayer} on exactly a {@link Connection}; mods that make a body of their own
 * subclass one of the two. The channel, address, ping and UUID say nothing: game tests and offline-mode servers give
 * real players the same ones.
 */
final class FakePlayers {
    private FakePlayers() {
    }

    static boolean isFake(ServerPlayer p) {
        if (p.getClass() != ServerPlayer.class) return true;
        return p.connection != null && ((ServerCommonPacketListenerImplAccessor) p.connection)
                .pvpAnalysis$connection().getClass() != Connection.class;
    }
}
