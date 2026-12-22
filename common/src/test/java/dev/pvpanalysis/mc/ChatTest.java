package dev.pvpanalysis.mc;

import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Texts;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Tier colours in chat. The plain text stays what it was: game tests and players' log filters match on it. */
class ChatTest {
    private static final int GRAY = 0xAAAAAA;
    private static final int WHITE = 0xFFFFFF;

    /** The text in runs of one colour each, as it is drawn. */
    private static List<String> runs(Component c) {
        List<String> runs = new ArrayList<>();
        c.visit((style, text) -> {
            String colour = String.format("%06X ", style.getColor().getValue());
            int last = runs.size() - 1;
            if (last >= 0 && runs.get(last).startsWith(colour)) runs.set(last, runs.get(last) + text);
            else runs.add(colour + text);
            return Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);
        return runs;
    }

    private static String run(int colour, String text) {
        return String.format("%06X %s", colour, text);
    }

    @Test
    void tierValueTakesTheTierColour() {
        Component line = Chat.line(Texts.TIER.of(), Msg.literal("MT3"), PvpTier.MT3.color());
        assertEquals("Tier: MT3", line.getString());
        assertEquals(List.of(run(GRAY, "Tier: "), run(0xB794F2, "MT3")), runs(line));
    }

    @Test
    void topRowColoursOnlyTheBracket() {
        Msg value = Texts.TOP_ROW_SKILL.of("720", "1012");
        Component row = Chat.topRow(2, "LT1", PvpTier.MT3, value);
        assertEquals("2. LT1 [MT3]: 720 (Elo 1012)", row.getString());
        assertEquals(List.of(run(GRAY, "2. LT1 "), run(0xB794F2, "[MT3]"), run(GRAY, ": "),
                run(WHITE, "720 (Elo 1012)")), runs(row), "a player named like a tier stays grey");
    }
}
