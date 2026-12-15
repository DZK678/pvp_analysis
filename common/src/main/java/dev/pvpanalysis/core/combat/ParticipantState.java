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
    public int shieldsDisabled;
    public int rangedShots;
    public int rangedHits;
    long lastShotTick = -1;
    long lastRangedHitTick = -1;
    public final Map<Technique, Integer> techniques = new EnumMap<>(Technique.class);

    public int totemsPopped;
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
        shieldsDisabled += o.shieldsDisabled;
        rangedShots += o.rangedShots;
        rangedHits += o.rangedHits;
        o.techniques.forEach((k, v) -> techniques.merge(k, v, Integer::sum));
        totemsPopped += o.totemsPopped;
        o.consumables.forEach((k, v) -> consumables.merge(k, v, Integer::sum));
        armorWear += o.armorWear;
        lostItems.addAll(o.lostItems);
    }
}
