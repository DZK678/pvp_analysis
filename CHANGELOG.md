# Changelog

All notable changes to PvP Analysis are documented here. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project follows
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.0.0] - Unreleased

First public release, for Minecraft 1.21.1 on Fabric and NeoForge. Install it on the server, or in your own game for singleplayer and LAN. Players do not need the mod.

### Added
- Skill Score (0 to 1000) and soft Elo from PvP fights, with rules against farming, combat logging, AFK kills and OP gear.
- 18 tiers from LT6 to HT1, each number with a low, middle and high tier.
- Statistics per kit: Crystal, Mace, Spear, SMP, Axe & Shield and Sword, each with an approximate tier and a confidence level. A fight gets a special weapon's kit only when that weapon did its part, and SMP only with a real set of supplies.
- Dossier menu with a tab for every kit, showing only the metrics and style tags that matter for it: a chest menu on vanilla clients, a custom screen with the mod. A kit not played yet tells what counts for it.
- Coaching review with strengths, weaknesses against the next tier and tips that depend on your tier and kit.
- Training spars with a full report and no effect on ratings.
- Technique detection for maces, spears, elytra, shields, crystals and more.
- Spears of backport mods such as Barched and Vanilla Backport are recognised without any setup, by their id or by the item tag `#minecraft:spears`.
- JSON fight history, player dossiers and an optional webhook.
- Anonymous dataset export (version 5) with latency, swing accuracy and hit distance diagnostics for calibration.
- English, and Ukrainian for players who have the mod.

[Unreleased]: https://github.com/DZK678/pvp_analysis/compare/v1.0.0...HEAD
[1.0.0]: https://github.com/DZK678/pvp_analysis/releases/tag/v1.0.0
