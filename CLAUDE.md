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
  - `technique/TechniqueDetector`, `cost/CombatCostTracker`, `rating/` (`SkillCalculator`, `SoftEloCalculator`, `StyleCalculator`, `FightProcessor`)
  - `storage/StorageManager`, `export/` (`WebhookExporter`, `DossierBuilder`), `config/ConfigManager`
- `mc/` — міст до Minecraft: `CombatHooks` (усі вхідні події), `ItemConverter`, `PvpCommands`
- `mixin/` — спільні для обох платформ міксини; лише викликають `CombatHooks`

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
