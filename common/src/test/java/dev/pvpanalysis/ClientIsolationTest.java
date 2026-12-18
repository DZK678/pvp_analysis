package dev.pvpanalysis;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Client classes must never be reachable from code a dedicated server loads: only the client package may use
 * net.minecraft.client, and only loader client entrypoints (outside common) may use the client package.
 */
class ClientIsolationTest {
    private static final Path SOURCES = Path.of("src/main/java/dev/pvpanalysis");

    @Test
    void serverCodeDoesNotTouchClientClasses() throws IOException {
        assertTrue(Files.isRegularFile(SOURCES.resolve("client/PvpDossierScreen.java")), "sources found");
        List<String> offenders;
        try (Stream<Path> files = Files.walk(SOURCES)) {
            offenders = files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> !f.startsWith(SOURCES.resolve("client")))
                    .filter(f -> {
                        try {
                            String s = Files.readString(f);
                            return s.contains("net.minecraft.client") || s.contains("dev.pvpanalysis.client");
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                    })
                    .map(Path::toString).toList();
        }
        assertEquals(List.of(), offenders);
    }
}
