package dev.pvpanalysis.core.text;

/**
 * Keys and English fallbacks of the coaching tips, for {@link Texts#ADVICE_TIPS}. A key is the variant of a
 * weakness, then, where the text differs, the coaching level and the kit: see {@code PlayerReviewAnalyzer}.
 */
final class AdviceTips {
    static final String[] KEYS_AND_ENGLISH = {
            "damage_ratio.beginner",
            "Don't trade hit for hit. Land your hit, step back while your cooldown refills, then go in again.",
            "damage_ratio.beginner.crystal",
            "Don't stand in the open next to obsidian. Keep a block between you and the spot where your opponent "
                    + "can place a crystal.",
            "damage_ratio.beginner.mace",
            "Smash from a height: on the ground the mace is slow and you lose the trade. No height? Fight with "
                    + "your sword or axe.",
            "damage_ratio.beginner.spear",
            "Use the spear's reach: hit from a distance and back off before your opponent gets into sword range.",
            "damage_ratio.intermediate",
            "Start a trade when your hit is charged and your opponent has just swung. Two or three hits, then "
                    + "get out.",
            "damage_ratio.intermediate.crystal",
            "Exposure decides the damage: stay behind a block, and catch your opponent in the open or in the air.",
            "damage_ratio.intermediate.mace",
            "A missed dive gives your opponent a free hit. Plan the way out before the smash: a pearl, a wind "
                    + "charge or a straight retreat.",
            "damage_ratio.intermediate.spear",
            "Keep the fight at spear range. When your opponent gets inside it, make distance or switch to your "
                    + "sword instead of swinging back.",
            "damage_ratio.intermediate.smp",
            "Don't heal in the middle of a trade: break away first, then eat. Push when your opponent is the one "
                    + "eating or has just popped.",
            "damage_ratio.advanced",
            "Hit-select: let your opponent swing first, answer while their cooldown refills, then space out of "
                    + "the next hit. Don't let go of a fight you already control.",
            "damage_ratio.advanced.crystal",
            "Chain pressure after a pop: have the next crystal down before your opponent recovers. Block the "
                    + "crystal spots next to your own feet.",
            "damage_ratio.advanced.mace",
            "Don't smash into a raised shield. Break it with the axe on the way down and finish with the mace. "
                    + "If the dive is blocked, reset with a wind charge at once.",
            "damage_ratio.advanced.spear",
            "Jab at the edge of your reach and sidestep a sprint instead of backing up in a line. Charge only "
                    + "when the shield is down.",
            "damage_ratio.advanced.smp",
            "Turn every opening into pressure: after a pop, a broken shield or a cancelled heal, push instead of "
                    + "healing up. No opening? Reset with a pearl on your terms.",
            "damage_ratio.advanced.axe_shield",
            "Only the axe goes into a raised shield. Punish right after your opponent's axe swing: it needs a "
                    + "full second to recharge, your sword needs less.",
            "damage_ratio.advanced.sword",
            "Hit-select and strafe: choose the hit you take, answer with a sprint hit, and keep your opponent at "
                    + "the edge of your reach so the next swing falls short.",
            "attack_charge.beginner",
            "Don't spam-click. Wait for the cooldown bar to fill: a half-charged hit deals far less damage.",
            "attack_charge.intermediate",
            "Keep the rhythm of your weapon: a sword recharges in about 0.6 s, an axe in about 1 s. Spend that "
                    + "time on movement, not on early clicks.",
            "attack_charge.intermediate.spear",
            "Jab only on a full charge. Spend the wait on holding your distance, not on poking again.",
            "attack_charge.advanced",
            "Early hits cost you damage and crits: a crit needs an almost full charge. Switching slots resets it "
                    + "too, so change weapons before the opening, not in it.",
            "attack_charge.advanced.spear",
            "Have the jab charged by the time your opponent steps into your reach. A panic jab leaves you with "
                    + "no answer to a sprint.",
            "attack_charge.advanced.axe_shield",
            "Switching from axe to sword resets the charge. A broken shield is down for 5 seconds, so let the "
                    + "sword charge: one full hit beats three weak ones.",
            "crits.beginner",
            "Land more crits: jump and hit on the way down, without sprinting. Your crit rate is %s.",
            "crits.intermediate",
            "Your crit rate is %s. Time the jump so the charge is full as you start to fall, and let go of "
                    + "sprint before the hit.",
            "crits.advanced",
            "Your crit rate is %s. Take crits from the situation instead of jumping in place: when a hit lifts "
                    + "you, off a ledge, or while your opponent recharges.",
            "combos.beginner",
            "Build combos: after a hit keep running at your opponent and hit again before they answer. Your "
                    + "longest combo is %s on average.",
            "combos.intermediate",
            "Your longest combo is %s on average. Reset your sprint between hits (let go of W for a moment or "
                    + "tap S) so every hit knocks back.",
            "combos.advanced",
            "Your longest combo is %s on average. Mix W-taps and S-taps to hold your opponent at the edge of "
                    + "your reach, and change your strafe once they read it.",
            "second_combo",
            "Your crits already carry you. Room to grow: sprint-reset combos of 3+ hits for the moments when you "
                    + "can't jump.",
            "second_crits",
            "Your combos already carry you. Room to grow: crits, above all right after you break a shield.",
            "second_crits.sword",
            "Your combos already carry you. Room to grow: finish a combo with a crit while your opponent is "
                    + "still flying back.",
            "techniques.beginner",
            "Break a raised shield with an axe and hit again within a second.",
            "techniques.beginner.crystal",
            "Drill the base loop: obsidian next to your opponent, a crystal on it, hit it at once. Keep obsidian "
                    + "and crystals on neighbouring hotbar keys.",
            "techniques.beginner.mace",
            "Get height first: a wind charge under your feet, then smash on the way down. A fall of 2 blocks is "
                    + "already enough.",
            "techniques.beginner.spear",
            "Use both attacks: jab from a distance, and raise the spear when you run at your opponent.",
            "techniques.beginner.sword",
            "Jump right as you take a hit to cut the knockback, and sprint into every hit of your own.",
            "techniques.intermediate",
            "Your hits are fine, so add techniques: a shield break into a crit, a cobweb under your opponent, a "
                    + "jump-reset on a hit you take.",
            "techniques.intermediate.crystal",
            "Knock your opponent up with a sprint hit first: in the air they take the full blast. Then obsidian, "
                    + "crystal, hit without a pause.",
            "techniques.intermediate.mace",
            "Link your techniques: a wind charge or a pearl into a smash, an axe break into a Stun Slam before "
                    + "you land.",
            "techniques.intermediate.spear",
            "Bring speed into the charge: a sprint, a lunge or an elytra. Jab when your opponent comes at you, "
                    + "charge when they back off.",
            "techniques.intermediate.axe_shield",
            "Bait the shield: fake a swing, wait until it goes up, break it with the axe and punish with a crit.",
            "techniques.intermediate.sword",
            "Your hits are fine, so work on what is between them: a jump-reset on every hit you take, a full "
                    + "charge on every hit you give.",
            "techniques.advanced",
            "Your hits are fine, the rest of Mechanics lags: follow every shield break with a crit, and "
                    + "jump-reset the hits you can't avoid.",
            "techniques.advanced.crystal",
            "Vary the source: when the obsidian spot is blocked, go for an anchor. Place the second crystal "
                    + "while the first blast still holds your opponent in the air.",
            "techniques.advanced.mace",
            "Mix your entries so nobody can time the shield: Stun Slam into a raised shield, Breach Swap against "
                    + "heavy armor, a Wind Burst chain when the first smash lands.",
            "techniques.advanced.spear",
            "Connect the pieces: a lunge into a jab, a charge into a sword or axe hit. Change direction before "
                    + "the charge so your opponent can't sidestep it.",
            "techniques.advanced.axe_shield",
            "Play against the shield's timing: it starts to block only a quarter of a second after it goes up. "
                    + "Hit before that, or wait with the axe, then punish with a charged crit.",
            "techniques.advanced.sword",
            "Your style is there, the rest of Mechanics lags: go from a jump-reset straight into a counter-hit, "
                    + "so your opponent's combo starts yours.",
            "defense.beginner",
            "Raise your shield before the hit, not after it: it starts to block after a quarter of a second. "
                    + "Jump as you take a hit to cut the knockback.",
            "defense.beginner.mace",
            "Look up: when your opponent dives at you, raise the shield early and face them. A blocked smash "
                    + "deals no damage.",
            "defense.intermediate",
            "Don't hold the shield up all the time: an axe turns it off for 5 seconds. Raise it for one hit, "
                    + "lower it and answer.",
            "defense.intermediate.mace",
            "Save the shield for the dive: raise it about half a second before the smash, then punish the "
                    + "landing.",
            "defense.advanced",
            "Use the shield as bait: raise it to draw the axe, drop it before the swing and punish the second "
                    + "the axe needs to recharge. Jump-reset what gets through.",
            "defense.advanced.mace",
            "Expect the Stun Slam: if your opponent dives with an axe in hand, don't show a raised shield. Step "
                    + "out from under the dive and punish the landing.",
            "defense_no_shield.beginner",
            "Jump right as you take a hit: it cuts the knockback and breaks your opponent's combo.",
            "defense_no_shield.intermediate",
            "Time the jump to the hit itself, not after it, and strafe off your opponent's line between swings.",
            "defense_no_shield.advanced",
            "Jump-reset into a counter-hit: land facing your opponent with your weapon charged. Don't jump every "
                    + "time, or they will wait for it.",
            "retotem.beginner",
            "Keep a spare totem in your hotbar and swap it to your offhand (F by default) right after a pop.",
            "retotem.intermediate",
            "Give the spare totem one fixed hotbar key, and refill that slot in every pause, before you eat.",
            "retotem.advanced",
            "Double-hand before the burst: take the spare totem in hand early, so one is left in the other hand "
                    + "after a pop. Refill behind cover, not in the trade.",
            "retotem.advanced.crystal",
            "Select the spare totem before the blast, not after it: the next crystal is already on its way. If "
                    + "you can't break your opponent's setup, go double-hand.",
            "retotem.advanced.mace",
            "Hold totems in both hands while your opponent is in the air above you, and refill before the next "
                    + "dive, not after it.",
            "retotem_failed.beginner",
            "Deaths right after a pop with a spare totem still in your inventory: %s. Put the spare in your "
                    + "hotbar before the fight and swap it to your offhand (F by default) right after a pop.",
            "retotem_failed.intermediate",
            "Deaths right after a pop with a spare totem still in your inventory: %s. Get away and refill the "
                    + "slot first, heal second: a totem stops the next burst, a gapple may not.",
            "retotem_failed.advanced",
            "Deaths right after a pop with a spare totem still in your inventory: %s. Count your pops: once you "
                    + "hold the last hotbar totem, break away and refill before your opponent can chain the next hit.",
            "heal_efficiency.beginner",
            "One gapple before a trade is fine. Don't eat another while your health and absorption are full, and "
                    + "save instant health for when you're hurt.",
            "heal_efficiency.intermediate",
            "Heal in gaps you make yourself: knock your opponent back or break away, then eat. Throw healing at "
                    + "your own feet, so none of it reaches them.",
            "heal_efficiency.advanced",
            "Eat on your terms: refresh absorption just before you push, not as an answer to a hit, and don't "
                    + "stack heals while the last one still works.",
            "consistency.beginner",
            "Finish the fights you're winning, and leave losing ones early, not on your last heart.",
            "consistency.intermediate",
            "Before you go in, decide what you can spend and where you retreat. If the plan fails, don't stay "
                    + "for one more trade.",
            "consistency.advanced",
            "Close out your leads: when your opponent is low, keep the pressure steady instead of going all in "
                    + "for the kill.",
            "consistency.advanced.crystal",
            "Count totems, yours and theirs: push on their pop, break away before your last one. Never take an "
                    + "even trade on your last totem.",
            "consistency.advanced.mace",
            "Don't dive on hope: if the shield is up and your axe isn't ready, call it off with a wind charge "
                    + "and set up again.",
            "consistency.advanced.smp",
            "Win the race of supplies: count pearls and totems, leave while you still have a pearl, and come "
                    + "back with full slots."};

    private AdviceTips() {
    }
}
