package dev.pvpanalysis.mc;

import dev.pvpanalysis.core.model.PlayerProfile;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PvpCommandsTest {
    private static final UUID SELF = new UUID(0, 1);
    private static final UUID OTHER = new UUID(0, 2);

    @Test
    void ownMenuButtonNeedsNoName() {
        // The stored name is stale after a rename: "/pvp menu OldName" would need viewOthers
        PlayerProfile own = new PlayerProfile(SELF, "OldName", 1000);
        assertEquals("/pvp menu", PvpCommands.menuCommand(SELF, own));
    }

    @Test
    void anotherPlayersMenuButtonGoesByUuid() {
        PlayerProfile other = new PlayerProfile(OTHER, "Renamed", 1000);
        assertEquals("/pvp menu " + OTHER, PvpCommands.menuCommand(SELF, other));
    }

    @Test
    void dossierSuggestsWholeDaysOnly() {
        assertEquals(java.util.List.of("7d", "30d"), PvpCommands.DOSSIER_PERIODS);
        assertFalse(PvpCommands.DOSSIER_PERIODS.stream().anyMatch(p -> p.endsWith("h")));
        assertTrue(PvpCommands.LOSS_PERIODS.contains("24h"));
    }
}
