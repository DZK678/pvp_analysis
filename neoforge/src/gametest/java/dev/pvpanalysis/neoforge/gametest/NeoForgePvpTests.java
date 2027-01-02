package dev.pvpanalysis.neoforge.gametest;

import dev.pvpanalysis.Constants;
import dev.pvpanalysis.gametest.PvpScenarios;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Constants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NeoForgePvpTests {
    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void duel(GameTestHelper h) {
        PvpScenarios.duel(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void anchorAndCombatLog(GameTestHelper h) {
        PvpScenarios.anchorAndCombatLog(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void modernMelee(GameTestHelper h) {
        PvpScenarios.modernMelee(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void taggedSpear(GameTestHelper h) {
        PvpScenarios.taggedSpear(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void raisedSpear(GameTestHelper h) {
        PvpScenarios.raisedSpear(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void survivalIq(GameTestHelper h) {
        PvpScenarios.survivalIq(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void armorSprintAndPunish(GameTestHelper h) {
        PvpScenarios.armorSprintAndPunish(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void secondAppleIsWasted(GameTestHelper h) {
        PvpScenarios.secondAppleIsWasted(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void spearLunge(GameTestHelper h) {
        PvpScenarios.spearLunge(h);
    }

    @GameTest(template = "arena", batch = "disconnects", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void disconnects(GameTestHelper h) {
        PvpScenarios.disconnects(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void menu(GameTestHelper h) {
        PvpScenarios.menu(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void kitOfAFight(GameTestHelper h) {
        PvpScenarios.kitOfAFight(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void kitMenu(GameTestHelper h) {
        PvpScenarios.kitMenu(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void interruptedActions(GameTestHelper h) {
        PvpScenarios.interruptedActions(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void knockbackIsNotAJump(GameTestHelper h) {
        PvpScenarios.knockbackIsNotAJump(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void debuffsAndKit(GameTestHelper h) {
        PvpScenarios.debuffsAndKit(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void spar(GameTestHelper h) {
        PvpScenarios.spar(h);
    }

    @GameTest(template = "arena", batch = "reset", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void reset(GameTestHelper h) {
        PvpScenarios.reset(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void exportDataset(GameTestHelper h) {
        PvpScenarios.exportDataset(h, "neoforge");
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void telemetry(GameTestHelper h) {
        PvpScenarios.telemetry(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void exposure(GameTestHelper h) {
        PvpScenarios.exposure(h);
    }

    @GameTest(template = "arena", batch = "precision", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void precision(GameTestHelper h) {
        PvpScenarios.precision(h);
    }

    @GameTest(template = "arena", batch = "opGear", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void opGear(GameTestHelper h) {
        PvpScenarios.opGear(h);
    }

    @GameTest(template = "arena", batch = "adminIntervention", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void adminIntervention(GameTestHelper h) {
        PvpScenarios.adminIntervention(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void fakePlayers(GameTestHelper h) {
        PvpScenarios.fakePlayers(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void fakePlayersInRealFights(GameTestHelper h) {
        PvpScenarios.fakePlayersInRealFights(h);
    }

    @GameTest(template = "arena", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void fakePlayerInASpar(GameTestHelper h) {
        PvpScenarios.fakePlayerInASpar(h);
    }

    @GameTest(template = "arena", batch = "fakePlayersSetting", timeoutTicks = PvpScenarios.TIMEOUT)
    public static void fakePlayersSetting(GameTestHelper h) {
        PvpScenarios.fakePlayersSetting(h);
    }
}
