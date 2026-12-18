# PvP Analysis

Server-side only мод для Minecraft 1.21.1 (Java 21, NeoForge + Fabric): PvP-сесії, Skill Score, м'яке Ело, техніки, втрати, експорт для ШІ.

## Команди

- `./gradlew build` — збірка обох jar + unit-тести (`fabric/build/libs`, `neoforge/build/libs`)
- `./gradlew :common:test` — лише unit-тести (секунди)
- `./gradlew :fabric:runGameTest` / `:neoforge:runGameTest` — справжні бої на сервері; **запускати після змін у `mc/` чи `mixin/`**, `build` їх не запускає
- `./gradlew :fabric:remapGametestJar` — ігрові тести для перевірки production-jar (потрібен ще модуль `fabric-gametest-api-v1`)

## Архітектура

`common/src/main/java/dev/pvpanalysis/`
- `core/` — уся логіка, **без імпортів Minecraft**. `PvpAnalysis` з'єднує компоненти.
  - `combat/` `CombatSessionManager` → `CombatSession` → `FightValidator`
  - `model/Hit` — один удар (заряд атаки, спис, дистанція, швидкість зближення); усі події з `mc/` приходять у `CombatSessionManager`
  - `technique/TechniqueDetector` (історія по гравцю поза сесіями), `technique/SpearMatcher` (glob-шаблони `spearItemPatterns`)
  - `cost/CombatCostTracker`, `rating/` (`SkillCalculator`, `SoftEloCalculator`, `StyleCalculator`, `FightProcessor`, `PvpTier`)
  - `review/PlayerReviewAnalyzer` → `PlayerReview` (тір, сильні/слабкі сторони, поради); `ReviewMetric` — метрики розбору
  - `storage/StorageManager`, `export/` (`WebhookExporter`, `DossierBuilder`), `config/ConfigManager`
- `mc/` — міст до Minecraft: `CombatHooks` (усі вхідні події + щотікове опитування: швидкість, політ на елітрах, земля, ретотем), `ItemConverter`, `PvpCommands`
- `mixin/` — спільні для обох платформ міксини; лише викликають `CombatHooks`. `Player.attack` (заряд — на HEAD, бо ваніла скидає його до шкоди), `Player.jumpFromGround` (сервер викликає з пакета руху), `blockUsingShield`, `BlockItem.place` (павутина), `ThrownEnderpearl.onHit` (після реального телепорту), `HealOrHarmMobEffect` (package-private, через `targets`)
- `resources/data/pvp_analysis/tags/item/spears.json` — порожній тег `#pvp_analysis:spears` для датапаків і бекпортів

`fabric/`, `neoforge/` компілюють вихідники `common` у свій jar і реєструють лише старт/стоп/тік/команди.
`common/src/gametest` — сценарії ігрових тестів, спільні для платформ.

## Важливі правила

- Конфіг міняється на льоту: завжди `config.get()`, не кешувати. Нове поле в `PvpConfig` автоматично доступне в `/pvp config`; обмеження додавати у `validate()`.
- Сесія закривається в кінці тіка: ванільний `crit()` приходить уже після смертельного удару.
- Причина виходу: перша причина закриття зберігається в `Connection` (`ConnectionMixin`), бо ванільна записується вже після закриття каналу. Класифікація — `DisconnectReason.fromKey`.
- Після `TIMEOUT` учасник має статус `DISCONNECTED` і тримає сесію відкритою до повернення або кінця `combatLogGraceSeconds`.
- Вихід гравця ловить `PlayerListMixin`, а не події платформи: Fabric `DISCONNECT` може прийти з мережевого потоку.
- `core` і профілі — лише потік сервера; диск — один IO-потік у `StorageManager`; вебхук асинхронний.
- `silentTracking=true`: жодних повідомлень гравцям без запиту.
- JSON даних і вебхука — snake_case з імен полів `FightRecord`; перейменування поля ламає історію та бота.
- Метрика, яку в бою не виміряно, — `Double = null` (Gson її не пише), а не 0. Опційні частини Mechanics і коефіцієнти стилю входять у середнє лише там, де виміряні; бій без нових даних має давати той самий Skill, що й до них.
- Спис визначається в `mc/` (тег або `SpearMatcher`) і приходить у core прапорцем `Hit.spear`; `WeaponKind` списа не знає. Мілі-удар списом може мати нестандартний тип шкоди бекпорта.
- `Wind Burst Chain` залежить від `onGrounded`, який шле щотікове опитування: у unit-тестах приземлення треба викликати явно. В ігрових тестах `smash()` скидає `onGround`, і сервер бачить землю лише через 1–2 тіки — розносьте удари, які не мають бути серією.
- Тір не зберігається: `PvpTier.of(profile, config)` щоразу з Skill і `tierThresholds`. Еталон тіру для розбору — поріг / 1000 на шкалі оцінки 0–1 кожної `ReviewMetric`; невиміряна метрика (`null` у всіх боях вікна) у розбір не потрапляє. Нова метрика розбору — нове поле `Double` у `FightSample` + елемент `ReviewMetric` + порада в `PlayerReviewAnalyzer.advice`.
- Блок щитом до першої шкоди зберігається як «opener» у `CombatSessionManager` і зараховується, коли бій почнеться (до 40 тіків).
