package dev.pvpanalysis.core.spar;

import dev.pvpanalysis.core.Notifier;
import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Texts;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Who agreed to spar with whom. Server-thread only, in memory only. Nothing can be agreed or ended while either
 * player is in a fight, so a losing player can neither turn it into a spar nor the other way round. Whether a fight is
 * a spar is decided once, when it starts (see {@code CombatSession}).
 * <p>
 * Actions return an error for the player who asked, or null on success; successes are announced through the notifier.
 * These messages ignore silentTracking: a player only gets them after taking part, or as a request from someone.
 */
public final class SparManager {
    public record Invite(UUID from, String fromName, UUID to, String toName, long sentAt) {
        private boolean involves(UUID player) {
            return from.equals(player) || to.equals(player);
        }
    }

    public record Spar(UUID a, String aName, UUID b, String bName, long startedAt) {
        private boolean involves(UUID player) {
            return a.equals(player) || b.equals(player);
        }

        public UUID partner(UUID player) {
            return a.equals(player) ? b : a;
        }

        public String partnerName(UUID player) {
            return a.equals(player) ? bName : aName;
        }
    }

    private final Supplier<PvpConfig> config;
    private final LongSupplier clock;
    private final Predicate<UUID> inFight;
    private final Notifier notifier;
    /** Oldest first. */
    private final List<Invite> invites = new ArrayList<>();
    /** At most one per player. */
    private final List<Spar> spars = new ArrayList<>();

    public SparManager(Supplier<PvpConfig> config, LongSupplier clock, Predicate<UUID> inFight, Notifier notifier) {
        this.config = config;
        this.clock = clock;
        this.inFight = inFight;
        this.notifier = notifier;
    }

    // ---- State ----

    public boolean areSparring(UUID a, UUID b) {
        Spar s = current(a);
        return s != null && s.partner(a).equals(b);
    }

    /** The running spar of this player, or null. */
    public Spar current(UUID player) {
        for (Spar s : spars) {
            if (s.involves(player)) return isOver(s) ? null : s;
        }
        return null;
    }

    public long secondsLeft(Spar s) {
        return Math.max(0, (endsAt(s) - clock.getAsLong() + 999) / 1000);
    }

    public List<Invite> incoming(UUID player) {
        return invites.stream().filter(i -> i.to.equals(player) && !isOver(i)).toList();
    }

    public List<Invite> outgoing(UUID player) {
        return invites.stream().filter(i -> i.from.equals(player) && !isOver(i)).toList();
    }

    // The limits are read live, so a change applies to running spars and open requests at once
    private long endsAt(Spar s) {
        return s.startedAt + config.get().sparDurationMinutes * 60_000L;
    }

    private boolean isOver(Spar s) {
        return !config.get().sparEnabled || clock.getAsLong() >= endsAt(s);
    }

    private boolean isOver(Invite i) {
        return !config.get().sparEnabled
                || clock.getAsLong() - i.sentAt >= config.get().sparInviteTimeoutSeconds * 1000L;
    }

    // ---- Actions ----

    /** Asks a player to spar, or accepts when that player has already asked. */
    public Msg request(UUID from, String fromName, UUID to, String toName) {
        if (from.equals(to)) return Texts.SPAR_SELF.of();
        Msg error = blocked(from, to, toName);
        if (error != null) return error;
        for (Invite i : incoming(from)) {
            if (i.from.equals(to)) return start(i);
        }
        if (outgoing(from).stream().anyMatch(i -> i.to.equals(to))) return Texts.SPAR_ALREADY_ASKED.of(toName);
        invites.add(new Invite(from, fromName, to, toName, clock.getAsLong()));
        notifier.message(from, Texts.SPAR_REQUESTED.of(toName, config.get().sparInviteTimeoutSeconds));
        notifier.sparInvite(to, fromName);
        return null;
    }

    /** @param name who sent the request; may be null when there is only one */
    public Msg accept(UUID player, String name) {
        Msg error = unclear(player, name);
        if (error != null) return error;
        Invite i = find(player, name);
        error = blocked(player, i.from, i.fromName);
        return error != null ? error : start(i);
    }

    /** @param name who sent the request; may be null when there is only one */
    public Msg decline(UUID player, String name) {
        Msg error = unclear(player, name);
        if (error != null) return error;
        Invite i = find(player, name);
        invites.remove(i);
        notifier.message(i.to, Texts.SPAR_DECLINED_OWN.of(i.fromName));
        notifier.message(i.from, Texts.SPAR_DECLINED.of(i.toName));
        return null;
    }

    public Msg off(UUID player) {
        Spar s = current(player);
        if (s == null) return Texts.SPAR_NONE.of();
        if (inFight.test(s.a) || inFight.test(s.b)) return Texts.SPAR_IN_FIGHT.of(s.partnerName(player));
        end(s);
        return null;
    }

    /** Why these two cannot agree on a spar right now; null when they can. */
    private Msg blocked(UUID player, UUID other, String otherName) {
        if (!config.get().sparEnabled) return Texts.SPAR_DISABLED.of();
        Spar own = current(player);
        if (own != null) return Texts.SPAR_ALREADY.of(own.partnerName(player));
        if (current(other) != null) return Texts.SPAR_OTHER_BUSY.of(otherName);
        return inFight.test(player) || inFight.test(other) ? Texts.SPAR_IN_FIGHT.of(otherName) : null;
    }

    /** Why the request the player answers cannot be picked; null when {@link #find} gives it. */
    private Msg unclear(UUID player, String name) {
        List<Invite> open = incoming(player);
        if (name != null) return find(player, name) == null ? Texts.SPAR_NO_REQUEST_FROM.of(name) : null;
        if (open.isEmpty()) return Texts.SPAR_NO_REQUESTS.of();
        return open.size() == 1 ? null
                : Texts.SPAR_CHOOSE.of(String.join(", ", open.stream().map(Invite::fromName).toList()));
    }

    private Invite find(UUID player, String name) {
        return incoming(player).stream().filter(i -> name == null || i.fromName.equalsIgnoreCase(name))
                .findFirst().orElse(null);
    }

    private Msg start(Invite i) {
        invites.remove(i);
        spars.removeIf(s -> s.involves(i.from) || s.involves(i.to)); // over, but not cleaned up by a tick yet
        dropInvites(i.from);
        dropInvites(i.to);
        spars.add(new Spar(i.from, i.fromName, i.to, i.toName, clock.getAsLong()));
        int minutes = config.get().sparDurationMinutes;
        notifier.message(i.from, Texts.SPAR_STARTED.of(i.toName, minutes));
        notifier.message(i.to, Texts.SPAR_STARTED.of(i.fromName, minutes));
        return null;
    }

    // ---- Life cycle ----

    /** Ends what ran out of time, or everything once spars are turned off. */
    public void tick() {
        for (Spar s : List.copyOf(spars)) if (isOver(s)) end(s);
        for (Invite i : List.copyOf(invites)) if (isOver(i)) drop(i);
    }

    public void onQuit(UUID player) {
        end(player);
    }

    /** Ends the player's spar and requests whatever they are doing, unlike {@link #off}. */
    public void end(UUID player) {
        for (Spar s : List.copyOf(spars)) if (s.involves(player)) end(s);
        dropInvites(player);
    }

    /** Ends every spar and request and tells the players, unlike {@link #clear}. */
    public void endAll() {
        for (Spar s : List.copyOf(spars)) end(s);
        for (Invite i : List.copyOf(invites)) drop(i);
    }

    public void clear() {
        spars.clear();
        invites.clear();
    }

    private void end(Spar s) {
        spars.remove(s);
        notifier.message(s.a, Texts.SPAR_OVER.of(s.bName));
        notifier.message(s.b, Texts.SPAR_OVER.of(s.aName));
    }

    private void dropInvites(UUID player) {
        for (Invite i : List.copyOf(invites)) if (i.involves(player)) drop(i);
    }

    private void drop(Invite i) {
        invites.remove(i);
        notifier.message(i.from, Texts.SPAR_REQUEST_GONE.of(i.toName));
    }
}
