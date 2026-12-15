package dev.pvpanalysis.neoforge;

import dev.pvpanalysis.Constants;
import dev.pvpanalysis.mc.CombatHooks;
import dev.pvpanalysis.mc.PvpCommands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod(value = Constants.MOD_ID, dist = Dist.DEDICATED_SERVER)
public final class PvpAnalysisNeoForge {
    public PvpAnalysisNeoForge() {
        IEventBus bus = NeoForge.EVENT_BUS;
        bus.addListener((ServerStartingEvent e) -> CombatHooks.serverStarting(e.getServer()));
        bus.addListener((ServerStoppingEvent e) -> CombatHooks.serverStopping());
        bus.addListener((ServerTickEvent.Post e) -> CombatHooks.serverTick(e.getServer()));
        bus.addListener((RegisterCommandsEvent e) -> PvpCommands.register(e.getDispatcher()));
    }
}
