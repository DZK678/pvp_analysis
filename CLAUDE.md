# PvP Analysis

Minecraft 1.21.1 mod (Java 21, NeoForge + Fabric). All analytics run on the logical server (dedicated, singleplayer or Open to LAN): PvP sessions, Skill Score, soft Elo, techniques, combat cost, AI export. The client part is optional and only adds the custom dossier screen; vanilla clients get a chest menu.

## Language

- Branch names, commit messages, pull requests, code comments and technical documentation (including this file and `README.md`) are written strictly in English.
- The only exceptions are `README.uk.md` and `uk_ua.json`, which stay Ukrainian.
- Player-facing text is English by default. Chat goes out as `translatableWithFallback`: every message is a `Text` in `core/text/Texts` (key + English fallback), core code returns `Msg`, and `mc/Chat.of` turns it into a component. Vanilla clients see the fallback; clients with the mod see `en_us.json` / `uk_ua.json`. A new message means a `Texts` constant plus both lang entries; `TranslationCatalogTest` checks that the fallback equals `en_us` and that `uk_ua` has the same `%s` count. Keep `%s` / `%n$s` / `%%` only (the Minecraft format).
- The chest menu is only shown to clients without the mod, so it uses plain English (`Msg.english()`). JSON (fight records, dossiers, webhook) is English too.

## Commands

- `./gradlew build` — both jars plus unit tests (`fabric/build/libs`, `neoforge/build/libs`)
- `./gradlew :common:test` — unit tests only (seconds)
- `./gradlew :fabric:runGameTest` / `:neoforge:runGameTest` — real fights on a dedicated server; **run after changes in `mc/`, `mixin/`, `network/` or the loader entrypoints**, `build` does not run them
- `./gradlew :fabric:remapGametestJar` — game tests for checking the production jar (also needs the `fabric-gametest-api-v1` module)

## Architecture

`common/src/main/java/dev/pvpanalysis/`
- `core/` — all logic, **no Minecraft imports**. `PvpAnalysis` wires the components together.
  - `combat/` `CombatSessionManager` → `CombatSession` → `FightValidator`; `OpGearRule` (`Loadout` → `VoidReason`) — vanilla limits, the player is read by `mc/Loadouts`
  - `model/Hit` — one hit (attack charge, spear, distance, closing speed); every event from `mc/` goes into `CombatSessionManager`
  - `technique/TechniqueDetector` (per-player history outside sessions), `technique/SpearMatcher` (glob patterns `spearItemPatterns`)
  - `cost/CombatCostTracker`, `rating/` (`SkillCalculator`, `OpponentScaling`, `SoftEloCalculator`, `StyleCalculator`, `FightProcessor`, `PvpTier`)
  - `text/` — `Texts` (every player-facing message), `Msg` (key, English fallback, arguments)
  - `review/PlayerReviewAnalyzer` → `PlayerReview` (tier, strengths, weaknesses, advice as `Msg` plus English `recommendations` for JSON); `ReviewMetric` — review metrics; `DossierView` — everything both menus show, already formatted
  - `spar/SparManager` — `/pvp spar`: requests and running spars, in memory only. `review/SparReport` is the chat report, `review/FightBreakdown` the lines it shares with `/pvp last`
  - `reset/StatsReset` — `/pvp reset`: one player, or everyone in two steps (30 s to confirm, per sender, in memory)
  - `Notifier` — all chat that is not a command reply; implemented in `CombatHooks`
  - `storage/StorageManager`, `export/` (`WebhookExporter`, `DossierBuilder`, `DatasetExporter` — `/pvp export-dataset`), `config/ConfigManager`
- `mc/` — bridge to Minecraft: `CombatHooks` (all incoming events + per-tick polling: speed, elytra flight, ground, re-totem), `ItemConverter`, `PvpCommands`, `Chat` (`Msg` → component)
  - `mc/menu/DossierMenus` — `/pvp menu` and the hotkey request: sends `OpenDossierPayload` when the client can receive it, otherwise opens `PvpChestMenu`; `DossierChestLayout` fills the 54 slots
- `network/` — `OpenDossierPayload` (S2C), `RequestDossierPayload` (C2S), `DossierNetwork` (send hooks the loader sets). Both payloads are optional: vanilla clients join without them
- `client/` — **client only**: `PvpDossierScreen` (its arithmetic is in `DossierGeometry`), `DossierClient` (hotkey, payload handler). Referenced only from the loaders' client entrypoints and from the body of the NeoForge client payload handler; `ClientIsolationTest` fails if other code imports it or `net.minecraft.client`
- `mixin/` — mixins shared by both loaders, in the `mixins` list of `pvp_analysis.mixins.json`, so they also apply on clients for the integrated server; they only call `CombatHooks`, and code both sides run must check `instanceof ServerPlayer` first. `Player.attack` (charge is read at HEAD, vanilla resets it before the damage), `ServerPlayer.jumpFromGround` inside `handleMovePlayer` (vanilla also calls it when knockback lifts the player; `TechniqueDetector.isJump` keeps only a rise equal to the jump power), `blockUsingShield`, `BlockItem.place` (cobweb), `ThrownEnderpearl.onHit` (after the real teleport), `HealOrHarmMobEffect` (package-private, via `targets`), `ThrownPotion` and `AreaEffectCloud` (debuff throws), `ServerPlayer.setGameMode`
- `resources/data/pvp_analysis/tags/item/spears.json` — empty `#pvp_analysis:spears` tag for data packs and backports

`fabric/`, `neoforge/` compile the `common` sources into their own jar. Fabric: `main` registers payload types, the C2S receiver and start/stop/tick/commands, `client` the screen and hotkey. NeoForge: `PvpAnalysisNeoForge` (all dists) registers optional payloads and the server hooks; `PvpAnalysisNeoForgeClient` (`Dist.CLIENT`) the hotkey.
`common/src/gametest` — game test scenarios shared by both loaders.

## Important rules

- Config changes live: always `config.get()`, never cache it. A new field in `PvpConfig` is automatically available in `/pvp config`; add limits in `validate()`.
- The config file holds every key, so a changed default does not reach existing servers by itself: raise `ConfigManager.VERSION` and add the old value to `migrate`, which replaces only values still equal to the old default. `configVersion` lives in the file only, not in `PvpConfig`.
- A session closes at the end of the tick: vanilla `crit()` arrives after the killing blow.
- Disconnect cause: the first close reason is kept in `Connection` (`ConnectionMixin`), because vanilla records it after the channel is closed. Classification is `DisconnectReason.fromKey`.
- After a `TIMEOUT` the participant is `DISCONNECTED` and keeps the session open until they return or `combatLogGraceSeconds` runs out.
- Player quit is caught by `PlayerListMixin`, not by loader events: Fabric `DISCONNECT` may arrive on a network thread.
- `core` and profiles are server thread only; `StorageManager` has one write thread and one read thread (a read waits for the writes queued before it, a write never waits for reads); the webhook is async.
- `PlayerProfile.schemaVersion` is 0 in files from before the field; format changes go into `StorageManager.migrate`. `lastDecayAt` is 0 while Elo decay is off, so enabling it is never retroactive.
- `CombatHooks.interacting` / `swinging` are also cleared every tick: a RETURN hook does not run when another mod throws. MixinExtras `@WrapMethod` is not an option, early NeoForge 21.1 ships a version without it.
- Never limit server logic to a dedicated server (`IntegratedServerTest`). The integrated server lives in the client's JVM and a new one starts for every world: static state in `mc/` must be cleared in `serverStopping`. Config and data are in the game folder, shared by all worlds. When the host leaves, vanilla removes them first (`MANUAL`) and then the LAN guests with their connections still open (`KICK`, no penalty), all before `serverStopping`.
- `silentTracking=true`: no messages to players unless they asked (a command or the menu hotkey counts as asking). Spar messages and reports are always sent: both players agreed to it. So is the notice of `/pvp reset <player>`.
- A void fight (`CombatSession.voidReason`) leaves no trace: `PvpAnalysis.onFightEnd` returns before the spar branch and before anything is read or stored. `markVoid` (OP gear) keeps the session open until it ends, so the damage already done cannot decide a new, rated fight; `cancel` (`/kill`, Creative, Spectator) closes it at once, but only while an opponent is left. A merge keeps the reason.
- Gear is checked every tick (`checkGear`) and on every hit for both sides: a killing blow drops the victim's gear before the next tick. Weapon damage is the item's own modifiers and also the live attribute, which keeps the previous item until the next tick after a slot switch. Effects add permanent attribute modifiers just like commands do, so theirs are excluded by id. Instant damage is never an active effect: `HealOrHarmMobEffectMixin` reports it while it hurts (`CombatHooks.harmed`, also cleared every tick).
- `ServerPlayer.kill()` cancels the fight: game tests end one with `fallOutOfWorld` or `finish`.
- A spar is decided once, when the session is created (`CombatSession.sparPair`), and only ever cleared: a third participant (`join` or `merge`) makes the fight rated. Expiry, quitting or `sparEnabled=false` end the agreement, never the kind of a running fight. Agreeing and ending are refused while `CombatSessionManager.isEngaged` is true for either player (stricter than `isInCombat`: until the session is closed). `killOnCombatLog` skips fights that are still a spar.
- A spar fight goes through `FightProcessor.analyzeSpar`, which only reads profiles (`storage.profile`, never `getOrCreate`) and returns before anything reaches storage or the webhook. New side effects of a rated fight belong in `process` / `onFightEnd` after the spar branch; new metrics belong in `describe` / `sample`, which both share.
- A player reset replaces the `PlayerProfile` object and never touches `fights_history.jsonl`: `StorageManager.query` hides fights up to `PlayerProfile.resetAt`, so read history only through it. The player is also removed from the `opponentCooldowns` of everyone else, because Elo checks the loser's map.
- `CombatSessionManager.discard` drops the whole session without `onEnd`, including one the player has already died in; nothing from it may reach a profile.
- `DatasetExporter` writes files meant for sharing. Names are dropped by the key `name`, UUIDs by pattern wherever they are: a new `FightRecord` field that holds a player name in any other way must be removed there too. Settings go in by the allowlist `BALANCE_SETTINGS`, never the whole config (the webhook has a token); a new `PvpConfig` field must be added to it or to the private list in `DatasetExporterTest`. It works on the raw JSON, so fields an old record lacks stay absent, and it reads the whole history on purpose, past `resetAt`. The loader entrypoints pass the versions (`Environment`) to `PvpCommands.register`.
- `StorageManager.resetAll` blocks the server thread until queued reads and writes are done (Windows cannot move an open file), then moves the files and only then clears memory. It runs first in `StatsReset.confirmAll`: when it throws, nothing has changed. Game tests that call `/pvp reset all` need their own batch.
- Data and webhook JSON is snake_case from the `FightRecord` field names; renaming a field breaks history and the bot.
- A metric not measured in a fight is `Double = null` (Gson omits it), not 0. Optional parts of Mechanics and style coefficients enter the average only where measured.
- A golden apple is judged by `Meal` (health, absorption, saturation) from the state before its effects: `completeUsingItem` is hooked at HEAD. Instant health is judged by health alone.
- Mechanics: `styleScore` (0.75 of the stronger of `critScore` / `comboScore`, 0.25 of the weaker), `techniqueScore`, `shieldPlay` (null when no opponent blocked, or without an axe in the kit unless a shield was actually broken). Techniques are always judged from 2 actual mace or spear hits together (`usedSpecialWeapon`, never the hotbar); otherwise they join only when they raise the score. `debuffQuality`, when measured, takes 0.10 of their 0.30. The review never scolds the weaker style while the other is strong (`STRONG_STYLE`); from target tier LT2 it offers it as room to grow.
- `FightSample` stores what was decided at fight time (`weight`, `opponentEdge`, `scoreCeiling`); `SkillCalculator.skill` adds what depends on the window (consistency from 5 fights, the outlier discount). New sample fields need a default that changes nothing for old files.
- The kit (`shieldInKit`, `axeInKit`) is the hotbar plus the offhand: the snapshot at the start and `CombatHooks.trackKit` every tick. Parries are judged only on actual blocks: a shield nobody raised costs nothing. A plain block is worth `PLAIN_BLOCK` (0.6), never 0.
- Re-totem: the spare is looked up at the moment of the pop (`onTotemPop(..., canRetotem)`); one picked up later never counts. In either hand within `retotemWindowTicks` it is timed, later it is ignored, and death within `retotemFailTicks` is a `failedRetotems`. Scoring uses `judgedRetotemTicks` (a failure is 40 ticks); `avgRetotemTicks` stays pure speed.
- Debuffs: `DebuffPotions.isDebuff` (harmful, not Turtle Master) is decided at the throw. `ThrownPotionMixin` reports the burst before the effects, because instant damage may end the fight; `splashDose` mirrors `ThrownPotion.applySplash`. A cloud keeps updating its `DebuffThrow` through `AreaEffectCloudMixin`.
- Resource Efficiency judges consumables only: armour wear belongs to Damage Ratio (`armorWearPointValue` is 0 by default). The comparison with the opponents can only raise it; an opponent who spent nothing changes nothing.
- The crit metric of `DossierView` has a `null` score while strong combos (`STRONG_STYLE`) carry the style and crits are below the target: never paint the weaker style red.
- Text for players is formatted from the exact value, once: `MetricResult.valueText` / `targetText` / `gapText`, never `format(m.value)`, which is already rounded for the JSON and would show 62.47% as 63%.
- `OpponentScaling` reads Skill and valid fights from before the fight, for both sides, and never Elo.
- Armour wear is summed per hit (`ArmorPiece.lost` around `actuallyHurt`), never as a difference over the fight: Mending would hide it. The JSON key stays `armor_wear`.
- The spear is detected in `mc/` (tag or `SpearMatcher`) and reaches core as the `Hit.spear` flag; `WeaponKind` knows nothing about spears. A spear melee hit may have a backport's custom damage type. A raised spear (`Hit.spearRaised`) hits while it is being used, outside `Player.attack`, possibly from the offhand: take it from `getUseItem()`, because `DamageSource.getWeaponItem()` always names the main hand. It is always a Spear Charge, whatever the speed. `Spear Lunge` is the push of the Lunge enchantment: `EntityMixin` sees `Entity.addDeltaMovement`, which vanilla only calls for a player's sprint jump (0.2, filtered by `TechniqueDetector.isLunge`).
- `Wind Burst Chain` depends on `onGrounded`, sent by per-tick polling: unit tests have to call landing explicitly. In game tests `smash()` clears `onGround` and the server sees the ground only 1–2 ticks later — space out hits that must not form a chain.
- The tier is not stored: `PvpTier.of(profile, config)` every time from Skill and `tierThresholds`. A tier's review benchmark is threshold / 1000 on the 0–1 score scale of every `ReviewMetric`; an unmeasured metric (`null` in every fight of the window) is left out of the review. A new review metric means a new `Double` field in `FightSample` + a `ReviewMetric` constant + advice in `PlayerReviewAnalyzer.advice`.
- A shield block before the first damage is kept as an "opener" in `CombatSessionManager` and counted when the fight starts (up to 40 ticks).
- Menus: the payload is only sent when `DossierNetwork.canSend(player)` is true; otherwise the chest menu opens. `PvpChestMenu` ignores every click (take, move, shift, number keys, `F`, drop, drag, double click) except the close button; the server resends the real slots after an ignored click. Payload strings and lists are length-capped in both directions; a new `DossierView` field must be added to the codec and to `OpenDossierPayloadTest`. Texts travel as `Msg` (key, fallback, up to 8 arguments, 4 levels deep, the last one always plain English). A change of the wire format needs a new payload id (`open_dossier_v2`): clients with another mod version then get the chest menu instead of a decoder error.
- Style tags and techniques are snake_case keys in JSON and profiles; players see `Texts.styleTag` / `Texts.technique`. A new one needs an entry in `Texts.STYLE_TAGS` / `TECHNIQUE_NAMES` and both lang files (checked by `TranslationCatalogTest`).
- Never register a non-optional payload or a registry entry: vanilla clients would be refused.
