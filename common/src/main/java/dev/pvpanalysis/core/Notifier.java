package dev.pvpanalysis.core;

import dev.pvpanalysis.core.review.SparReport;
import dev.pvpanalysis.core.text.Msg;

import java.util.UUID;

/** Chat to one player. Players who are offline are skipped. */
public interface Notifier {
    void message(UUID to, Msg text);

    /** {@code from} asks the player to spar; the message has buttons to answer. */
    void sparInvite(UUID to, String from);

    void sparReport(UUID to, SparReport report);
}
