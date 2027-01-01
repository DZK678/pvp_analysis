**English** | [Українська](README.uk.md)

# PvP Analysis

**PvP analytics for Minecraft 1.21.1 servers, singleplayer and LAN worlds (Fabric and NeoForge).** Tracks every fight: rates skill, spots techniques, counts what each fight cost and exports it all as JSON. Players don't need the mod. If they install it, they get a dossier screen.

## Features

- **Skill Score (0–1000):** based on a player's last 25 fights: damage ratio, mechanics, resource efficiency and consistency.
- **Tiers and review:** 18 tiers from `LT6` to `HT1`, and `/pvp review` with strengths, weaknesses against the next tier, and tips for your tier and kit. See [Tiers and review](#tiers-and-review).
- **Soft Elo:** shows current form. Wins give more than losses take, and the loss per fight is capped.
- **Technique detection:** mace and elytra air play, spear jabs and charges, shield parries, jump-resets, cobweb traps, crystal, anchor and TNT minecart bursts, and more. See [Techniques and metrics](#techniques-and-metrics).
- **Mechanics metrics:** attack cooldown discipline, re-totem speed and heal efficiency, for each fight and averaged in the profile.
- **Spear support without dependencies:** recognises the vanilla spear of 1.21.11+ and spears from backport mods on 1.21.1.
- **Combat style profiles:** coefficients from 0 to 1, plus tags such as `aggressive`, `elytra_mace` or `cooldown_disciplined`.
- **Cost tracking:** gear, consumables, totems, armour wear and lost loot, priced with a configurable value table.
- **Fair combat-log handling:** tells quitting apart from lost connections, kicks and server restarts.
- **Anti-farm rules:** AFK kills don't count, and repeat fights against the same opponent don't change Elo.
- **1v1 and group fights:** Elo for a kill is split by damage share.
- **Dossier menu:** `/pvp menu` puts tier, progress, metrics and the review in one window: a chest menu on vanilla clients, a custom screen with the mod. See [Dossier menu](#dossier-menu).
- **Statistics per kit:** every fight counts as Crystal, Mace, Spear, SMP, Axe & Shield or Sword, each with its own approximate tier. See [Combat kits](#combat-kits).
- **Training spars:** two players agree with `/pvp spar` and get a full breakdown of every fight, with no effect on ratings. See [Sparring](#sparring).
- **Fair data only:** fights with OP gear, `/kill` or Creative players never reach the ratings. See [Fights that never count](#fights-that-never-count).
- **Silent by default:** players get no messages unless they run a command or take part in a spar.
- **English and Ukrainian:** chat is English by default; players with the mod see their game language.
- **Bot-friendly:** JSON files, an optional webhook, and 7- or 30-day player dossiers.

## Installation

Download the jar for your loader from [GitHub Releases](https://github.com/DZK678/pvp_analysis/releases); what changed in each version is in [CHANGELOG.md](CHANGELOG.md). Requires Java 21. Put the jar in `mods/` of the server, or of your own game for singleplayer and LAN worlds:

- **Fabric:** `pvp_analysis-fabric-1.21.1-<version>.jar` and [Fabric API](https://modrinth.com/mod/fabric-api)
- **NeoForge 21.1.x:** `pvp_analysis-neoforge-1.21.1-<version>.jar`

**Clients (optional):** put the same jar in a client's `mods/` (plus Fabric API on Fabric) for the dossier screen, the hotkey and translated chat. Vanilla clients join as usual, use every command and get a chest menu from `/pvp menu`. A modded client can still join servers without the mod.

**Singleplayer and Open to LAN:** the analytics run in your game, with every command, the menu and the hotkey. Only the host needs the mod. Settings and data are in your game folder (`.minecraft/`) and shared by all your worlds. `/pvp config` and other OP commands need cheats to be allowed. A host who leaves mid-fight counts as `MANUAL`, like any other player; the guests this disconnects get no penalty.

### Language

All server text is sent as translation keys with an English fallback. Vanilla clients see English. Clients with the mod see their game language; English and Ukrainian are included. Fight records, dossiers and the webhook are always in English.

## Commands

| Command | Access | Description |
|---|---|---|
| `/pvp stats [player]` | Own: everyone, others: OP | Skill Score, tier, Elo, style and average metrics |
| `/pvp review [player]` | Own: everyone, others: OP | Tier, progress to the next tier, strengths, weaknesses and tips |
| `/pvp menu [player] [kit]` | Own: everyone, others: OP | Opens the dossier menu: custom screen with the mod, chest menu without. A kit opens its tab first; for your own, write your name: `/pvp menu <your name> mace`. See [Dossier menu](#dossier-menu) |
| `/pvp top [skill\|elo]` | Everyone | Leaderboard with tiers (requires 5 valid fights) |
| `/pvp last [player]` | Own: everyone, others: OP | Breakdown of the last fight |
| `/pvp losses [player] [24h\|7d\|30d]` | Own: everyone, others: OP | Resources spent and loot lost; any `<N>h` or `<N>d` works |
| `/pvp spar [player]` | Everyone | Asks a player to spar, or shows the running spar and open requests. See [Sparring](#sparring) |
| `/pvp spar accept\|decline [player]` | Everyone | Answers a request; the name is only needed when there are several |
| `/pvp spar off` | Everyone | Ends the spar for both players |
| `/pvp dossier <player> [7d\|30d] [kit]` | OP | Saves a JSON dossier and sends it to the webhook, if enabled; whole days only (`<N>d`). With a kit, only the fights with that kit |
| `/pvp export-dataset` | OP | Saves an anonymous copy of the fight history. See [Sharing a dataset](#sharing-a-dataset) |
| `/pvp config [key] [value]` | OP | Shows or changes settings without a restart; with no key, lists every setting |
| `/pvp reset <player>` | OP | Starts one player over, online or offline, by name or UUID. See [Resetting statistics](#resetting-statistics) |
| `/pvp reset all` | OP | Starts everyone over after a confirmation; the old data goes to a backup folder |

Use `commandPermissionLevel` (default `0`) and `viewOthersPermissionLevel` (default `2`) to change access.

## Configuration

Settings are stored in `config/pvp_analysis.json`. Run `/pvp config` with no arguments for the full list of keys and their current values; this section only covers the main ones. Changes made with `/pvp config` apply immediately, even to fights in progress. Use dots for nested keys, and quote keys that contain `:`:

```
/pvp config combatTimeoutSeconds 40
/pvp config skillWeights.mechanics 0.4
/pvp config "itemValues.minecraft:mace" 800
/pvp config spearItemPatterns minecraft:*_spear,*:spear,*:*_spear
```

List values are written comma-separated; `[]` empties a list.

When an update changes a default, the file is updated on the next start, but only where it still holds the old default. `configVersion` keeps track of that and is not a setting. Fights that are already rated keep their scores.

**Upgrading from a 12-tier version.** The middle tiers (`MT6` … `MT1`) are added to the config file automatically. If `tierThresholds` still holds the old defaults, it is replaced by the new ones; if you changed any of them, all your values are kept and each `MT` is put halfway between its `LT` and `HT`. No other setting changes.

- **Back up the config before upgrading** if you may go back: an older mod version rejects the 18-tier config, renames it to `*.broken` and starts with default settings, including the webhook and permission levels.
- External bots that read the webhook or the data files must accept the new `MT` names.

| Key | Default | Description |
|---|---|---|
| `silentTracking` | `true` | Send players no unprompted messages |
| `combatTimeoutSeconds` | `25` | Combat tag duration |
| `killOnCombatLog` | `false` | Also kill combat loggers, dropping their loot; never in a spar |
| `combatLogMinDamage` | `8.0` | Damage dealt + taken after which leaving counts as combat logging; trading hits always counts |
| `combatLogGraceSeconds` | `45` | Time to reconnect after a lost connection |
| `ignoreTimeoutCombatLog` | `false` | If `true`, lost connections are recorded but never penalised |
| `repeatOpponentCooldownMinutes` | `15` | Anti-farm cooldown per opponent |
| `ignoreOpGear` | `true` | Don't count fights with gear, effects or attributes beyond vanilla limits. See [Fights that never count](#fights-that-never-count) |
| `ignoreFakePlayers` | `true` | Treat fake players (bots without a real client) like mobs. See [Fights that never count](#fights-that-never-count) |
| `maxWeaponAttackDamage` | `15.0` | Highest attack damage of a weapon before enchantments and effects; a netherite axe has 10, a mace 6 |
| `sparEnabled` | `true` | Allow `/pvp spar`; turning it off ends running spars |
| `sparDurationMinutes` | `30` | How long a spar lasts |
| `sparInviteTimeoutSeconds` | `60` | How long a spar request stays open |
| `skillWindow` / `minFightsForTop` | `25` / `5` | Fights used for Skill Score / needed for the leaderboard |
| `minFightsForTier` | `5` | Valid fights needed for a tier; fewer means `UNRANKED` |
| `tierThresholds.LT6` … `.HT1` | `0` … `950` | Lowest Skill Score of each of the 18 tiers (`LT`, `MT`, `HT` for every number). See [Tiers and review](#tiers-and-review) |
| `eloKWin` / `eloKLoss` / `maxEloLoss` | `24` / `12` / `15` | Elo gain, loss and loss cap |
| `gearPenaltyEnabled`, `eloDecayEnabled` | `false` | Optional gear adjustment and inactivity decay |
| `spearItemPatterns` | `minecraft:*_spear`, `*:spear`, `*:*_spear` | Item ids treated as spears; `*` matches anything. See [Spears](#spears) |
| `quickFightMinWeight` | `0.35` | Weight of the shortest quickdrop in Skill Score |
| `fullFightSeconds` / `fullFightHits` | `30` / `16` | Duration and hits of both sides that make a full fight |
| `minFightsForConsistency` | `5` | Fights before Consistency counts in Skill Score |
| `outlierFightWeight` | `0.35` | Lowest weight of the single worst fight; `1` turns this off |
| `armorTradeWeight` | `0.3` | Largest share of armor wear in Damage Ratio; `0` turns it off |
| `efficiencyCostReference` | `300` | Value of consumables per 100 damage at which Resource Efficiency is 0.5 |
| `armorWearPointValue` | `0` | Price of one lost armor point in the spent value and Resource Efficiency |
| `opponentMinFights` / `opponentFullFights` | `3` / `5` | Valid fights from which an opponent's Skill starts to count, and counts fully |
| `measureLatency` | `true` | Ping players in combat twice a second to measure their latency for the [diagnostics](#dataset-version-5). Off: no pings, and no distances as the players saw them |
| `opponentCeilingMargin` | `250` | A fight can't score above the opponent's Skill plus this |
| `weakOpponentWeight` | `0.5` | Weight of a win over a far weaker opponent |
| `healWasteHealthFraction` | `0.85` | Instant health used above this share of max health is wasted. A golden apple is wasted only if absorption and saturation were full too |
| `techniques.*` | see [Techniques and metrics](#techniques-and-metrics) | Timing windows and distances for technique detection |
| `webhook.enabled` / `.url` / `.token` | `false` / empty / empty | Webhook export |

## Sparring

`/pvp spar <player>` asks another player for training fights. They get a message with **[Accept]** and **[Decline]** buttons; asking back with the same command accepts too. Each player can have one spar at a time.

- **While the spar is on,** 1v1 fights between the two are analysed as usual. Afterwards both get a full report in chat, even with `silentTracking`: damage, hits, techniques, armor wear, debuffs, tips, and the Skill Score this one fight would be worth.
- **Nothing is rated or stored.** Elo, Skill Score, tier, wins and losses, the anti-farm cooldown, `fights_history.jsonl` and the webhook stay untouched. `/pvp last` keeps showing the last rated fight.
- **Strictly 1v1.** If a third player deals damage to either of them or takes damage from them, both are told, and that fight counts as a normal rated one. The spar goes on for the next fights.
- **Not during a fight.** A spar can't be requested, accepted or turned off while either player is in combat. What a fight is gets decided when it starts, so one that outlives the spar is still a spar.
- **It ends** after `sparDurationMinutes`, with `/pvp spar off`, when either player leaves, or when the server stops.

Damage, deaths and drops in a spar are real. Leaving in the middle of one costs nothing, though: `killOnCombatLog` only applies to rated fights.

## Fights that never count

Some fights say nothing about skill, so they leave no trace: Elo, Skill Score, tier, wins and losses, the anti-farm cooldown, `fights_history.jsonl`, the dataset and the webhook stay untouched for everyone in them. With `silentTracking` off, the players are told why. In a spar they are always told, instead of getting the report.

**OP gear** (while `ignoreOpGear` is on). The fight goes on, but has no result even if the gear is put away. It is enough that one participant goes over a limit at any moment of the fight:

| What | Limit |
|---|---|
| Enchantments on the items in both hands, the armor, and the weapon that dealt the hit | The maximum level of each enchantment, with data packs taken into account |
| Attack damage of the weapon, before enchantments and effects | `maxWeaponAttackDamage` (15). Only the base counts, so a one-shot with a Density V mace is fine |
| Max health | 20 |
| Attack damage of the player without the weapon and effects | Exactly 1: no changed base, added modifiers, or armor and offhand items with attack damage |
| Effects | Strength II, Resistance IV, Absorption IV, Regeneration II, Instant Damage II |

Servers where mods or data packs go beyond these limits on purpose (extra hearts, stronger weapons) should raise `maxWeaponAttackDamage` or turn `ignoreOpGear` off.

**Fake players** (while `ignoreFakePlayers` is on). A fake player is a server-side body without a real client: a mod's `FakePlayer`, a Carpet-style bot, a protocol of `zorya_protocols`. It is recognised by being built on a player or connection class of its own, not by its name or UUID. It is treated exactly like a mob: hitting it or being hit by it starts no fight and no combat tag, and it gets no profile, Elo, Skill Score, tier or history, and never reaches the dataset or the webhook. Fights between real players around it still count, only its part is missing: it neither turns a spar into a rated fight nor adds a third participant, and a kill it makes in a real fight counts like a mob's. Set `ignoreFakePlayers` to `false` (`/pvp config ignoreFakePlayers false`) to rate fake players like anyone else. The setting is not retroactive: fights rated earlier keep their scores, and the old profile of a bot can be cleared with `/pvp reset <name>`.

**Admin intervention** (always on). The fight is cancelled at once, and the next hit starts a new one:

- A participant dies to `/kill`, or to another mod that kills players the same way. Falling into the void still counts as a death.
- A participant switches to Creative or Spectator, or a player in one of these modes hits a participant.

A fight that is already decided is not cancelled: sending the loser to Spectator is fine.

## How fights are rated

- **Valid fights** last at least 3 seconds and have either 4+ HP of damage on both sides, 14+ HP on one side, a popped totem, or a kill on a non-AFK player. Mace, crystal and anchor bursts can be shorter.
- **No death** means a draw: Skill Score is updated, Elo is not.
- **Combat logging** is an Elo loss, unless the player was AFK or had no opponent left in the fight. The quitter's Skill Score stays the same unless `killOnCombatLog` is on.
- **Repeat opponents** on cooldown don't affect Elo, and the fight has a weight of 0.25 in Skill Score.
- **Mechanics** is made of fighting style (50%), techniques (up to 30%) and shield play (20%). Only style always counts. A part the fight gave no reason to judge is left out, and its weight goes to the others. Attack charge, defense and re-totem speed join only in fights where they were measured: attack charge (15%: none at 50% charge or less, full from 90%), defense (10%: a plain shield block is worth 0.6 and a parry 1, jump-resets follow a soft curve where resetting 20% of the hits taken gives 0.75 and 40% is perfect, plus a bonus per blocked mace smash) and re-totem speed (10%: full at 4 ticks or less, none from 40, and a failed re-totem counts as 40).
  - **Techniques** are the weighted sum of techniques / 4, up to 1. They are judged only if you landed at least 2 mace or spear hits (counted together); carrying one or a single stray hit is not enough. In any other fight they count only when they raise the score, so a plain sword or axe fight loses nothing.
  - **Debuffs:** if you threw harmful potions, 10 of the 30 points of Techniques go to their quality. See [Debuff potions](#debuff-potions).
  - **Fighting style** is `0.75 * max(crit, combo) + 0.25 * min(crit, combo)`. A sprint hit can't be a crit, so one strong style is enough for most tiers, and mastering both is needed for a full score.
  - **Crit score** is `1 - (1 - rate / 0.6)²`: 25% crits give 0.66, 30% give 0.75, 60% give 1. Each crit on a freshly broken shield adds 0.1, up to 0.2.
  - **Combo score** uses the same curve on the share of melee hits that belong to combos (3 or more in a row), but is never above the longest streak's score, `(streak - 1) / 5`. Sprint hits add up to 0.2.
  - **Shield play** counts only if an opponent blocked one of your hits and you had an axe in the hotbar or offhand during the fight (or broke the shield with anything else). It is 0.25 per broken shield plus 0.5 if an axe break was followed by a melee hit within `shieldPunishTicks`, up to 1.
- **Damage Ratio** is dealt / (dealt + taken). In long fights it's blended with the same ratio for armor durability: the share grows from 0% at 100 points of total wear to 30% at 400. Wear is added up hit by hit, so Mending and XP bottles don't hide it. It's skipped if either side took hits without losing durability, such as a player with no armor.
- **Fight weight** depends on how much of a fight it was: `0.35 + 0.65 * (half by duration up to 30 s + half by hits exchanged up to 16)`. A quickdrop still moves Elo in full.
- **Consistency** (wins and survival) is left out of Skill Score until the window holds 5 fights that aren't repeats.
- **One bad fight:** with 5+ fights in the window, the single worst one loses weight, from no change at 100 points below the average of the others down to 0.35 at 300 points.
- **Opponent's Skill** (never Elo) matters once the opponent has 3 valid fights, and fully from 5. Gaps up to 75 points change nothing, and the effect is full at 300.
  - Against a stronger opponent, Damage Ratio and Mechanics are lifted: `x + 0.5 * edge * x * (1 - x)`, and half of that for Mechanics. An even trade gains up to 62 points, and being crushed gains nothing.
  - A win over a weaker opponent has up to half the weight.
  - No fight scores above the opponent's Skill + 250, or above the Skill you had already proven if that's higher.
- **Resource Efficiency** starts from the value of the consumables spent per 100 damage: 0.5 at `efficiencyCostReference`, 1 when nothing was spent. Armor wear isn't part of it, because Damage Ratio already judges it. Then:
  - Heals: at 70% heal efficiency nothing changes. Cleaner heals close up to 25% of the gap to 1; wasted heals and healing an opponent take away up to 50%.
  - Comparison: spending less per 100 damage than the opponents closes up to another 25% of the gap. It counts in full once they spent 60 (four golden apples). Spending more than them costs nothing, so a quickdrop never hurts the winner.

## Tiers and review

Skill Score maps to 18 tiers, lowest to highest: `LT6`, `MT6`, `HT6`, `LT5`, `MT5`, `HT5`, `LT4`, `MT4`, `HT4`, `LT3`, `MT3`, `HT3`, `LT2`, `MT2`, `HT2`, `LT1`, `MT1`, `HT1`. Each number has a low (`LT`), middle (`MT`) and high (`HT`) tier. Players with fewer than `minFightsForTier` valid fights are `UNRANKED`. The default thresholds get closer together towards the top:

| Tier | LT | MT | HT | Colour |
|---|---|---|---|---|
| 6 | 0 | 90 | 175 | silver |
| 5 | 250 | 320 | 385 | teal |
| 4 | 450 | 510 | 570 | blue |
| 3 | 630 | 685 | 735 | violet |
| 2 | 785 | 830 | 870 | orange |
| 1 | 905 | 930 | 950 | gold |

Change them with `/pvp config tierThresholds.HT3 720`. They must increase from `LT6` to `HT1` and stay within 0–1000. Tiers aren't stored: they're worked out from the current Skill Score, so new thresholds apply at once.

Every tier number has its own colour, brighter from `LT` to `HT`; `UNRANKED` is grey. The tier is shown in it by `/pvp stats`, `/pvp review` and `/pvp top`, and in the dossier menu.

`/pvp review` compares the player with the benchmarks of their next tier, or of `HT1` for players already at the top. An `UNRANKED` player is compared with the tier above the one their Skill Score would give. A tier's benchmark is its threshold divided by 1000, on a 0–1 scale, for every metric: Skill Score is a weighted average of 0–1 parts, so a player whose parts all reach that score sits right at the threshold.

| Metric | Value | Score |
|---|---|---|
| `damage_ratio` | Dealt / (dealt + taken), with armor wear in long fights | Same as value |
| `attack_charge` | Mean attack charge | 0 at 50% charge, 1 at 90% |
| `mechanics` | The Mechanics part of Skill Score | Same as value |
| `defense` | Shield blocks and parries (only if you blocked), jump-resets and blocked mace smashes | Same as value |
| `retotem` | Mean re-totem ticks, with a failed one counted as 40 | 1 at 4 ticks, 0 at 40 |
| `heal_efficiency` | Useful heals / all heals | Same as value |
| `consistency` | Win part (60%) plus survival part (40%), from 5 fights | Same as value |

Metrics are averaged over the Skill Score window. A metric that no fight in the window measured, such as re-totem speed for a player who doesn't use totems, is skipped, so it never shows up as a weakness. `defense` and `heal_efficiency` are only stored for fights played since this version. The review lists up to two strengths (at or above the target, biggest lead first), up to three weaknesses (biggest gap first, with the current value and the target) and a [tip](#tips) for each weakness. Crits are scored on the same curve as in Mechanics. While strong combos carry a player's style, crits below the target are shown without a score instead of as a failure. Players with no shield in any known fight are not told to use one. If at least 40% of 3 or more debuff potions missed or also hit the thrower, there is a tip for that too.

### Tips

A tip is a line with the metric's name and one piece of advice; the value and the target are in the weakness right above it. It is picked by what is wrong, by your level and, on a kit tab, by the kit:

| Level | Tiers |
|---|---|
| Beginner | `LT6` to `HT5` |
| Intermediate | `LT4` to `HT3` |
| Advanced | `LT2` to `HT1` |

An `UNRANKED` player gets the level of the tier their Skill Score would give. On a kit tab the level is the higher one of your overall tier and the kit's tier: a strong player with three spear fights already knows the keys. The target tier and the numbers are still the kit's. `/pvp review` is always about Overall; a spar report is about the kit of that fight.

## Combat kits

Each player's side of a fight belongs to at most one kit, so two opponents can have different ones. The first rule that matches decides:

1. **Crystal, Mace or Spear:** a special weapon did its part (see below). If several did, the one with the largest share of your damage wins.
2. **Crystal:** you dealt less than 4 damage, but carried end crystals with obsidian or a respawn anchor.
3. **SMP:** you had an SMP set of supplies.
4. **Axe & Shield:** an axe together with a shield (or a shield you disabled), or an axe and no sword.
5. **Sword:** a sword.
6. Anything else counts only in **Overall**.

**An SMP set of supplies** means different kinds of supplies, carried at the start or used: totems, golden apples, ender pearls, potions, experience bottles, wind charges, cobwebs. Three kinds are enough, and two are when you used at least one of them. A totem and a pearl nobody touched don't turn a sword duel into SMP.

**Special weapons** are judged by their share of the damage you dealt and by their hits. Explosions are crystals and anchors, not TNT minecarts. A mace or spear you only carried changes nothing.

- **Crystals and anchors** count with any of: half of the damage; 35% of the damage, unless it was exactly one blast; 20% of the damage with at least 3 blasts that make up 35% of all your hits.
- **The spear** counts the same way without an SMP set. With one, it has to be your main weapon: half of the damage, or 35% of the damage with at least 3 spear hits that make up half of all your hits. SMP is played with and without a spear.
- **The mace** needs 35% of the damage, or half of it with an SMP set: one lucky smash doesn't make an SMP fight a mace fight.

Old fights that didn't count spear hits or blasts yet are judged by the damage: 35% is enough.

A kit has its own Skill Score, tier, metrics, review and win/loss record, calculated with the usual formulas from its fights alone. They never affect your real Skill Score, tier or Elo.

- **`≈`** in front of a kit's tier means approximate: it rests on fewer fights than your own tier. Below `minFightsForTier` valid fights (5 by default) the kit is `UNRANKED`, with a provisional tier.
- **Confidence** shows how much data is behind it. It adds up the weights of the kit's fights, so very short fights and repeat opponents add little: low below 5, medium from 5, high from 15 (one and three times `minFightsForTier`).
- **Elo** is always the overall one; there is no Elo per kit.
- Kits cover the last 400 rated fights at most, so their totals can be lower than the Overall ones. Combat logs that gave no Skill Score count only in Overall.

The kits of stored fights are worked out again from `fights_history.jsonl` once, on the first start with this version. That start takes longer on a server with a large history: about 7 seconds in a test with 900 MB. A fight that is no longer in the file keeps the kit it had; one that never got a kit counts only in Overall. Skill Score, tier and Elo don't change.

### What a kit tab shows

A kit tab has only the rows that mean something for that kit, and its strengths, weaknesses and tips are about those rows alone.

| Row | Overall | Crystal | Mace | Spear | SMP | Axe & Shield | Sword |
|---|---|---|---|---|---|---|---|
| Damage ratio | yes | yes | yes | yes | yes | yes | yes |
| Attack charge | yes | — | — | yes | yes | yes | yes |
| Crit rate | yes | — | — | — | yes | yes | yes |
| Defense | yes | — | yes | yes | yes | yes | yes |
| Shield parries | yes | — | yes | — | yes | yes | — |
| Re-totem speed | yes | yes | yes | yes | yes | — | — |
| Heal efficiency | yes | yes | yes | yes | yes | if measured | if measured |
| Mechanics | yes | yes | yes | yes | yes | yes | yes |
| Consistency | yes | yes | yes | yes | yes | yes | yes |
| Mace techniques | yes | — | yes | — | — | — | — |
| Spear techniques | yes | — | — | yes | if measured | — | — |

Attack charge is left out for the mace on purpose: a smash gets its fall bonus whatever the charge, and Stun Slam and Breach Swap hit right after a slot switch, which resets it.

A kit tab also shows only the style tags that belong to the kit, `balanced` when none of yours does. Overall shows all of them.

## Dossier menu

`/pvp menu [player]` shows the same data as `/pvp stats` and `/pvp review` in one window. Players can also click **[Open menu]** under the output of those two commands. What opens depends on the client:

- **With the mod:** a custom screen. The header has the name, tier, Skill Score, Elo with peak, win/loss record and style tags. Under it is the ladder of 18 tiers `LT6 → MT6 → HT6 → … → HT1` with your tier highlighted in its colour (muted while it is provisional) and a bar showing progress to the next one. In a narrow window (a GUI under about 426 pixels wide) only your tier, the `LT` tiers and `HT1` are labelled. The tier badge next to the name has the tier's colour too. The left column lists core metrics, each with a bar and a tick at the target tier's benchmark; metrics with no data show `N/A`, and hovering technique rows shows the counts. Crits and shield parries have no bar: they are informational parts of Mechanics, not review metrics. The right column, **Review**, has strengths, **Weaknesses (target …)** with the three biggest gaps at most, and **Tips**. Both columns scroll. `Esc` or **Close** closes it. Once you have fights with a [kit](#combat-kits), tabs above the header switch between Overall and each kit. When all seven fit, kits you haven't played are there too, dimmed, with a tooltip that tells what counts for them; otherwise only the played ones are shown, and in a narrow window they become `◀ Crystal (2/5) ▶`. The tabs also work with `Tab` and `Enter`. A kit tab shows its approximate tier (`≈`), the confidence, the number of fights and the overall Elo.
- **Vanilla client:** a read-only double chest, in English. Top row: nether star (tier, its name in the tier's colour, and progress), player head (Skill, Elo, fights), name tag (style). Second row: a progress bar of glass panes. Left: diamond sword (attack charge), netherite axe (damage ratio), spectral arrow (crits, informational, never coloured), shield (defense and parries), totem (re-totem speed), golden apple (heal efficiency), mace and trident (mace and spear techniques), blaze powder (mechanics), clock (consistency). Right: emerald (strengths), redstone (**Weaknesses (target …)**, up to three), book (**Tips**). A green name means the metric is at the target tier, red means below, yellow means not scored, grey means no data. Bottom row: buttons for Overall (compass), Crystal (end crystal), Mace (mace), Spear (trident), SMP (totem), Axe & Shield (iron axe) and Sword (diamond sword), with the approximate tier, fights and confidence. A click switches the page in place, and the selected button glints. A kit with no fights is a grey dye that tells what counts for it. A row a tab doesn't show is plain glass. Items can't be taken, moved, swapped or dropped. The barrier closes the menu.

**Open PvP dossier** opens your own dossier with a key. It's unbound by default; set it in *Options → Controls → Key Binds → PvP Analysis*. It needs the same permission as `/pvp menu` and works once a second at most.

Under the hood the server sends the data in the `pvp_analysis:open_dossier_v3` packet, all kits at once, and the hotkey uses `pvp_analysis:request_dossier`. Both are optional (registered as optional on NeoForge, sent only to clients that support them on Fabric), so vanilla clients never get kicked over them. If the client and the server have versions of the mod with different packets, the chest menu opens instead, and the hotkey still works.

## Techniques and metrics

Techniques appear under `techniques` in the fight record, counted per fight. The timing keys are under `techniques.` in the config.

| Key | Detected when | Config |
|---|---|---|
| `breach_swap` | A hit with a Breach mace, switched to or from another weapon within a few ticks | `breachSwapTicks` (3) |
| `stun_slam` | An axe disables a shield, then a mace smash hits the same opponent. Crits with a sword or an axe never count | `stunSlamTicks` (30) |
| `shield_punish` | A sword crit right after disabling a shield | `shieldPunishTicks` (20) |
| `wind_charge_mace` | A mace smash soon after throwing a wind charge | `windChargeTicks` (60) |
| `elytra_mace` | A mace smash while gliding or right after the elytra closed | `elytraMaceTicks` (10) |
| `wind_burst_chain` | Two or more mace smashes in a row without touching the ground, counted once per chain | `windBurstChainTicks` (60, longest gap) |
| `pearl_mace` | A mace hit soon after an ender pearl teleport | `pearlMaceTicks` (30) |
| `mace_block` | A falling mace smash stopped with a shield (credited to the defender) | `minSlamFallDistance` (1.5) |
| `shield_parry` | A block made soon after raising the shield, not by holding it up | `shieldParryMinTicks` / `shieldParryMaxTicks` (2 / 11) |
| `jump_reset` | A jump right after taking melee damage, to cut the knockback | `jumpResetTicks` (4) |
| `cobweb_trap` | An opponent gets stuck in a cobweb you placed near them during the fight. One web counts once, and webs added while they are still stuck are the same trap | `cobwebTrapRadius` (2.5) |
| `spear_jab` | A spear jab that lands from far melee range | `spearJabMinDistance` (2.5) |
| `spear_charge` | A hit with a raised spear (right click held), at any speed, or a jab while the two players close in fast (blocks per second) | `spearChargeMinSpeed` (8.0) |
| `spear_lunge` | Thrown forward by a spear (the Lunge enchantment) into a spear hit: the same jab, or the next hit soon after | `spearLungeHitTicks` (20) |
| `spear_mace_combo` | A spear hit, then a mace hit on the same target | `spearMaceComboTicks` (30) |
| `crystal_burst`, `anchor_burst`, `cart_burst` | Damage from an end crystal, respawn anchor or TNT minecart | |
| `combo` | Three hits in a row without being hit back | |

### Re-totems

What counts depends on the inventory at the moment of the pop. A totem already in the other hand leaves nothing to do.

| Situation | Result |
|---|---|
| No spare totem anywhere in the inventory, even if one is picked up later | Not judged |
| The spare is in either hand within `techniques.retotemWindowTicks` (60) | Timed |
| The spare is taken later, or not at all, and the player lives | Not judged: a shield or a heal came first |
| The player dies within `techniques.retotemFailTicks` (100) without having taken the spare | Failed re-totem, counted as 40 ticks. The void doesn't count, and `/kill` cancels the whole fight |

### Debuff potions

Splash and lingering potions with a harmful effect are scored when they are thrown during a fight. Turtle Master (Slowness together with Resistance) is ignored. Each throw gets `opponent * (1 - self / opponent)`, from 0 to 1, where the two values are the shares of the effect each player got:

- **Splash:** the splash density, 1 for a direct hit down to 0 at 4 blocks. Vanilla scales both duration and instant damage by it. With several opponents, the strongest one counts.
- **Lingering:** how many times the cloud applied its effects. A clean touch is a full score.
- A miss, or a potion that only hit the thrower, is 0. A splash that only reached players outside the fight is not counted.

Notes:

- A shield block just before the first damage of a fight still counts for that fight.
- Vanilla shields block only from the 5th tick after being raised, so on 1.21.1 a parry falls between ticks 5 and 11: a window of 0.35 s, which leaves room for the ping.
- The server sees jumps through movement packets. A jump in the same tick as the hit counts if it arrives after the hit. Being lifted by knockback is not a jump: the first tick must rise by the full jump height, so a jump cut short by a low ceiling or a cobweb is not counted.
- A TNT minecart set off by a rail or a crash has no attacker in vanilla. Its damage goes to the player who placed the cart, or to the shooter if a flaming arrow set it off.

Per-fight metrics in the fight record. A value that couldn't be measured in that fight (no melee hits, no totem popped) is left out of the JSON.

| Fields | Meaning |
|---|---|
| `avg_attack_charge` | Mean attack cooldown, from 0 to 1, at the start of each melee swing that dealt damage |
| `shield_blocks`, `shield_parries`, `shield_parry_rate` | Hits stopped by the player's shield, and how many were parries |
| `melee_hits_taken`, `jump_resets`, `jump_reset_rate` | Melee hits received and how many were jump-reset |
| `retotems`, `avg_retotem_ticks`, `failed_retotems` | Spare totems taken in hand in time after a pop, the mean ticks it took, and the failed ones. See [Re-totems](#re-totems) |
| `shield_in_kit`, `axe_in_kit` | Whether a shield or an axe was in the hotbar or offhand at any moment of the fight |
| `debuffs_thrown`, `debuff_misses`, `self_debuffs`, `debuff_quality` | Harmful potions thrown, those that reached nobody, those that reached the thrower, and their mean score from 0 to 1 |
| `heals_used`, `wasted_heals`, `enemy_heals`, `heal_efficiency` | Golden apples and instant health used, the wasted ones, and opponents healed with your potions |
| `crit_score`, `combo_score`, `sprint_hits`, `punished_breaks` | The two style scores, sprint knockback hits, and axe shield breaks followed by a hit |
| `armor_wear`, `armor_wear_dealt`, `xp_bottles_used` | Armor durability lost to and taken from opponents, and XP bottles thrown |
| `skill_weight`, `opponent_skill` | Weight of the fight in Skill Score, and the opponents' mean Skill before it |
| `spear_hits`, `spear_damage`, `cart_damage` | Spear and TNT minecart damage |

A golden apple is useful when it gives any one of these: health (eaten at or below `healWasteHealthFraction`), at least 1 point of new absorption, or at least 4 points of saturation. So an apple at full health before a trade is not a waste, but a second one on top of full absorption and saturation is. Instant health only restores health, so near full health it is always wasted. Other food is not counted at all.

The player profile keeps `avg_attack_charge` and `avg_retotem_ticks` over the Skill Score window, shown by `/pvp stats`. Dossiers sum or average all of these over the period.

New style tags: `elytra_mace`, `spear_specialist`, `shield_parry`, `fast_retotem`, `cart_pvper`, `cooldown_disciplined` and `jump_resetter`. A coefficient that is only sometimes measured, such as `shield_parry`, is averaged over the fights that have it.

### Spears

Minecraft 1.21.1 has no spear, but backport mods add one. An item counts as a spear if its id matches `spearItemPatterns` or if it is in the item tag `#pvp_analysis:spears`, which includes the vanilla tag `#minecraft:spears` when a backport adds it. The defaults cover the vanilla spears of 1.21.11+ and the usual backport names, such as `somemod:spear` or `somemod:iron_spear`. For other names, add a pattern:

```
/pvp config spearItemPatterns minecraft:*_spear,*:spear,*:*_spear,somemod:*_lance
```

Or add the items to the tag in a datapack, in `data/pvp_analysis/tags/item/spears.json`:

```json
{"values": [{"id": "somemod:pike", "required": false}]}
```

Spear hits are recognised even when a mod uses its own damage type for them, as long as the damage comes straight from the player. Enchantments and data components don't matter.

What counts (checked against Barched 0.0.12 and Vanilla Backport 1.2.2, which both add `minecraft:netherite_spear`):

- **Jab** (left click): always counts as a spear hit. It is a `spear_jab` from `spearJabMinDistance` blocks, and a `spear_charge` too from `spearChargeMinSpeed`.
- **Charge** (right click held), from either hand: always a `spear_charge`. The backport itself decides how fast you must be moving to deal damage.
- **Lunge**: a `spear_lunge` when the enchantment pushes you and that jab, or another spear hit within `spearLungeHitTicks`, hurts an opponent. At most one per hit. The enchantment pushes on every jab, so a lunge without a hit is not counted.
- **Not counted:** a jab that hits nobody; hits stopped by a shield; hits on mobs; hits by or on players in Creative.

The spear row in the menu counts techniques, not hits, so a spear hit that was no technique leaves it at "no data". `spear_hits` in the fight record counts every hit.

### Disconnects

| `disconnect_reason` | When | Result |
|---|---|---|
| `MANUAL` | The client closed the connection | Combat log, immediately |
| `TIMEOUT` | Read timeout, connection reset, or logging in over a stuck session | Combat log if the player doesn't return within `combatLogGraceSeconds` |
| `KICK` | Any disconnect by the server: `/kick`, ban, idling, spam | No penalty |
| `SERVER_SHUTDOWN` | The server is stopping | No penalty |

A `MANUAL` or `TIMEOUT` disconnect below the `combatLogMinDamage` threshold isn't penalised either. The fight stays open during the grace period, so its record and webhook arrive once it ends. Stopping the server cancels any pending penalty.

> **Using Velocity or BungeeCord?** If a player loses connection to the proxy, your server may see it as `MANUAL`.

## Resetting statistics

**`/pvp reset <player>`** clears the player's Elo, Skill Score, tier, wins, losses and draws, fight window and techniques.

- Anti-farm cooldowns are cleared on both sides, so the next fight against a recent opponent is rated again.
- Their spar ends. A fight they are in is dropped without a result for everyone in it.
- The player gets a chat message if online, even with `silentTracking`.
- `fights_history.jsonl` stays whole, so opponents keep their history. For the reset player, `/pvp last`, `/pvp losses` and new dossiers only show fights after the reset (`reset_at` in the profile).
- An online player with that name comes first; use a UUID when a name was reused, or for a player called `all`.

**`/pvp reset all`** shows how many profiles there are and waits 30 seconds for `/pvp reset all confirm` from the same sender. Players also get a **[Confirm reset]** button. Then `players/` and `fights_history.jsonl` move to `pvp_analysis/backups/reset-YYYY-MM-DD_HH-mm-ss/` (server time), and all running fights and spars end. If the backup fails, nothing is reset. Exported dossiers stay where they are.

To restore a backup, stop the server and move both back into `pvp_analysis/`, replacing what is there.

## Sharing a dataset

Real fights are the best way to calibrate the formulas. If you'd like to help, run `/pvp export-dataset` and share the file it creates in `pvp_analysis/exports/`. This is voluntary: the mod never sends the file anywhere, and you can read it before you share it.

- Names are removed. UUIDs become `p_001`, `p_002` and so on: the same player keeps the same pseudonym within one file, but gets a new random one in the next export.
- Fight ids are replaced with numbers, and times count from the first fight instead of showing the real date.
- `elo_before` and `elo_after` are rounded to the nearest 10, so they can't be matched against a leaderboard. `fights_history.jsonl` keeps the exact values.
- The first line holds the mod, loader and Minecraft versions, the export day (`YYYY-MM-DD`, UTC) and the current balance settings. Permissions and the webhook URL and token are left out.
- All fights in `fights_history.jsonl` are included, also invalid ones and those from before a `/pvp reset <player>`.

Fight statistics stay exact, so someone who already has your history or webhook data could match fights by their numbers.

Item ids are kept as they are, in `gear`, `consumables`, `lost_loot` and the `itemValues` of the metadata. Ids from other mods (`somemod:ruby_sword`) tell what your server runs; look through the file if that matters to you.

### Dataset version 5

Each fight also carries raw diagnostics for calibration. They are in `fights_history.jsonl` and the webhook too, and none of them changes Skill Score, Elo or the winner.

| Per fight | Meaning |
|---|---|
| `schema_version`, `mod_version` | Record layout (4) and the mod that wrote it; records without them are older |
| `balance_config_hash` | 12 hex digits of SHA-256 over the balance settings only, so fights judged by the same rules can be grouped. The metadata line has the hash of the current settings |
| `end_reason` | `death`, `timeout`, `combat_log`, `cancel` (broken off without a penalty, e.g. a kick) or `shutdown`. Voided fights are never stored |
| `avg_mspt` | Mean server tick time up to the last blow, whole ms |

| Per participant | Meaning |
|---|---|
| `damage_by_kind` | Damage dealt as `melee`, `ranged`, `crystal`, `anchor`, `cart`, `mace`, `other`; they add up to `damage_dealt` |
| `death_cause`, `killing_blow_kind` | Only for the dead: `player_melee`, `projectile`, `explosion`, `fall`, `fire_lava`, `void`, `mob`, `self` or `other`; the kind is absent unless another player dealt the blow |
| `unattributed_damage_taken`, `self_damage` | From the world and mobs, and from the player's own doing; not part of `damage_taken` |
| `start_loadout` | `armor_points`, `armor_toughness`, `protection_epf` (summed levels of the four Protection enchantments on armour), `weapon_attack_damage` of the weapon in hand, `effects_at_start` (vanilla combat effects only) |
| `ping_avg_ms`, `ping_max_ms` | Rounded to 25 ms |
| `first_hit_ms` | From the start of the fight to the first damaging hit |
| `min_hp_fraction`, `end_hp_fraction` | Health / max health; the end is the moment of the last blow |
| `ticks_below_30pct`, `damage_dealt_below_30pct` | Time spent and damage dealt below 30% health |
| `hit_interval_avg_ms`, `hit_interval_median_ms` | Between the player's own damaging hits |
| `counter_hit_median_ms` | From being hit to hitting that opponent back |
| `glide_ticks`, `pearls_used`, `crystals_placed`, `anchors_charged` | Elytra flight, ender pearls thrown, crystals and anchor charges during the fight |
| `shield_disables_taken`, `damage_taken_shield_disabled` | Times an opponent disabled the shield, and their damage taken within 100 ticks after a disable |
| `melee_hits_below_30pct`, `crits_below_30pct` | Own melee hits, and crits whose hit was dealt, below 30% health |
| `avg_attack_charge_below_30pct`, `avg_attack_charge_above_30pct` | Mean attack charge of melee hits below 30% health, and at 30% or more (the player's own baseline) |
| `consumes_finished`, `consumes_interrupted` | Food and drinks finished; uses of at least 5 ticks that ended unfinished because the player let go, switched the slot or died. Damage does not interrupt eating |
| `damage_taken_consuming` | Opponent damage taken while eating or drinking |
| `max_combo_taken`, `combos_taken`, `combo_taken_avg_ms` | Longest streak of melee hits taken (from anyone, at most 30 ticks between two), streaks that reached 3 hits and their mean time from the first hit to the last. The player's own hit, a hit on their shield or their death ends a streak. Unlike `max_combo`, it has a time limit |
| `water_ticks` | Ticks in water |
| `totemless_threat_ticks`, `totemless_threat_ticks_with_spare` | Ticks under threat (below 30% health, or within 100 ticks of the player's own totem pop) with no totem in either hand; the second counts those with a spare in the inventory, a slow or forgotten re-totem |
| `mace_smashes` | Own damaging falling mace smashes |
| `mace_misses`, `mace_misses_punished` | Falling mace swings with an opponent within 8 blocks that hit nothing by the landing (or 40 ticks); those followed by opponent damage within 50 ticks |
| `mace_miss_fall_damage`, `mace_miss_damage_taken` | Fall damage taken because of misses (up to the first landing), and opponent damage within 50 ticks after a miss |
| `opponent_windows`, `opponent_windows_converted` | Moments in which an opponent was open, and those the player used to deal damage, each with the keys `shield_disabled` (100 ticks after the player's own shield break), `consuming` (an opponent within 8 blocks who has been eating or drinking for 5 ticks, until they stop) and `mace_miss` (50 ticks after an opponent's miss) |
| `rtt_samples`, `rtt_median_ms`, `rtt_p95_ms`, `rtt_jitter_ms` | Answered latency pings, one every 10 ticks in combat; their median and 95th percentile, rounded to 25 ms; the mean difference between two consecutive ones, to 5 ms |
| `swing_attacks`, `swing_misses`, `swing_accuracy` | Attacks with a melee weapon that touched an opponent, also a shield or an invulnerable one; swings into the air with an opponent within 4.5 blocks in front of the player; attacks / (attacks + misses). Spears are left out |
| `sprint_reset_chances`, `sprint_reset_hits`, `sprint_reset_avg_ms` | Charged hits without a crit, at most 60 ticks after the previous hit, before which a sprint hit had ended the sprint on the server; those that were sprint hits again; the mean time from a hit to the next start of the sprint over those |
| `distance_hits`, `hit_distance_avg` | Direct melee hits (no sweep, no spear) and the mean distance from the attacker's eyes to the victim's hitbox, in blocks, as the server sees it |
| `rewound_hits`, `hit_distance_rewound_avg` | The same to where the attacker saw the victim |
| `rewound_hits_beyond_reach` | Of those, hits from more than 0.3 blocks beyond the attacker's reach. It shows how wrong the estimate is, not who cheats |
| `asymmetry_hits`, `distance_asymmetry_avg` | How much further away the victim saw the attacker than the attacker saw the victim; positive when the attacker hit from where the victim could reach worse |
| `outranging_hits` | Hits within the attacker's reach while the victim saw the attacker beyond their own, both with 0.3 blocks to spare |

A value that could not be measured is absent, not 0: the four low health fields when health was never seen, each attack charge average without a measured hit, `combo_taken_avg_ms` without a streak of 3, both `totemless_*` fields when the player had no totem at all (none in a hand, popped or found during a threat), the round trip times without an answered ping (the jitter needs two), `swing_accuracy` without attacks and misses, `sprint_reset_avg_ms` without a timed reset, and each mean distance without a measured hit. Counts are always written. Both window maps always hold all three keys. A fight stays open until the combat tag runs out; health, gliding, environment damage, water, totem ticks, meals that no blow fell into, mace misses, the windows of those meals and misses, swings, and `avg_mspt` from after its last blow are left out.

Compare a player with themselves: melee hits at 30% health or more are `melee_hits - melee_hits_below_30pct`, and crits likewise `crits - crits_below_30pct`.

Limits of these fields: teammates of a shield breaker get no `shield_disabled` window; a smash into a target that is still invulnerable touches nothing and counts as a miss; conversion is basic, checking only the distance when a window opens, not reach, line of sight or latency.

**Latency.** `ping_avg_ms` is vanilla's own number: a smoothed value, measured every 15 seconds. The `rtt_*` fields are measured twice a second and also contain the wait for the client's next frame, so they are usually a little higher. A proxy or protocol translator may answer pings itself: don't trust an RTT far below the ping of the same player. In fights with more than 4096 samples (about 34 minutes) the median and the percentile describe the newest 4096, while `rtt_samples` and the jitter cover all.

**Swings.** The client doesn't say that it missed; the mod counts a swing for which it sent no reason, such as an attack, a use, digging or a dropped item, in the last 2 ticks. In doubt a swing is not a miss:

- In Survival a click on a block is never a miss, even with an opponent right beside it. In Adventure the client doesn't report such a click, so there it counts as one.
- An attack the server refuses because of the distance is neither an attack nor a miss.
- For 6 ticks after a block is broken, no swing is a miss. After a use for which the server plays the swing itself (a bed that explodes, for example), the next swing within 20 ticks isn't one either.
- A missed mace smash can be in both `mace_misses` and `swing_misses`.

**Distances as the players saw them** are estimates. A client shows other players where they were one round trip and about 3 ticks earlier, so the mod goes back that far in the last positions, which it keeps in memory only during combat. There is no such distance without a measured RTT, with one above 1000 ms, or right after a teleport. Lag spikes, client mods and proxies make single hits wrong: use these fields for statistics over many hits, **never as evidence against a player**. They never change, cancel or check a hit.

The export holds no names, UUIDs, coordinates, world names, tokens or custom item names.

**Comparing tiers across versions:** `tier` in fights recorded before the middle tiers uses the 12-tier scale, and old lines are never rewritten. Recompute it from `skill_after` with one scale before comparing (`UNRANKED` stays as it is). `balance_config_hash` also changes with the thresholds, although the Skill Score and Elo formulas do not, so fights from both sides of the upgrade fall into different groups.

**For analysis:** `style`, `skill_after` and `tier` are computed from the fight itself and the fights before it. Don't use them as features to predict a fight's outcome; that leaks the answer into the input.

## JSON and webhook integration

Data is stored in `pvp_analysis/` in the server root (the game folder in singleplayer and LAN worlds):

| File | Contents |
|---|---|
| `players/<uuid>.json` | Player profiles |
| `fights_history.jsonl` | One finished fight per line, including invalid ones (`"valid": false`) |
| `dossiers/<uuid>_<N>d.json` | Exported dossiers |
| `dossiers/<uuid>_<N>d_<kit>.json` | Exported dossiers of one kit |
| `exports/dataset-<time>.jsonl` | Anonymous datasets: a metadata line, then one fight per line |
| `backups/reset-<time>/` | Profiles and history from before a `/pvp reset all` |

A shortened fight record:

```json
{
  "type": "1v1",
  "valid": true,
  "schema_version": 4,
  "end_reason": "combat_log",
  "duration_seconds": 42.5,
  "participants": [
    {
      "name": "Alex",
      "outcome": "LOSS",
      "combat_logged": true,
      "disconnect_reason": "TIMEOUT",
      "disconnect_status": "combat_log",
      "damage_dealt": 18.5,
      "techniques": {"stun_slam": 1, "shield_parry": 2},
      "avg_attack_charge": 0.94,
      "shield_blocks": 3,
      "shield_parries": 2,
      "retotems": 1,
      "avg_retotem_ticks": 6.0,
      "elo_before": 1000.0,
      "elo_after": 994.0
    }
  ]
}
```

`disconnect_reason` and `disconnect_status` only appear for players who disconnected during the fight. The status is `combat_log`, `timeout_recovered` (returned in time) or `not_penalized`.

### Webhook

The webhook is off by default. To enable it:

```
/pvp config webhook.url https://example.com/pvp
/pvp config webhook.token your-token
/pvp config webhook.enabled true
```

The mod sends valid fights and exported dossiers as JSON `POST` requests. If a token is set, it is sent as `Authorization: Bearer <token>`. Network errors, HTTP 429 and 5xx responses are retried, up to three attempts in total. On shutdown the server waits up to 5 seconds for requests still in flight.

`/pvp config` and the server log show only the scheme and host of `webhook.url` (`https://discord.com/***`), so a token in the path or query never reaches chat or `latest.log`.

```json
{"event": "fight_finished", "schema_version": 1, "sent_at": 0, "fight": {}}
{"event": "player_dossier", "schema_version": 1, "sent_at": 0, "dossier": {}}
```

`fight` uses the same format as `fights_history.jsonl`; each participant has a `tier` after the fight. A dossier also carries the review:

```json
{
  "tier": "HT4",
  "next_tier": "LT3",
  "target_tier": "LT3",
  "points_to_next_tier": 30.0,
  "strengths": [{"metric": "heal_efficiency", "label": "Heal efficiency", "unit": "ratio", "value": 1.0, "target": 0.63, "gap": 0.37}],
  "weaknesses": [{"metric": "retotem", "label": "Re-totem speed", "unit": "ticks", "value": 30.0, "target": 17.32, "gap": 12.68}],
  "recommendations": ["Re-totem speed: Give the spare totem one fixed hotbar key, and refill that slot in every pause, before you eat."]
}
```

`recommendations` are the [tips](#tips): their text depends on the tier and, in a kit dossier, on the kit, and they don't repeat the numbers, which are in `weaknesses`. `next_tier` and `points_to_next_tier` are left out at `HT1`. An `UNRANKED` dossier adds `fights_to_rank`. `unit` is `ratio` (0 to 1) or `ticks` (lower is better), and `gap` is always the distance between `value` and `target`.

A dossier without a kit also has `kits`, with one entry per kit played:

```json
{
  "kits": {
    "crystal": {"fights": 21, "wins": 18, "losses": 3, "draws": 0, "skill": 565.6, "tier": "MT4", "confidence": "high"},
    "mace": {"fights": 3, "wins": 2, "losses": 1, "draws": 0, "skill": 561.4, "tier": "UNRANKED", "provisional_tier": "MT4", "confidence": "low"}
  }
}
```

The keys are `crystal`, `mace`, `spear`, `smp`, `axe_shield` and `sword`. These numbers cover the stored fights (up to 400), not the period of the dossier; `fights` counts valid ones without repeat opponents. `provisional_tier` is only there for `UNRANKED`.

`/pvp dossier <player> 30d crystal` saves a dossier of one kit. It has `kit` and `confidence` instead of `kits`, and everything except Elo (`elo`, `peak_elo`, `elo_change`) describes that kit alone.

> **Webhook consumers:** a kit dossier arrives as the same `player_dossier` event. Check `kit`: if it is present, don't store the dossier as the player's general one.

The token is stored in the config as plain text, so restrict access to that file.

## Building from source

```
./gradlew build
```

The jars are written to `fabric/build/libs/` and `neoforge/build/libs/`. `./gradlew :fabric:runGameTest` and `:neoforge:runGameTest` run real fights on a dedicated server; `:fabric:runClient` and `:neoforge:runClient` start a client for checking the dossier screen.

## License

[MIT](LICENSE)
