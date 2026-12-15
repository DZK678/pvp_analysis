# PvP Analysis

Серверний мод для **Minecraft 1.21.1** (NeoForge і Fabric), який непомітно аналізує PvP: оцінює скіл, веде м'яке Ело, розпізнає техніки, рахує втрати й віддає дані зовнішньому ШІ-боту. Клієнтам нічого встановлювати не треба.

## Встановлення

Потрібна Java 21. Покладіть jar у `mods/` виділеного сервера:
- Fabric: `fabric/build/libs/pvp_analysis-fabric-1.21.1-1.0.0.jar` + Fabric API
- NeoForge 21.1.x: `neoforge/build/libs/pvp_analysis-neoforge-1.21.1-1.0.0.jar`

Збірка: `./gradlew build`.

## Команди

| Команда | Доступ | Дія |
|---|---|---|
| `/pvp stats [гравець]` | себе — усі, інших — OP | Skill, Ело, стиль, середні метрики |
| `/pvp top [skill\|elo]` | усі | Топ (від 5 валідних боїв) |
| `/pvp last [гравець]` | себе — усі, інших — OP | Розбір останнього бою |
| `/pvp losses [гравець] [24h\|7d\|30d]` | себе — усі, інших — OP | Витрати й втрачений лут |
| `/pvp dossier <гравець> [7d\|30d]` | OP | JSON-досьє у файл і на вебхук |
| `/pvp config [ключ] [значення]` | OP | Перегляд і зміна конфігу без перезапуску |

Доступ змінюють `commandPermissionLevel` (0) і `viewOthersPermissionLevel` (2).

## Конфіг

`config/pvp_analysis.json`. Вкладені ключі пишуться через крапку; ключі з `:` — у лапках:

```
/pvp config combatTimeoutSeconds 40
/pvp config skillWeights.mechanics 0.4
/pvp config "itemValues.minecraft:mace" 800
```

| Ключ | Типово | Опис |
|---|---|---|
| `silentTracking` | `true` | Жодних повідомлень гравцям |
| `combatTimeoutSeconds` | `25` | Combat tag; зміна діє й на активні бої |
| `killOnCombatLog` | `false` | Чи вбивати гравця за комбат-лог |
| `combatLogMinDamage` | `8.0` | Шкода (завдана + отримана), від якої вихід — комбат-лог; обмін ударами рахується завжди |
| `combatLogGraceSeconds` | `45` | Скільки чекати на повернення після обриву зв'язку |
| `ignoreTimeoutCombatLog` | `false` | `true` — обриви лише записуються, без штрафу |
| `repeatOpponentCooldownMinutes` | `15` | Анти-фарм на одного суперника |
| `skillWindow` / `minFightsForTop` | `25` / `5` | Вікно Skill і поріг для топу |
| `eloKWin` / `eloKLoss` / `maxEloLoss` | `24` / `12` / `15` | М'яке Ело |
| `gearPenaltyEnabled`, `eloDecayEnabled` | `false` | Опційні механіки |
| `webhook.enabled` / `.url` / `.token` | `false` / — / — | Експорт |

## Як рахується

- **Валідний бій:** не менше 3 с і взаємна шкода від 4 HP, або одностороння від 14 HP / збитий тотем / вбивство не-AFK цілі. Burst булавою, кристалом чи якорем не потребує 3 с.
- **Без смерті** бій завершується нічиєю: Skill оновлюється, Ело — ні.
- **Вихід під час бою** — поразка за Ело, якщо гравець не AFK, бій досяг `combatLogMinDamage` або був взаємним, і хтось із суперників ще на місці. Skill того, хто вийшов, не змінюється, доки `killOnCombatLog=false`.
- **Групові бої:** Ело за перемогу ділиться за часткою шкоди по переможеному.
- **Повторний суперник** на кулдауні: Ело не змінюється, вага бою для Skill — 0.25.

### Причини виходу

| `disconnect_reason` | Коли | Наслідок |
|---|---|---|
| `MANUAL` | Клієнт сам закрив з'єднання | Комбат-лог одразу |
| `TIMEOUT` | Read timeout, `Connection reset`, повторний вхід поверх завислої сесії | Комбат-лог, якщо не повернувся за `combatLogGraceSeconds` |
| `KICK` | Будь-яке відключення сервером: `/kick`, бан, AFK, спам | Без штрафу |
| `SERVER_SHUTDOWN` | Зупинка сервера | Без штрафу |

`disconnect_status`: `combat_log`, `timeout_recovered` (повернувся вчасно) або `not_penalized`. Обидва поля є в учасника бою і лише тоді, коли він відключався. Поки триває очікування, бій не закрито, тож запис і вебхук з'являються після його завершення. Зупинка сервера скасовує очікування.

За проксі (Velocity, BungeeCord) обрив між гравцем і проксі може виглядати для сервера як `MANUAL`.

## Дані

Тека `pvp_analysis/` у корені сервера:
- `players/<uuid>.json` — профілі
- `fights_history.jsonl` — один рядок на завершений бій (і невалідні, з `"valid": false`)
- `dossiers/<uuid>_<N>d.json` — досьє

## Вебхук

`POST` з `Content-Type: application/json` і, якщо задано токен, `Authorization: Bearer <token>`. До трьох спроб при збої мережі, 429 чи 5xx.

```json
{"event": "fight_finished", "schema_version": 1, "sent_at": 0, "fight": {"participants": []}}
{"event": "player_dossier", "schema_version": 1, "sent_at": 0, "dossier": {}}
```

`fight` має той самий формат, що й рядок `fights_history.jsonl`. Токен зберігається в конфігу відкритим текстом, тож обмежте доступ до файлу.

## Ліцензія

MIT
