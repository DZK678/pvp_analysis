package dev.pvpanalysis.core.storage;

import dev.pvpanalysis.core.model.FightRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StorageManagerTest {
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    @TempDir
    Path dir;

    private static String line(UUID player, long timestamp) {
        FightRecord r = new FightRecord();
        r.fightId = new UUID(1, timestamp);
        r.timestamp = timestamp;
        FightRecord.Participant p = new FightRecord.Participant();
        p.uuid = player;
        p.name = "x";
        r.participants.add(p);
        return StorageManager.GSON.toJson(r);
    }

    @Test
    void timestampIsReadWithoutParsing() {
        assertEquals(1234, StorageManager.timestampOf(line(A, 1234)));
        assertEquals(7, StorageManager.timestampOf("{\"timestamp\":7}"));
    }

    @Test
    void unreadableTimestampIsUnknown() {
        assertEquals(-1, StorageManager.timestampOf("{}"));
        assertEquals(-1, StorageManager.timestampOf("{\"timestamp\":"));
        assertEquals(-1, StorageManager.timestampOf("{\"timestamp\":17"), "cut off by a crash");
        assertEquals(-1, StorageManager.timestampOf("{\"timestamp\":x}"));
        assertEquals(-1, StorageManager.timestampOf("{\"timestamp\":99999999999999999999,"));
    }

    @Test
    void periodQueryReadsPastOtherPlayersAndBrokenLinesAndStopsAtTheLimit() throws Exception {
        String history = String.join("\n",
                line(A, 100), // after an older fight, so never reached
                line(B, 400),
                line(A, 500),
                "{\"fight_id\":\"cut\",\"timestamp\":1",
                line(B, 600),
                line(A, 700)) + "\n";
        Files.writeString(dir.resolve("fights_history.jsonl"), history);
        StorageManager storage = new StorageManager(dir);
        try {
            assertEquals(List.of(700L, 500L), timestamps(storage, 450));
            assertEquals(List.of(700L, 500L, 100L), timestamps(storage, 0));
            assertEquals(700, storage.lastFight(A).get().timestamp);
            assertEquals(600, storage.lastFight(B).get().timestamp);
        } finally {
            storage.close();
        }
    }

    private static List<Long> timestamps(StorageManager storage, long since) throws Exception {
        return storage.fightsSince(A, since).get().stream().map(r -> r.timestamp).toList();
    }
}
