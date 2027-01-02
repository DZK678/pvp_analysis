package dev.pvpanalysis.fabric.gametest;

import dev.pvpanalysis.gametest.PvpScenarios;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

public final class FabricPvpTests implements FabricGameTest {
    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void exposure(GameTestHelper h) {
        PvpScenarios.exposure(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void duel(GameTestHelper h) {
        PvpScenarios.duel(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void anchorAndCombatLog(GameTestHelper h) {
        PvpScenarios.anchorAndCombatLog(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void modernMelee(GameTestHelper h) {
        PvpScenarios.modernMelee(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void taggedSpear(GameTestHelper h) {
        PvpScenarios.taggedSpear(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void raisedSpear(GameTestHelper h) {
        PvpScenarios.raisedSpear(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void survivalIq(GameTestHelper h) {
        PvpScenarios.survivalIq(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void armorSprintAndPunish(GameTestHelper h) {
        PvpScenarios.armorSprintAndPunish(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void secondAppleIsWasted(GameTestHelper h) {
        PvpScenarios.secondAppleIsWasted(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void spearLunge(GameTestHelper h) {
        PvpScenarios.spearLunge(h);
    }

    @GameTest(template = "pvp_analysis:arena", batch = "disconnects", timeoutTicks = PvpScenarios.TIMEOUT)
    public void disconnects(GameTestHelper h) {
        PvpScenarios.disconnects(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void menu(GameTestHelper h) {
        PvpScenarios.menu(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void kitOfAFight(GameTestHelper h) {
        PvpScenarios.kitOfAFight(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void kitMenu(GameTestHelper h) {
        PvpScenarios.kitMenu(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void interruptedActions(GameTestHelper h) {
        PvpScenarios.interruptedActions(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void knockbackIsNotAJump(GameTestHelper h) {
        PvpScenarios.knockbackIsNotAJump(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void debuffsAndKit(GameTestHelper h) {
        PvpScenarios.debuffsAndKit(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void spar(GameTestHelper h) {
        PvpScenarios.spar(h);
    }

    @GameTest(template = "pvp_analysis:arena", batch = "reset", timeoutTicks = PvpScenarios.TIMEOUT)
    public void reset(GameTestHelper h) {
        PvpScenarios.reset(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void exportDataset(GameTestHelper h) {
        PvpScenarios.exportDataset(h, "fabric");
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void telemetry(GameTestHelper h) {
        PvpScenarios.telemetry(h);
    }

    @GameTest(template = "pvp_analysis:arena", batch = "precision", timeoutTicks = PvpScenarios.TIMEOUT)
    public void precision(GameTestHelper h) {
        PvpScenarios.precision(h);
    }

    @GameTest(template = "pvp_analysis:arena", batch = "opGear", timeoutTicks = PvpScenarios.TIMEOUT)
    public void opGear(GameTestHelper h) {
        PvpScenarios.opGear(h);
    }

    @GameTest(template = "pvp_analysis:arena", batch = "adminIntervention", timeoutTicks = PvpScenarios.TIMEOUT)
    public void adminIntervention(GameTestHelper h) {
        PvpScenarios.adminIntervention(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void fakePlayers(GameTestHelper h) {
        PvpScenarios.fakePlayers(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void fakePlayersInRealFights(GameTestHelper h) {
        PvpScenarios.fakePlayersInRealFights(h);
    }

    @GameTest(template = "pvp_analysis:arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public void fakePlayerInASpar(GameTestHelper h) {
        PvpScenarios.fakePlayerInASpar(h);
    }

    @GameTest(template = "pvp_analysis:arena", batch = "fakePlayersSetting", timeoutTicks = PvpScenarios.TIMEOUT)
    public void fakePlayersSetting(GameTestHelper h) {
        PvpScenarios.fakePlayersSetting(h);
    }
}
