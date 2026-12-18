package dev.pvpanalysis.fabric;

import dev.pvpanalysis.mc.CombatHooks;
import dev.pvpanalysis.mc.PvpCommands;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

/** Dedicated server only: the analytics. */
public final class PvpAnalysisFabricServer implements DedicatedServerModInitializer {
    @Override
    public void onInitializeServer() {
        ServerLifecycleEvents.SERVER_STARTING.register(CombatHooks::serverStarting);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> CombatHooks.serverStopping());
        ServerTickEvents.END_SERVER_TICK.register(CombatHooks::serverTick);
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> PvpCommands.register(dispatcher));
    }
}
