package dev.pvpanalysis;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Singleplayer and Open to LAN run the server inside the client, so nothing may be limited to dedicated servers. */
class IntegratedServerTest {
    @Test
    void everyMixinAppliesOnBothSides() throws IOException {
        JsonObject config = json("src/main/resources/pvp_analysis.mixins.json");
        assertFalse(config.has("server"), "the 'server' list is skipped on clients");
        List<String> listed = config.getAsJsonArray("mixins").asList().stream().map(e -> e.getAsString()).toList();
        try (Stream<Path> files = Files.list(Path.of("src/main/java/dev/pvpanalysis/mixin"))) {
            assertEquals(files.map(f -> f.getFileName().toString().replace(".java", "")).sorted().toList(),
                    listed.stream().sorted().toList());
        }
    }

    @Test
    void loadersDoNotRequireADedicatedServer() throws IOException {
        JsonObject entrypoints = json("../fabric/src/main/resources/fabric.mod.json").getAsJsonObject("entrypoints");
        assertFalse(entrypoints.has("server"), "the 'server' entrypoint is skipped on clients");
        for (String loader : List.of("fabric", "neoforge")) {
            try (Stream<Path> files = Files.walk(Path.of("..", loader, "src/main/java"))) {
                for (Path f : files.filter(Files::isRegularFile).toList()) {
                    String source = Files.readString(f);
                    assertFalse(source.contains("isDedicatedServer") || source.contains("DedicatedServerModInitializer")
                            || source.contains("Dist.DEDICATED_SERVER"), f.toString());
                }
            }
        }
    }

    private static JsonObject json(String file) throws IOException {
        return JsonParser.parseString(Files.readString(Path.of(file))).getAsJsonObject();
    }
}
