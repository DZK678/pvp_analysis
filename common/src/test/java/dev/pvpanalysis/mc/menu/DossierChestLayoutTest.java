package dev.pvpanalysis.mc.menu;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DossierChestLayoutTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void barShowsTenths() {
        assertEquals("□□□□□□□□□□", DossierChestLayout.bar(0));
        assertEquals("■■■■□□□□□□", DossierChestLayout.bar(0.42));
        assertEquals("■■■■■■■■■■", DossierChestLayout.bar(1));
    }

    @Test
    void barClampsProgressOutsideTheRange() {
        assertEquals("□□□□□□□□□□", DossierChestLayout.bar(-0.5));
        assertEquals("■■■■■■■■■■", DossierChestLayout.bar(1.7));
        assertEquals("□□□□□□□□□□", DossierChestLayout.bar(Double.NaN));
    }
}
