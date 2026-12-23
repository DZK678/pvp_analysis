package dev.pvpanalysis.core.combat;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.cost.CombatCostTracker;
import dev.pvpanalysis.core.model.CobwebTrap;
import dev.pvpanalysis.core.model.DamageBucket;
import dev.pvpanalysis.core.model.DamageKind;
import dev.pvpanalysis.core.model.DeathCause;
import dev.pvpanalysis.core.model.DebuffThrow;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.DisconnectStatus;
import dev.pvpanalysis.core.model.EndReason;
import dev.pvpanalysis.core.model.Hit;
import dev.pvpanalysis.core.model.HitReach;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.Meal;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.model.Vulnerability;
import dev.pvpanalysis.core.model.WeaponKind;
import dev.pvpanalysis.core.technique.Technique;
import dev.pvpanalysis.core.technique.TechniqueDetector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Tracks who is fighting whom. Server-thread only. Time is measured in server ticks passed to {@link #tick};
 * sessions are closed at the end of a tick because some facts (crits) arrive after the killing blow.
 */
public final class CombatSessionManager {
    private static final long NEVER = Long.MIN_VALUE / 2;
    /** A shield block this long before the first damage still belongs to the fight. */
    private static final int OPENER_TICKS = 40;
    /** Out of every cobweb for longer than this, the victim has escaped and can be caught again. */
    private static final int WEB_ESCAPE_TICKS = 10;

    /** Something one player did against another before their fight existed; credited when it starts. */
    private record Opener(UUID player, UUID opponent, long tick, Consumer<ParticipantState> credit) {
    }

    private final Supplier<PvpConfig> config;
    private final TechniqueDetector detector;
    private final Function<UUID, PlayerSnapshot> snapshots;
    private final LongSupplier clock;
    private final Function<UUID, List<ItemInfo>> killLogger;
    private final Consumer<CombatSession> onStart;
    private final Consumer<CombatSession> onEnd;
    private final BiPredicate<UUID, UUID> sparring;
    private final BiConsumer<Set<UUID>, CombatSession> onSparBroken;

    private final Set<CombatSession> sessions = new LinkedHashSet<>();
    /** Only players whose combat tag is running. */
    private final Map<UUID, CombatSession> tagged = new HashMap<>();
    private final Map<UUID, Long> lastActivity = new HashMap<>();
    private final List<Opener> openers = new ArrayList<>();
    private long now;

    /**
     * @param killLogger   kills a combat logger (only with killOnCombatLog) and returns the loot that dropped
     * @param sparring     whether a fight that starts between these two is a spar
     * @param onSparBroken gets the sparring pair when others join their fight, which makes it a rated one
     */
    public CombatSessionManager(Supplier<PvpConfig> config, TechniqueDetector detector,
                                Function<UUID, PlayerSnapshot> snapshots, LongSupplier clock,
                                Function<UUID, List<ItemInfo>> killLogger, Consumer<CombatSession> onStart, Consumer<CombatSession> onEnd,
                                BiPredicate<UUID, UUID> sparring, BiConsumer<Set<UUID>, CombatSession> onSparBroken) {
        this.config = config;
        this.detector = detector;
        this.snapshots = snapshots;
        this.clock = clock;
        this.killLogger = killLogger;
        this.onStart = onStart;
        this.onEnd = onEnd;
        this.sparring = sparring;
        this.onSparBroken = onSparBroken;
    }

    public long now() {
        return now;
    }

    public boolean isInCombat(UUID player) {
        ParticipantState p = active(player);
        return p != null && p.status == ParticipantState.Status.ACTIVE && !expired(p);
    }

    /** True until the player's fight is closed: the tag may have run out a tick before that. */
    public boolean isEngaged(UUID player) {
        return tagged.containsKey(player);
    }

    public Collection<CombatSession> sessions() {
        return List.copyOf(sessions);
    }

    private ParticipantState active(UUID player) {
        CombatSession s = tagged.get(player);
        return s == null ? null : s.participants.get(player);
    }

    private boolean expired(ParticipantState p) {
        // Reads the live config, so a timeout change applies to running fights at once
        return now - p.lastHitTick > config.get().combatTimeoutSeconds * 20L;
    }

    /** Own movement, look, item use or attack. Used only for the AFK check. */
    public void onActivity(UUID player) {
        lastActivity.put(player, now);
    }

    private boolean recentlyActive(UUID player) {
        return now - lastActivity.getOrDefault(player, NEVER) <= config.get().afkSeconds * 20;
    }

    public void onHit(Hit hit) {
        if (hit.attacker().equals(hit.victim()) || !(hit.amount() > 0)) return;
        onActivity(hit.attacker());

        boolean created = !tagged.containsKey(hit.attacker()) && !tagged.containsKey(hit.victim());
        CombatSession session = sessionFor(hit.attacker(), hit.victim());
        ParticipantState a = join(session, hit.attacker());
        ParticipantState v = join(session, hit.victim());
        if (created) {
            a.initiator = true;
            if (sparring.test(a.uuid, v.uuid)) session.sparPair = Set.of(a.uuid, v.uuid);
        }
        session.touch(now, clock.getAsLong());

        a.lastHitTick = v.lastHitTick = now;
        a.notAfk = true;
        v.notAfk |= recentlyActive(v.uuid);
        v.lastAttacker = a.uuid;

        a.dealt += hit.amount();
        a.dealtThisLife += hit.amount();
        v.taken += hit.amount();
        a.damageTo.merge(v.uuid, hit.amount(), Double::sum);
        v.damageFromThisLife.merge(a.uuid, hit.amount(), Double::sum);
        v.armorDurabilityLost += hit.armorWear();
        a.armorDurabilityDealt += hit.armorWear();
        a.hitsDealt++;
        v.hitsTaken++;
        v.combo = 0;
        boolean melee = hit.kind() == DamageKind.MELEE;
        a.telemetry.dealt(v.uuid, hit.amount(), DamageBucket.of(hit.kind(), hit.weapon(), hit.spear()), melee,
                hit.attackCharge(), now);
        v.telemetry.struckBy(a.uuid, now);

        boolean maceSmash = detector.isSmash(hit.weapon().weaponKind(), hit.fallDistance());
        switch (hit.kind()) {
            case MELEE -> {
                a.meleeHits++;
                if (hit.sprint()) a.sprintHits++;
                if (detector.punishesBreak(a.uuid, v.uuid, now)) a.punishedBreaks++;
                v.meleeHitsTaken++;
                a.combo++;
                a.maxCombo = Math.max(a.maxCombo, a.combo);
                if (a.combo == 3) {
                    a.addTechniques(List.of(Technique.COMBO));
                    a.comboHits += 3;
                } else if (a.combo > 3) {
                    a.comboHits++;
                }
                if (!Double.isNaN(hit.attackCharge())) {
                    a.chargeSum += Math.max(0, Math.min(1, hit.attackCharge()));
                    a.chargedHits++;
                }
                if (hit.spear()) {
                    a.spearHits++;
                    a.spearDamage += hit.amount();
                } else if (hit.weapon().weaponKind() == WeaponKind.MACE) {
                    a.maceDamage += hit.amount();
                    a.maceHits++;
                }
                if (maceSmash) a.burstTo.merge(v.uuid, hit.amount(), Double::sum);
            }
            case RANGED -> {
                a.rangedDamage += hit.amount();
                if (a.lastRangedHitTick != now) { // multishot/piercing count once
                    a.lastRangedHitTick = now;
                    a.rangedHits++;
                }
            }
            case CRYSTAL, ANCHOR, CART -> {
                a.explosionDamage += hit.amount();
                if (hit.kind() == DamageKind.CART) a.cartDamage += hit.amount();
                a.burstTo.merge(v.uuid, hit.amount(), Double::sum);
            }
            case OTHER -> {
            }
        }
        // A shield break right before the first damage happened outside the session: credit it now
        if (created && detector.recentlyDisabledShield(a.uuid, v.uuid, now)) a.shieldsDisabled++;
        if (created) creditOpeners(session, a.uuid, v.uuid);
        // After the openers: the first hit already sees a shield broken before the fight
        a.telemetry.reactions.hit(v.uuid, melee && !hit.spear() && maceSmash, now);
        v.telemetry.reactions.struck(hit.amount(), melee, hit.victimConsuming(), now);
        a.addTechniques(detector.onHit(hit, now));

        if (created) onStart.accept(session);
    }

    public void onCrit(UUID attacker, UUID victim) {
        ParticipantState a = inSessionWith(attacker, victim);
        if (a == null) return;
        a.crits++;
        a.telemetry.crit(now);
        if (detector.inPunishWindow(attacker, victim, now)) a.punishCrits++;
        a.addTechniques(detector.onCrit(attacker, victim, now));
    }

    /** A hit fully absorbed by a shield, without details on how it was blocked. */
    public void onShieldHit(UUID attacker, UUID victim, boolean disabled, WeaponKind weapon) {
        onShieldHit(attacker, victim, disabled, weapon, -1, 0);
    }

    /**
     * A hit fully absorbed by a shield: keeps an existing fight alive but never starts one. A block just before the
     * first damage is still credited to the fight.
     *
     * @param ticksUsingShield how long the victim had the shield raised; negative when unknown
     * @param attackerFall     the attacker's fall distance, for blocked mace smashes
     */
    public void onShieldHit(UUID attacker, UUID victim, boolean disabled, WeaponKind weapon,
                            int ticksUsingShield, double attackerFall) {
        onActivity(attacker);
        onActivity(victim); // holding a shield up is using an item
        if (disabled) detector.onShieldDisabled(attacker, victim, now, weapon);
        boolean parry = !disabled && ticksUsingShield >= 0 && detector.isParry(ticksUsingShield);
        boolean maceBlock = !disabled && detector.isSmash(weapon, attackerFall);
        long at = now;
        Consumer<ParticipantState> block = d -> {
            if (disabled) d.telemetry.reactions.shieldDisabled(at);
            d.telemetry.reactions.blocked();
            d.shieldBlocks++;
            if (parry) {
                d.shieldParries++;
                d.addTechniques(List.of(Technique.SHIELD_PARRY));
            }
            if (maceBlock) d.addTechniques(List.of(Technique.MACE_BLOCK));
        };
        ParticipantState a = inSessionWith(attacker, victim);
        if (a == null) {
            openers.add(new Opener(victim, attacker, now, block));
            openers.add(new Opener(attacker, victim, now, s -> {
                s.hitsBlocked++;
                if (disabled) openShieldWindow(s, victim, at);
            }));
            return;
        }
        ParticipantState v = tagged.get(attacker).participants.get(victim);
        a.lastHitTick = v.lastHitTick = now;
        v.lastAttacker = attacker;
        v.notAfk = true;
        a.combo = 0;
        a.hitsBlocked++;
        if (disabled) {
            a.shieldsDisabled++;
            openShieldWindow(a, victim, now);
        }
        if (detector.isSmash(weapon, attackerFall)) a.telemetry.reactions.contact(now);
        block.accept(v);
    }

    /** For the breaker only, not for their teammates. */
    private static void openShieldWindow(ParticipantState breaker, UUID victim, long tick) {
        breaker.telemetry.reactions.open(Vulnerability.SHIELD_DISABLED, victim,
                tick + Reactions.SHIELD_DISABLED_TICKS, true);
    }

    private void creditOpeners(CombatSession session, UUID a, UUID b) {
        openers.removeIf(o -> {
            boolean pair = o.player.equals(a) && o.opponent.equals(b) || o.player.equals(b) && o.opponent.equals(a);
            if (!pair || now - o.tick > OPENER_TICKS) return false;
            o.credit.accept(session.participants.get(o.player));
            return true;
        });
    }

    /** The attacker's state when both players are tagged in the same fight (the victim may have just died). */
    private ParticipantState inSessionWith(UUID attacker, UUID victim) {
        CombatSession s = tagged.get(attacker);
        return s != null && s.participants.containsKey(victim) ? s.participants.get(attacker) : null;
    }

    public void onSlotSwap(UUID player, ItemInfo from, ItemInfo to) {
        onActivity(player);
        List<Technique> found = detector.onSlotSwap(player, now, from, to);
        ParticipantState p = active(player);
        if (p != null) p.addTechniques(found);
    }

    public void onShot(UUID player) {
        onActivity(player);
        ParticipantState p = active(player);
        if (p == null || p.lastShotTick == now) return;
        p.lastShotTick = now;
        p.rangedShots++;
    }

    /** Called every tick while the player glides with an elytra. */
    public void onGliding(UUID player) {
        detector.onGliding(player, now);
        if (isInCombat(player)) active(player).telemetry.gliding(now, atAction(player));
    }

    /** True in the tick of the last blow of the player's fight. */
    private boolean atAction(UUID player) {
        return tagged.get(player).lastActionTick >= now;
    }

    /** Health / max health right after it changed. */
    public void onHealth(UUID player, double fraction) {
        if (isInCombat(player)) active(player).telemetry.health(fraction, atAction(player));
    }

    /** Called every tick of a fight with health / max health and the connection latency. */
    public void onVitals(UUID player, double healthFraction, int pingMs) {
        if (isInCombat(player)) {
            active(player).telemetry.vitals(healthFraction, pingMs, now, atAction(player));
        }
    }

    /**
     * Damage no other player dealt. It stays out of everything that is rated.
     *
     * @param self the player's own doing
     */
    public void onEnvironmentDamage(UUID player, double amount, boolean self) {
        if (isInCombat(player) && amount > 0) active(player).telemetry.environment(amount, self, atAction(player));
    }

    /**
     * What the player is eating or drinking; called every tick of a fight.
     *
     * @param ticks how long the use has lasted; negative when the player is not eating or drinking
     * @return true once per use, when {@link #onConsumingSeen} should say who is near enough to use it
     */
    public boolean onConsuming(UUID player, int ticks) {
        if (!isInCombat(player)) return false;
        ParticipantState p = active(player);
        Reactions r = p.telemetry.reactions;
        if (r.useEnded(ticks)) endUse(p, false);
        return ticks >= 0 && r.using(ticks, atAction(player));
    }

    /** @param near the active opponents close enough to punish the use that has just been reported */
    public void onConsumingSeen(UUID player, Set<UUID> near) {
        if (!isInCombat(player)) return;
        CombatSession s = tagged.get(player);
        boolean inFight = s.participants.get(player).telemetry.reactions.useInFight();
        for (UUID id : near) {
            ParticipantState o = s.participants.get(id);
            // The window closes with the use, not after a time
            if (o != null) o.telemetry.reactions.open(Vulnerability.CONSUMING, player, Long.MAX_VALUE, inFight);
        }
    }

    /** The food or drink was finished; ignored when no use of one is tracked. */
    public void onConsumeFinished(UUID player) {
        if (!isInCombat(player)) return;
        ParticipantState p = active(player);
        if (p.telemetry.reactions.isUsing()) endUse(p, true);
    }

    private void endUse(ParticipantState p, boolean finished) {
        p.telemetry.reactions.endUse(finished);
        for (ParticipantState o : tagged.get(p.uuid).participants.values()) {
            o.telemetry.reactions.close(Vulnerability.CONSUMING, p.uuid);
        }
    }

    /** Called every tick of a fight while the player is in water. */
    public void onWater(UUID player) {
        if (isInCombat(player)) active(player).telemetry.reactions.water(atAction(player));
    }

    /**
     * Called every tick of a fight, after {@link #onVitals}.
     *
     * @return true when the player is under threat with no totem in either hand, so {@link #onTotemless} wants to
     * know about a spare one
     */
    public boolean onTotemCheck(UUID player, boolean inHand) {
        if (!isInCombat(player)) return false;
        Telemetry t = active(player).telemetry;
        return t.reactions.totemCheck(inHand, t.lowHealth(), now);
    }

    /** @param spare there is a totem in the inventory */
    public void onTotemless(UUID player, boolean spare) {
        if (isInCombat(player)) active(player).telemetry.reactions.totemless(spare, atAction(player));
    }

    /**
     * A main hand swing with a mace. Neither this nor {@link #onMaceSwing} counts as activity: they must not touch
     * the AFK check.
     *
     * @return true when this swing could turn out to be a missed smash, so it is worth looking for opponents
     */
    public boolean wantsMaceSwing(UUID player, double fallDistance) {
        return isInCombat(player) && detector.isSmash(WeaponKind.MACE, fallDistance)
                && active(player).telemetry.reactions.canSwing(now);
    }

    /** @param near the active opponents close enough to have been the target */
    public void onMaceSwing(UUID player, Set<UUID> near) {
        if (isInCombat(player)) active(player).telemetry.reactions.swing(near, now);
    }

    /**
     * Called every tick of a fight.
     *
     * @param landed the player stands on the ground or is in water
     */
    public void onFalling(UUID player, boolean landed) {
        if (!isInCombat(player)) return;
        boolean atAction = atAction(player);
        Set<UUID> opponents = active(player).telemetry.reactions.falling(landed, now, atAction);
        if (opponents == null) return;
        CombatSession s = tagged.get(player);
        for (UUID id : opponents) {
            ParticipantState o = s.participants.get(id);
            if (o != null && o.status == ParticipantState.Status.ACTIVE) {
                o.telemetry.reactions.open(Vulnerability.MACE_MISS, player, now + Reactions.MACE_RECOVERY_TICKS, atAction);
            }
        }
    }

    /** Damage of a real fall, which {@link #onEnvironmentDamage} is told about as well. */
    public void onFallDamage(UUID player, double amount) {
        if (isInCombat(player) && amount > 0) {
            active(player).telemetry.reactions.fallDamage(amount, now, atAction(player));
        }
    }

    /** An answered latency probe. Like the vanilla ping it describes the connection, so it always counts. */
    public void onRtt(UUID player, double millis) {
        if (isInCombat(player)) active(player).telemetry.precision.rtt(millis, now);
    }

    /**
     * A melee attack has touched an opponent, damaging or not; called when it is over, so a first hit has started
     * the fight and a killing blow has ended the victim's part. Like everything from here to {@link #onDirectHit} it
     * is no activity: the AFK check must not see it.
     */
    public void onSwingAttack(UUID attacker, UUID victim) {
        ParticipantState a = inSessionWith(attacker, victim);
        if (a != null) a.telemetry.precision.attack(atAction(attacker));
    }

    /** A swing into the air at an opponent. */
    public void onSwingMiss(UUID player) {
        if (isInCombat(player)) active(player).telemetry.precision.miss(atAction(player));
    }

    /** The last {@link #onSwingMiss} was no attack after all. */
    public void onSwingMissTakenBack(UUID player) {
        if (isInCombat(player)) active(player).telemetry.precision.missTakenBack();
    }

    /** The client has started to sprint. */
    public void onSprintStart(UUID player) {
        if (isInCombat(player)) active(player).telemetry.precision.sprintStarted(now);
    }

    /**
     * More about a hit {@link #onHit} has just been told of: the victim was the target of the attack, not someone
     * the sweep caught, and the weapon was no spear.
     */
    public void onDirectHit(Hit hit, HitReach reach) {
        ParticipantState a = inSessionWith(hit.attacker(), hit.victim());
        if (a != null) a.telemetry.precision.directHit(hit.attackCharge(), hit.sprint(), reach, now);
    }

    /** Death, quit or the end of the tag: nothing can be used against this player any more. */
    private void forgetWindowsOn(UUID player) {
        for (CombatSession s : sessions) {
            for (ParticipantState p : s.participants.values()) p.telemetry.reactions.forget(player);
        }
    }

    private void dropRunning(ParticipantState p) {
        p.telemetry.clear();
        forgetWindowsOn(p.uuid);
    }

    public void onCrystalPlaced(UUID player) {
        onActivity(player);
        if (isInCombat(player)) active(player).telemetry.crystalPlaced();
    }

    public void onAnchorCharged(UUID player) {
        onActivity(player);
        if (isInCombat(player)) active(player).telemetry.anchorCharged();
    }

    /** How long a server tick has just taken; without it fights have no avg_mspt. */
    public void onServerTickTime(double millis) {
        for (CombatSession s : sessions) s.tickTime(millis, s.lastActionTick >= now);
    }

    /** Called every tick while the player stands on the ground. */
    public void onGrounded(UUID player) {
        detector.onGrounded(player, now);
    }

    public void onPearlLanded(UUID player) {
        onActivity(player);
        detector.onPearlLanded(player, now);
    }

    public void onJump(UUID player) {
        onActivity(player);
        if (!detector.onJump(player, now)) return;
        ParticipantState p = active(player);
        if (p != null) p.addTechniques(List.of(Technique.JUMP_RESET));
    }

    /** Opponents still fighting this player, for checks that need their position. */
    public Set<UUID> activeOpponents(UUID player) {
        if (!isInCombat(player)) return Set.of();
        CombatSession s = tagged.get(player);
        Set<UUID> result = new HashSet<>(s.opponentsOf(player));
        result.removeIf(o -> s.participants.get(o).status != ParticipantState.Status.ACTIVE);
        return result;
    }

    /**
     * Placing a cobweb is not a trap yet: it may protect the player or miss.
     *
     * @param distance from the cobweb to the closest active opponent, blocks
     * @return the web to watch with {@link #onInCobweb}; null when it is no trap
     */
    public CobwebTrap onCobwebPlaced(UUID player, double distance) {
        onActivity(player);
        if (!isInCombat(player) || distance > config.get().techniques.cobwebTrapRadius) return null;
        return new CobwebTrap(player);
    }

    /**
     * A player is inside the web; called every tick while that lasts. Each web catches once, and webs added while the
     * victim is still stuck belong to the same trap.
     */
    public void onInCobweb(CobwebTrap trap, UUID victim) {
        if (!activeOpponents(trap.owner).contains(victim)) return;
        ParticipantState p = active(trap.owner);
        Long last = p.webbedTick.put(victim, now);
        boolean stuck = last != null && now - last <= WEB_ESCAPE_TICKS;
        if (trap.spring() && !stuck) p.addTechniques(List.of(Technique.COBWEB_TRAP));
    }

    /** What the player has in the hotbar and the offhand right now; called every tick of a fight. */
    public void onKit(UUID player, boolean shield, boolean axe) {
        ParticipantState p = active(player);
        if (p != null) p.seeKit(shield, axe);
    }

    /** True while the next totem taken in hand (or death) still says something about the last pop. */
    public boolean awaitsRetotem(UUID player) {
        ParticipantState p = active(player);
        if (p == null || p.totemPopTick == ParticipantState.NO_POP) return false;
        PvpConfig.Techniques t = config.get().techniques;
        return now - p.totemPopTick <= Math.max(t.retotemWindowTicks, t.retotemFailTicks);
    }

    /**
     * A totem is in either hand after a pop. One taken later than the window is a choice (a shield or a heal came
     * first), so it neither counts as a re-totem nor slows the average down.
     */
    public void onTotemEquipped(UUID player) {
        ParticipantState p = active(player);
        if (p == null || p.totemPopTick == ParticipantState.NO_POP) return;
        long ticks = now - p.totemPopTick;
        p.totemPopTick = ParticipantState.NO_POP;
        if (ticks > config.get().techniques.retotemWindowTicks) return;
        p.retotems++;
        p.retotemTicks += ticks;
    }

    /** The player is about to die of something no totem stops, so the death is no failed re-totem. */
    public void onUnstoppableDeath(UUID player) {
        ParticipantState p = active(player);
        if (p != null) p.totemPopTick = ParticipantState.NO_POP;
    }

    /**
     * A harmful potion burst.
     *
     * @param opponentDose the strongest dose among the opponents, 0..1
     * @param selfDose     the thrower's dose, 0..1
     */
    public void onDebuffSplash(UUID thrower, double opponentDose, double selfDose) {
        if (isInCombat(thrower)) active(thrower).debuffs.add(new DebuffThrow(opponentDose, selfDose));
    }

    /** @return the throw to report the cloud's victims to; null when the thrower is not in a fight */
    public DebuffThrow onDebuffCloud(UUID thrower) {
        if (!isInCombat(thrower)) return null;
        DebuffThrow t = new DebuffThrow();
        active(thrower).debuffs.add(t);
        return t;
    }

    /**
     * Instant health drunk or splashed on oneself. It only restores health, so near full health it is wasted.
     *
     * @param healthFraction health / max health before the heal
     */
    public void onHeal(UUID player, double healthFraction) {
        heal(player, healthFraction > config.get().healWasteHealthFraction);
    }

    /** A golden apple eaten. */
    public void onMeal(UUID player, Meal meal) {
        heal(player, meal.isWasted(config.get().healWasteHealthFraction));
    }

    private void heal(UUID player, boolean wasted) {
        ParticipantState p = active(player);
        if (p == null || p.status != ParticipantState.Status.ACTIVE) return;
        p.heals++;
        if (wasted) p.wastedHeals++;
    }

    /** A spear threw its user forward (the Lunge enchantment); see {@link TechniqueDetector#onSpearLunge}. */
    public void onSpearLunge(UUID player) {
        onActivity(player);
        if (detector.onSpearLunge(player, now) && isInCombat(player)) {
            active(player).addTechniques(List.of(Technique.SPEAR_LUNGE));
        }
    }

    /** A healing potion thrown by one player healed another; counts only when the two fight each other. */
    public void onHealedOther(UUID healer, UUID target) {
        ParticipantState h = inSessionWith(healer, target);
        if (h != null && tagged.get(healer).opponentsOf(healer).contains(target)) h.enemyHeals++;
    }

    public void onItemUsed(UUID player, String itemId) {
        onActivity(player);
        if (itemId.equals("minecraft:wind_charge")) detector.onWindCharge(player, now);
        ParticipantState p = active(player);
        if (p != null && CombatCostTracker.isConsumable(itemId)) p.consumables.merge(itemId, 1, Integer::sum);
    }

    /**
     * @param directAttacker the player whose damage popped the totem, or null for fall/lava/etc.
     * @param canRetotem     there is a spare totem in the inventory, and none in either hand
     */
    public void onTotemPop(UUID player, UUID directAttacker, boolean canRetotem) {
        CombatSession s = tagged.get(player);
        if (s == null) return;
        ParticipantState p = s.participants.get(player);
        p.totemsPopped++;
        p.telemetry.reactions.popped(now);
        // Popping again proves that the spare was taken in hand, even if it happened between two polls
        onTotemEquipped(player);
        p.totemPopTick = canRetotem ? now : ParticipantState.NO_POP;
        p.consumables.merge(CombatCostTracker.TOTEM, 1, Integer::sum);
        ParticipantState by = s.participants.get(creditedAttacker(p, directAttacker));
        if (by != null) by.poppedTotemOf.add(player);
    }

    private static UUID creditedAttacker(ParticipantState victim, UUID direct) {
        return direct != null && victim.damageFromThisLife.containsKey(direct) ? direct : victim.lastAttacker;
    }

    /** @param lostItems everything dropped on death (empty with keepInventory) */
    public void onDeath(UUID player, UUID directAttacker, List<ItemInfo> lostItems) {
        onDeath(player, directAttacker, lostItems, null, null);
    }

    /**
     * @param cause what the player died of; null when unknown
     * @param blow  the kind of the killing blow when another player dealt it, else null
     */
    public void onDeath(UUID player, UUID directAttacker, List<ItemInfo> lostItems, DeathCause cause,
                        DamageBucket blow) {
        if (!isInCombat(player)) return;
        ParticipantState p = active(player);
        if (p.totemPopTick != ParticipantState.NO_POP
                && now - p.totemPopTick <= config.get().techniques.retotemFailTicks) p.failedRetotems++;
        p.totemPopTick = ParticipantState.NO_POP;
        p.telemetry.died(cause, blow, now);
        forgetWindowsOn(player);
        defeat(player, directAttacker, false, lostItems);
        tagged.get(player).touch(now, clock.getAsLong());
        tagged.remove(player);
    }

    /**
     * Player quit. Running away from a real fight is an automatic defeat; after a lost connection the verdict waits
     * for combatLogGraceSeconds.
     */
    public void onQuit(UUID player, DisconnectReason reason) {
        ParticipantState quitting = active(player);
        if (quitting != null) dropRunning(quitting);
        if (isInCombat(player)) {
            CombatSession s = tagged.get(player);
            ParticipantState p = s.participants.get(player);
            p.disconnectReason = reason;
            p.disconnectTick = now;
            p.totemPopTick = ParticipantState.NO_POP;
            p.notAfk |= recentlyActive(player);
            if (!isCombatLog(s, p)) {
                leaveUnpunished(s, p);
            } else if (reason == DisconnectReason.TIMEOUT) {
                p.status = ParticipantState.Status.DISCONNECTED;
                p.disconnectStatus = null;
            } else {
                s.touch(now, clock.getAsLong());
                punish(p);
            }
        }
        lastActivity.remove(player);
        detector.forget(player);
    }

    private boolean isCombatLog(CombatSession s, ParticipantState p) {
        PvpConfig c = config.get();
        if (p.disconnectReason == DisconnectReason.KICK || p.disconnectReason == DisconnectReason.SERVER_SHUTDOWN
                || p.disconnectReason == DisconnectReason.TIMEOUT && c.ignoreTimeoutCombatLog) return false;
        boolean opponentPresent = s.opponentsOf(p.uuid).stream()
                .anyMatch(o -> s.participants.get(o).status == ParticipantState.Status.ACTIVE);
        double taken = p.damageFromThisLife.values().stream().mapToDouble(Double::doubleValue).sum();
        return opponentPresent
                && (p.dealtThisLife > 0 && taken > 0 || p.dealtThisLife + taken >= c.combatLogMinDamage);
    }

    private void leaveUnpunished(CombatSession s, ParticipantState p) {
        ended(s, EndReason.CANCEL);
        p.status = ParticipantState.Status.LEFT;
        p.disconnectStatus = DisconnectStatus.NOT_PENALIZED;
        tagged.remove(p.uuid);
    }

    /** Records why a participant drops out, unless the fight was decided before. */
    private static void ended(CombatSession s, EndReason reason) {
        if (s.hasActiveConflict() || s.isWaiting()) s.endReason = reason;
    }

    private void punish(ParticipantState p) {
        p.combatLogged = true;
        p.disconnectStatus = DisconnectStatus.COMBAT_LOG;
        // Leaving a spar costs nothing: both players agreed to a fight without consequences
        boolean kill = config.get().killOnCombatLog && !tagged.get(p.uuid).isSpar();
        defeat(p.uuid, null, true, kill ? killLogger.apply(p.uuid) : List.of());
        tagged.remove(p.uuid);
    }

    /** Player joined. Coming back in time cancels the penalty and resumes the combat tag where it stopped. */
    public void onJoin(UUID player) {
        if (!isAwaitingReturn(player)) return;
        ParticipantState p = active(player);
        p.status = ParticipantState.Status.ACTIVE;
        p.disconnectStatus = DisconnectStatus.TIMEOUT_RECOVERED;
        p.lastHitTick = Math.min(now, p.lastHitTick + now - p.disconnectTick);
    }

    /** True while a player with a lost connection may still come back without a penalty. */
    public boolean isAwaitingReturn(UUID player) {
        ParticipantState p = active(player);
        return p != null && p.status == ParticipantState.Status.DISCONNECTED;
    }

    private void checkReturn(CombatSession s, ParticipantState p) {
        PvpConfig c = config.get();
        if (c.ignoreTimeoutCombatLog) leaveUnpunished(s, p);
        else if (now - p.disconnectTick >= c.combatLogGraceSeconds * 20L) punish(p);
    }

    private void defeat(UUID player, UUID directAttacker, boolean combatLog, List<ItemInfo> lostItems) {
        CombatSession s = tagged.get(player);
        ParticipantState v = s.participants.get(player);
        UUID killer = creditedAttacker(v, directAttacker);
        Map<UUID, Double> shares = new HashMap<>();
        double total = v.damageFromThisLife.values().stream().mapToDouble(Double::doubleValue).sum();
        if (total > 0) v.damageFromThisLife.forEach((k, d) -> shares.put(k, d / total));
        else if (killer != null) shares.put(killer, 1.0); // victim never took damage (attacker-only participant)
        v.notAfk |= recentlyActive(player);
        v.damageFromThisLife.clear();
        v.dealtThisLife = 0;
        v.status = ParticipantState.Status.DEFEATED;
        v.defeats++;
        v.combo = 0;
        v.lostItems.addAll(lostItems);
        s.defeats.add(new Defeat(player, killer, combatLog, shares));
        s.endReason = combatLog ? EndReason.COMBAT_LOG : EndReason.DEATH;
    }

    /** End of server tick: expire tags and close finished sessions. */
    public void tick(long tick) {
        openers.removeIf(o -> now - o.tick > OPENER_TICKS);
        for (CombatSession s : List.copyOf(sessions)) {
            for (ParticipantState p : s.participants.values()) {
                if (p.status == ParticipantState.Status.ACTIVE && expired(p)) {
                    ended(s, EndReason.TIMEOUT);
                    p.status = ParticipantState.Status.LEFT;
                    tagged.remove(p.uuid);
                    dropRunning(p); // no longer polled, so nothing would ever end it
                }
                if (p.status == ParticipantState.Status.DISCONNECTED) checkReturn(s, p);
            }
            if (!s.isWaiting() && !s.hasActiveConflict()) close(s);
        }
        now = tick;
    }

    /** Server is stopping: close everything without counting the mass disconnect as combat logging. */
    public void closeAll() {
        for (CombatSession s : List.copyOf(sessions)) {
            boolean running = s.hasActiveConflict() || s.isWaiting();
            for (ParticipantState p : s.participants.values()) {
                if (p.status == ParticipantState.Status.ACTIVE) p.disconnectReason = DisconnectReason.SERVER_SHUTDOWN;
                else if (p.status != ParticipantState.Status.DISCONNECTED) continue;
                leaveUnpunished(s, p);
            }
            if (running) s.endReason = EndReason.SHUTDOWN;
            close(s);
        }
    }

    private void close(CombatSession s) {
        remove(s);
        onEnd.accept(s);
    }

    private void remove(CombatSession s) {
        sessions.remove(s);
        for (UUID id : s.participants.keySet()) tagged.remove(id, s);
    }

    /**
     * The player's fight goes on but will have no result. It is not closed at once: the damage already done would
     * decide the next fight, which would count.
     */
    public void markVoid(UUID player, VoidReason reason) {
        if (isInCombat(player)) tagged.get(player).makeVoid(reason, active(player).name);
    }

    public boolean isVoid(UUID player) {
        CombatSession s = tagged.get(player);
        return s != null && s.voidReason() != null;
    }

    public void cancel(UUID player, VoidReason reason) {
        if (isInCombat(player)) cancel(player, reason, active(player).name);
    }

    /**
     * Closes the player's fight right now, without a result for anyone in it. A fight that is already decided (no
     * opponent is left) is not touched.
     *
     * @param culprit the name of the player the reason is about, who may be an outsider
     */
    public void cancel(UUID player, VoidReason reason, String culprit) {
        if (!isInCombat(player)) return;
        CombatSession s = tagged.get(player);
        boolean contested = s.opponentsOf(player).stream().map(s.participants::get)
                .anyMatch(o -> o.status == ParticipantState.Status.ACTIVE
                        || o.status == ParticipantState.Status.DISCONNECTED);
        if (!contested) return;
        s.makeVoid(reason, culprit);
        s.endReason = EndReason.CANCEL;
        close(s);
    }

    /**
     * Drops every fight the player took part in, even one they have already lost, without a result for anyone in it:
     * the damage of the others cannot be told apart from theirs.
     *
     * @return everyone whose fight was dropped, including the player
     */
    public Set<UUID> discard(UUID player) {
        Set<UUID> dropped = new HashSet<>();
        for (CombatSession s : List.copyOf(sessions)) {
            if (!s.participants.containsKey(player)) continue;
            dropped.addAll(s.participants.keySet());
            remove(s);
        }
        openers.removeIf(o -> o.player.equals(player) || o.opponent.equals(player));
        detector.forget(player);
        return dropped;
    }

    /** Drops all fights without a result. @return everyone who was in one */
    public Set<UUID> discardAll() {
        Set<UUID> dropped = new HashSet<>();
        for (CombatSession s : List.copyOf(sessions)) {
            dropped.addAll(s.participants.keySet());
            remove(s);
        }
        openers.clear();
        return dropped;
    }

    private CombatSession sessionFor(UUID attacker, UUID victim) {
        CombatSession a = tagged.get(attacker);
        CombatSession v = tagged.get(victim);
        if (a == null && v == null) {
            CombatSession s = new CombatSession(now, clock.getAsLong());
            sessions.add(s);
            return s;
        }
        if (a == null || a == v) return v;
        if (v == null) return a;
        return a.startTick <= v.startTick ? merge(a, v) : merge(v, a);
    }

    private CombatSession merge(CombatSession into, CombatSession from) {
        sessions.remove(from);
        for (ParticipantState p : new ArrayList<>(from.participants.values())) {
            ParticipantState existing = into.participants.get(p.uuid);
            if (existing == null) into.participants.put(p.uuid, p);
            else existing.absorb(p);
            tagged.replace(p.uuid, from, into);
        }
        into.defeats.addAll(from.defeats);
        into.makeVoid(from.voidReason(), from.voidCulprit());
        breakSpar(into.sparPair, into);
        breakSpar(from.sparPair, into);
        return into;
    }

    private ParticipantState join(CombatSession session, UUID player) {
        ParticipantState p = session.participants.computeIfAbsent(player, id -> {
            PlayerSnapshot snapshot = snapshots.apply(id);
            ParticipantState joined = new ParticipantState(id, snapshot);
            joined.telemetry.start(snapshot, now);
            return joined;
        });
        // Primed TNT may still deal damage for someone whose connection was lost
        if (p.status != ParticipantState.Status.DISCONNECTED) p.status = ParticipantState.Status.ACTIVE;
        tagged.put(player, session);
        if (session.sparPair != null && !session.sparPair.contains(player)) breakSpar(session.sparPair, session);
        return p;
    }

    private void breakSpar(Set<UUID> pair, CombatSession session) {
        if (pair == null) return;
        session.sparPair = null;
        onSparBroken.accept(pair, session);
    }
}
