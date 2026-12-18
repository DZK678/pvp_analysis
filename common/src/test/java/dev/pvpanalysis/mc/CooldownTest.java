package dev.pvpanalysis.mc;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rate limit behind the dossier hotkey and the history commands. */
class CooldownTest {
    private final Cooldown<Object> cooldown = new Cooldown<>(1000);
    private final Object player = new Object();

    @Test
    void refusedAttemptsDoNotRestartTheCooldown() {
        assertTrue(cooldown.tryUse(player, 5000));
        assertFalse(cooldown.tryUse(player, 5600));
        assertFalse(cooldown.tryUse(player, 5999));
        assertTrue(cooldown.tryUse(player, 6000), "a second after the last accepted request");
        assertFalse(cooldown.tryUse(player, 6500));
    }

    @Test
    void playersDoNotShareACooldown() {
        assertTrue(cooldown.tryUse(player, 5000));
        assertTrue(cooldown.tryUse(new Object(), 5000));
    }
}
