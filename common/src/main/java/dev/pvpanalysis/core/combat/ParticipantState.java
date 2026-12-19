package dev.pvpanalysis.core.combat;

import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.DisconnectStatus;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.technique.Technique;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Mutable per-player counters inside one {@link CombatSession}. */
public final class ParticipantState {
    static final long NO_POP = Long.MIN_VALUE;

    public enum Status {
        ACTIVE, DEFEATED,
        /** Connection lost; may still come back without a penalty. */
        DISCONNECTED,
        /** The combat tag ran out while others kept fighting. */
        LEFT
    }

    public final UUID uuid;
    public final String name;
    public final List<ItemInfo> gear;
    public boolean initiator;
    public Status status = Status.ACTIVE;
    public long lastHitTick;
    public UUID lastAttacker;
    /** Was active (moving/using items) during at least one hit it received, or attacked someone itself. */
    public boolean notAfk;
    public boolean combatLogged;
    public DisconnectReason disconnectReason;
    public DisconnectStatus disconnectStatus;
    long disconnectTick;
    public int defeats;

    public double dealt;
    public double taken;
    /** Damage dealt since the last defeat. */
    double dealtThisLife;
    public final Map<UUID, Double> damageTo = new HashMap<>();
    /** Damage received since the last defeat: the basis for damage shares. */
    public final Map<UUID, Double> damageFromThisLife = new HashMap<>();
    public final Map<UUID, Double> burstTo = new HashMap<>();
    public final Set<UUID> poppedTotemOf = new HashSet<>();

    public double maceDamage;
    public double explosionDamage;
    public double rangedDamage;
    public int meleeHits;
    public int crits;
    public int combo;
    public int maxCombo;
    /** Melee hits that belong to a combo (a streak of 3 or more). */
    public int comboHits;
    public int shieldsDisabled;
    public int rangedShots;
    public int rangedHits;
    long lastShotTick = -1;
    long lastRangedHitTick = -1;
    public final Map<Technique, Integer> techniques = new EnumMap<>(Technique.class);
    /** Sum of the attack charge (0..1) over the melee hits whose swing was seen. */
    public double chargeSum;
    public int chargedHits;
    public int spearHits;
    public double spearDamage;
    public double cartDamage;

    // Defense
    public int meleeHitsTaken;
    /** Hits fully stopped by this player's shield. */
    public int shieldBlocks;
    /** Blocks made right after raising the shield. */
    public int shieldParries;

    public int totemsPopped;
    /** Tick of the last totem pop not yet followed by a new totem in the offhand. */
    long totemPopTick = NO_POP;
    public int retotems;
    public long retotemTicks;
    /** Golden apples eaten and instant health taken. */
    public int heals;
    /** Heals that gave nothing: see {@link dev.pvpanalysis.core.model.Meal#isWasted}; instant health near full health. */
    public int wastedHeals;
    /** Opponents healed by this player's potions. */
    public int enemyHeals;
    public final Map<String, Integer> consumables = new HashMap<>();
    public int armorWear;
    public final List<ItemInfo> lostItems = new ArrayList<>();

    public ParticipantState(UUID uuid, PlayerSnapshot snapshot) {
        this.uuid = uuid;
        this.name = snapshot.name();
        this.gear = snapshot.gear();
    }

    public void addTechniques(Collection<Technique> found) {
        for (Technique t : found) techniques.merge(t, 1, Integer::sum);
    }

    public int count(Technique t) {
        return techniques.getOrDefault(t, 0);
    }

    /** Folds in counters of the same player from a session being merged into this one. */
    void absorb(ParticipantState o) {
        initiator |= o.initiator;
        notAfk |= o.notAfk;
        combatLogged |= o.combatLogged;
        defeats += o.defeats;
        if (o.lastHitTick > lastHitTick) {
            lastHitTick = o.lastHitTick;
            lastAttacker = o.lastAttacker;
        }
        if (o.status == Status.ACTIVE || o.status == Status.DISCONNECTED) status = o.status;
        if (o.disconnectReason != null && (disconnectReason == null || o.disconnectTick > disconnectTick)) {
            disconnectReason = o.disconnectReason;
            disconnectStatus = o.disconnectStatus;
            disconnectTick = o.disconnectTick;
        }
        dealt += o.dealt;
        dealtThisLife += o.dealtThisLife;
        taken += o.taken;
        o.damageTo.forEach((k, v) -> damageTo.merge(k, v, Double::sum));
        o.damageFromThisLife.forEach((k, v) -> damageFromThisLife.merge(k, v, Double::sum));
        o.burstTo.forEach((k, v) -> burstTo.merge(k, v, Double::sum));
        poppedTotemOf.addAll(o.poppedTotemOf);
        maceDamage += o.maceDamage;
        explosionDamage += o.explosionDamage;
        rangedDamage += o.rangedDamage;
        meleeHits += o.meleeHits;
        crits += o.crits;
        maxCombo = Math.max(maxCombo, o.maxCombo);
        comboHits += o.comboHits;
        shieldsDisabled += o.shieldsDisabled;
        rangedShots += o.rangedShots;
        rangedHits += o.rangedHits;
        o.techniques.forEach((k, v) -> techniques.merge(k, v, Integer::sum));
        chargeSum += o.chargeSum;
        chargedHits += o.chargedHits;
        spearHits += o.spearHits;
        spearDamage += o.spearDamage;
        cartDamage += o.cartDamage;
        meleeHitsTaken += o.meleeHitsTaken;
        shieldBlocks += o.shieldBlocks;
        shieldParries += o.shieldParries;
        totemsPopped += o.totemsPopped;
        totemPopTick = Math.max(totemPopTick, o.totemPopTick);
        retotems += o.retotems;
        retotemTicks += o.retotemTicks;
        heals += o.heals;
        wastedHeals += o.wastedHeals;
        enemyHeals += o.enemyHeals;
        o.consumables.forEach((k, v) -> consumables.merge(k, v, Integer::sum));
        armorWear += o.armorWear;
        lostItems.addAll(o.lostItems);
    }
}
