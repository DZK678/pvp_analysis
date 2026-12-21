package dev.pvpanalysis.core.combat;

import dev.pvpanalysis.core.model.DebuffThrow;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.DisconnectStatus;
import dev.pvpanalysis.core.model.ItemInfo;
import dev.pvpanalysis.core.model.PlayerSnapshot;
import dev.pvpanalysis.core.model.WeaponKind;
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
    public final Telemetry telemetry = new Telemetry();
    /** Seen in the hotbar or the offhand at any moment of the fight. */
    public boolean shieldInKit;
    public boolean axeInKit;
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
    public int maceHits;
    public double explosionDamage;
    public double rangedDamage;
    public int meleeHits;
    public int crits;
    public int combo;
    public int maxCombo;
    /** Melee hits that belong to a combo (a streak of 3 or more). */
    public int comboHits;
    /** Sprint knockback hits; the sprint has to be reset before each. */
    public int sprintHits;
    /** Damaging hits of any kind, both ways: how much of a fight it was. */
    public int hitsDealt;
    public int hitsTaken;
    public int shieldsDisabled;
    /** This player's hits stopped by an opponent's shield, shield breaks included. */
    public int hitsBlocked;
    /** Axe shield breaks followed by a melee hit inside the punish window. */
    public int punishedBreaks;
    /** Crits inside the punish window. */
    public int punishCrits;
    public int rangedShots;
    public int rangedHits;
    long lastShotTick = -1;
    long lastRangedHitTick = -1;
    public final Map<Technique, Integer> techniques = new EnumMap<>(Technique.class);
    /** When each opponent was last seen in a cobweb of this player. */
    final Map<UUID, Long> webbedTick = new HashMap<>();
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
    /** Tick of the last pop with a spare totem in the inventory and none taken in hand yet. */
    long totemPopTick = NO_POP;
    public int retotems;
    public long retotemTicks;
    /** Deaths soon after a pop with a spare totem left in the inventory. */
    public int failedRetotems;
    /** Harmful splash and lingering potions thrown in this fight. */
    public final List<DebuffThrow> debuffs = new ArrayList<>();
    /** Golden apples eaten and instant health taken. */
    public int heals;
    /** Heals that gave nothing: see {@link dev.pvpanalysis.core.model.Meal#isWasted}; instant health near full health. */
    public int wastedHeals;
    /** Opponents healed by this player's potions. */
    public int enemyHeals;
    public final Map<String, Integer> consumables = new HashMap<>();
    /** Armour durability lost to opponents' hits, summed hit by hit, so repairs in between do not hide any. */
    public int armorDurabilityLost;
    /** Armour durability this player's hits took from opponents. */
    public int armorDurabilityDealt;
    public final List<ItemInfo> lostItems = new ArrayList<>();

    public ParticipantState(UUID uuid, PlayerSnapshot snapshot) {
        this.uuid = uuid;
        this.name = snapshot.name();
        this.gear = snapshot.gear();
        for (ItemInfo i : gear) {
            seeKit(i.id().endsWith("shield"), i.weaponKind() == WeaponKind.AXE);
        }
    }

    void seeKit(boolean shield, boolean axe) {
        shieldInKit |= shield;
        axeInKit |= axe;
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
        seeKit(o.shieldInKit, o.axeInKit);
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
        maceHits += o.maceHits;
        explosionDamage += o.explosionDamage;
        rangedDamage += o.rangedDamage;
        meleeHits += o.meleeHits;
        crits += o.crits;
        maxCombo = Math.max(maxCombo, o.maxCombo);
        comboHits += o.comboHits;
        sprintHits += o.sprintHits;
        hitsDealt += o.hitsDealt;
        hitsTaken += o.hitsTaken;
        shieldsDisabled += o.shieldsDisabled;
        hitsBlocked += o.hitsBlocked;
        punishedBreaks += o.punishedBreaks;
        punishCrits += o.punishCrits;
        rangedShots += o.rangedShots;
        rangedHits += o.rangedHits;
        o.techniques.forEach((k, v) -> techniques.merge(k, v, Integer::sum));
        o.webbedTick.forEach((k, v) -> webbedTick.merge(k, v, Math::max));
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
        failedRetotems += o.failedRetotems;
        debuffs.addAll(o.debuffs);
        heals += o.heals;
        wastedHeals += o.wastedHeals;
        enemyHeals += o.enemyHeals;
        o.consumables.forEach((k, v) -> consumables.merge(k, v, Integer::sum));
        armorDurabilityLost += o.armorDurabilityLost;
        armorDurabilityDealt += o.armorDurabilityDealt;
        lostItems.addAll(o.lostItems);
        telemetry.absorb(o.telemetry);
    }
}
