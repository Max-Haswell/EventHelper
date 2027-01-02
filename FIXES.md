# Исправления по итогам анализа

Ветка: `arena/56693438-eventhelper` · База: `f8644a4` (1.7.10-1.13.1) · Версия: **v11** (тег `v11`)

> Второй проход аудита — [`AUDIT-v2.md`](AUDIT-v2.md): 15 дефектов (4 P0 / 8 P1 / 3 P2),
> коммит `a9f429a`, релиз `v2`. Третий проход — [`AUDIT-v3.md`](AUDIT-v3.md): 6 дефектов
> (2 P0 / 2 P1 / 2 P2), коммит `3afd7e2`, релиз `v3`. Четвёртый проход — [`AUDIT-v4.md`](AUDIT-v4.md):
> 5 дефектов (2 P1 / 2 P2 / 1 P3), коммит `d544ed7`, релиз `v4`. Пятый проход —
> [`AUDIT-v5.md`](AUDIT-v5.md): 5 дефектов (2 P1 / 2 P2 / 1 P3), коммит `7a4b607`, релиз `v5`.
> Шестой проход — [`AUDIT-v6.md`](AUDIT-v6.md): 6 дефектов (2 P1 / 3 P2 / 1 P3), коммит `f8c30dd`,
> релиз `v6`. Седьмой проход — [`AUDIT-v7.md`](AUDIT-v7.md): 6 дефектов (2 P2 / 4 P3), коммит
> `eb16f90`, релиз `v7`. Восьмой проход — [`AUDIT-v8.md`](AUDIT-v8.md): 4 дефекта (1 P1 / 2 P2 /
> 1 P3), коммит `88c6409`, релиз `v8`. Девятый проход — [`AUDIT-v9.md`](AUDIT-v9.md): 4 дефекта
> в процессе выпуска (1 P1 / 1 P2 / 2 P3), коммит `20df19b`, релиз `v9`. Десятый проход —
> [`AUDIT-v10.md`](AUDIT-v10.md): 11 дефектов (2 P1 / 6 P2 / 3 P3) в коде мода, коммит
> `bcad6be`, релиз `v10`. Одиннадцатый проход —
> [`AUDIT-v11.md`](AUDIT-v11.md): 6 дефектов (3 P2 / 3 P3), коммит `c19c9c2` (доводка `79c28f4`), релиз `v11`.

`v1`: 16 файлов, +487/−103 · `v2`: 13 файлов, +301/−38 (`a9f429a`) · `v3`: 8 файлов (`3afd7e2`) · `v4`: 5 файлов (`d544ed7`) · `v5`: 6 файлов (`7a4b607`) · `v6`: 7 файлов (`f8c30dd`) · `v7`: 5 файлов (`eb16f90`) · `v8`: 6 файлов (`88c6409`) · `v9`: workflow и документы (`20df19b`) ·
`v10`: 10 файлов (`bcad6be`, доводка `501d55c`) ·
`v11`: 7 файлов (`c19c9c2`, доводка `79c28f4`).
Все правки закоммичены и собраны CI.

> **Проверка:** компиляция подтверждена автоматической сборкой GitHub Actions
> (`./gradlew setupCIWorkspace build` на JDK 8 + ForgeGradle 1.2), артефакты опубликованы в релизе
> [`v1`](https://github.com/Max-Haswell/EventHelper/releases/tag/v1): `EventHelper-v1.jar`,
> `EventHelper-v1-dev.jar`, `EventHelper-v1-sources.jar`. Дополнительно все 51 файл проверены
> синтаксическим парсером, а используемые API (Bukkit 1.7.10, FML 1.7.10, Forge 1.7.10, WG 6.1, GPP 13.3)
> сверены с исходниками из `lib/` и репозитория Forge.
>
> Осталось: поведенческий тест на живом Cauldron-сервере по чек-листу в конце файла (§5).

---

## 1. Критичные дефекты (P0)

| # | Что было | Что сделано | Файлы |
|---|---|---|---|
| P0-1 | UID предмета писался как `int`, читался как `String` → проверка «тот же предмет» всегда `true` | UID пишется как `UUID`-строка (`setString`), читается с учётом типа тега (строка — новый формат, `int` — совместимость со старыми мирами), `Random` заменён на `UUID.randomUUID()` | `util/ItemInventoryValidator.java` |
| P0-2 | При переопределении `doExplosionA` терялся хук `ForgeEventFactory.onExplosionDetonate` (⇒ моды не получали `ExplosionEvent.Detonate`); `BlockBreakEvent` вызывался для воздуха — до ~10⁵ событий на взрыв | Хук вызывается в той же точке, что и в ванильном/Forge-коде (после сбора сущностей, до нанесения урона); событие разрушения запрашивается только для не-воздуха, воздушные позиции остаются в `affectedBlockPositions` (частицы/пакеты не меняются) | `util/ExplosionByPlayer.java` |
| P0-3 | Провал инъекции WG/GPP молча отключал защиту (`isInPrivate` → `false`) | Добавлены состояния `initialized`/`failed`. Если плагин загружен, но инъекция не удалась → `failed`: `isInPrivate` = `true`, `isPrivateMember/Owner` = `false` (fail-closed) + `ERROR` в лог. Если проверки регионов отключены в конфиге (`pluginHooking=false`) — поведение прежнее | `inject/InjectionManager.java` |
| P0-4 | «Приватность» комбинировалась по OR, права — по AND ⇒ при WG + GPP `isPrivateOwner` почти всегда `false`; член клейма GPP не считался членом | Логика: спрашиваем только те плагины, которые считают место приватным, и уже среди них требуем права. Для GPP `isPrivateMember` реализован через `Claim.canBuild(player)` (владелец, доверенные, публичные права, подзоны, `ignoreClaims`) | `inject/InjectionManager.java`, `inject/gpp/GPPInjection.java` |
| P0-5 | WG проверял регионы в мире игрока, а не в мире координат (обход для фейков из другого мира) | Мир передаётся явно во все методы `PluginInjection`; добавлены overload'ы `EventUtils.isPrivateMember/isPrivateOwner(World, player, x, y, z)` | `inject/PluginInjection.java`, `inject/wg/WGInjection.java`, `util/EventUtils.java` |
| P0-6 | `callEvent` использовал снапшот листенеров, снятый один раз при старте: не видел динамическую регистрацию, звал обработчики выключенных плагинов, не проверял `isEnabled()`, гонял событие через все хендлеры | Диспетчеризация по `event.getHandlers().getRegisteredListeners()` (порядок приоритетов, актуальный состав, только нужное событие) + фильтр по плагинам из конфига + `plugin.isEnabled()` | `EventHelper.java` |
| P0-7 | Телепорт-события шли через `PluginManager` (все плагины), остальные — через самодельный мост | Все события идут через `EventHelper.callEvent`; `plugins` в конфиге теперь действует единообразно | `util/EventUtils.java` |
| P0-8 | `@SideOnly(Side.SERVER)` на `@Mod`-классе | **Исправлено в `v2`** — аннотация и импорты `Side`/`SideOnly` удалены (коммит `a9f429a`, §4) | — |
| P0-9 | `ConfigFloat.min()` = `Float.MIN_VALUE` (наименьшее **положительное** число) | `-Float.MAX_VALUE` | `config/ConfigFloat.java` |
| P0-10 | `CooldownManager(TimeUnit)` терял доли секунды: 500 мс → 0 → кулдаун отключался | `timeUnit.toMillis(cooldown) / 50` с минимумом в 1 тик | `util/CooldownManager.java` |
| P0-11 | Ошибка в статическом блоке `ConvertUtils` навсегда ломала класс (`NoClassDefFoundError`); `craftPackage` мог «защёлкнуться» до чтения конфига | Ленивая инициализация с понятным `IllegalStateException` (причина в сообщении), повторная инициализация при смене `craftPackage`, `craftPackage` читается уже в `FMLPreInitializationEvent` | `util/ConvertUtils.java`, `EventHelper.java` |
| P0-12 | `writeToNBT` не удалял старые ключи владельца → «залипание» прав после сброса профиля | Ключи (включая legacy `ownerName`/`ownerUUID`) удаляются при пустом профиле | `fake/FakePlayerContainer.java` |
| P0-13 | `Bukkit.getWorld(worldInfo.getWorldName())` мог вернуть `null` → NPE → тотальная блокировка действий в мире, без внятной причины | `toBukkitWorld` возвращает `null` осознанно и пишет `ERROR` один раз на мир; все потребители (`cantFromTo`, телепорты, `isInPrivate*`) трактуют `null` как fail-closed без стектрейсов | `util/ConvertUtils.java`, `util/EventUtils.java` |

## 2. Существенные (P1), вошедшие в этот набор

| # | Что сделано | Файлы |
|---|---|---|
| P1-1 | Взрыв приходит плагинам как `EntityDamageByEntityEvent(..., ENTITY_EXPLOSION, реальный урон)`; добавлен overload `cantDamage(attacker, victim, cause, damage)`, старый 2-аргументный сохранён | `util/EventUtils.java`, `util/ExplosionByPlayer.java` |
| P1-2 | `ItemBlockList` не «залипает» пустым, если список запросили до готовности реестров: загрузка откладывается до `LoaderState.AVAILABLE` (+ однократный warn) | `config/ItemBlockList.java` |
| P1-3 | Опечатка в мете (`minecraft:wool@1б`) теперь логируется `WARN`, а не расширяет правило молча | `config/ItemBlockList.java` |
| P1-4 | Вместо обфусцированного `ItemBlock.field_150939_a` — `Block.getBlockFromItem(item)` | `config/ItemBlockList.java` |
| P1-5 | Конфиги кэшируются (`Map<String, Configuration>`); при reload создаётся новый экземпляр вместо второго «живого» на тот же файл | `config/ConfigUtils.java` |
| P1-6 | `/reloadallconfigs` теперь перечитывает и ядро EventHelper (`craftPackage`/`explosions`/`debug`) | `EventHelper.java`, `command/CommandReloadAllConfigs.java` |
| P1-7 | Ошибки перечитывания конфигов логируются, а не глотаются | `config/ConfigUtils.java` |
| P1-9 | `InjectionManager.init()` идемпотентен (список очищается) — без дублирования проверок | `inject/InjectionManager.java` |
| P1-10 | `InjectionUtils`: вместо `printStackTrace` — логгер, проверка на отсутствующий ресурс (был возможен NPE) | `util/InjectionUtils.java` |
| P1-11 | Добавлен `CooldownManager.unregister()` (шина FML держит сильную ссылку) | `util/CooldownManager.java` |
| P1-16 | Проверено: `CommandBase.getRequiredPermissionLevel()` в 1.7.10 уже возвращает `4`, команда и так OP-only — правки не требуются | — |
| P2 | Ограничение частоты одинаковых ошибок (раз в 5 с + счётчик подавленных) — убирает лог-флуд из горячих путей | `EventHelper.java` |
| P2 | Убраны опечатки в публичных сообщениях (`Annotaion`, `eventConstuctor`) | `config/ConfigUtils.java`, `util/EventUtils.java` |

## 3. Изменения поведения (важно для потребителей библиотеки)

1. **`EventHelper.listeners` удалено** — публичное поле больше не нужно (диспетчеризация идёт по самому событию). Если внешний мод читал это поле — это breaking change.
2. **`PluginInjection`**: во все три метода добавлен первый параметр `World`. Реализации `$Inj` обновлены; сторонние реализации интерфейса нужно поправить.
3. **`EventUtils.isPrivateMember/isPrivateOwner` при ошибке возвращают `false`** (раньше `true`). Это осознанный переход к fail-closed: ошибка проверки прав не должна выдавать разрешение.
4. **Телепорт-события** теперь уходят только плагинам из `plugins` (как и остальные события), а не всем подряд.
5. **`isPrivateMember/isPrivateOwner`** в незащищённой зоне возвращают `true` (разрешение), в защищённой — требуют прав **у тех плагинов, которые эту зону считают приватной**.
6. **Взрывы**: плагины получают `ENTITY_EXPLOSION` с реальным уроном вместо `ENTITY_ATTACK` с `0`; `BlockBreakEvent` больше не приходит на воздух.
7. **Конфиг ядра** читается на `FMLPreInitializationEvent` (файл `Events/EventHelper.cfg` создаётся раньше).
8. **Ошибки логируются с троттлингом** — при `debug=true` стектрейс на каждое повторение больше не пишется.

## 4. Что сознательно не менялось

| Пункт | Причина |
|---|---|
| P0-8 (`@SideOnly(Side.SERVER)` на `@Mod`) | **Закрыто в `v2`**: аннотация снята, серверная логика и так не вызывается на клиенте. Осталось подтвердить загрузку мода на клиенте при живом тесте |
| Кэш проверок регионов в `ExplosionByPlayer` | Требует согласованного API кэша на уровне `InjectionManager`; сейчас снят основной источник лишних вызовов (события на воздух). Остаток — реальные разрушаемые блоки |
| P1-8 (имя конфига по имени пакета) | Смена схемы переименует конфиг-файлы у модов-потребителей — нужен отдельный мажорный релиз с миграцией |
| P1-12/P1-13 (алиасинг фейков, публичное `profile`) | Требует ревизии модели состояния `FakePlayerContainer`, затрагивает всех потребителей |
| P1-14/P1-15 (`SecurityManager` в `NexusUtils`, валидация UUID) | Для 1.7.10/Java 8 работает; замена — отдельная задача |
| P1-17 (раздельные флаги `explosions`) | Меняет смысл конфига — лучше решать вместе с релизом |
| P1-18 (`loadbalancer.api` внутри jar) | Организационное изменение (отдельный артефакт) |
| P2 (дедупликация аннотаций, тесты, CI, `.gitignore`) | Техдолг; см. план в `ANALYSIS.md` §8 |

## 5. Чек-лист приёмки (на живом сервере)

1. **Старт:** в логе нет `Failed to hook into ...`; при `pluginHooking=true` и установленных WG/GPP регионы проверяются (сломать блок в чужом регионе → запрет).
2. **P0-1:** взять два одинаковых предмета с NBT (например, переименованных) — валидатор `ItemInventoryValidator` должен считать их **разными**; предмет из старого мира (UID как `int`) — узнаётся как тот же.
3. **P0-2:** взрыв от мода (TNT-подобный) с установленным модом-защитником, слушающим `ExplosionEvent.Detonate`; проверить, что событие приходит и TPS не проседает (сравнить `/forge tps` до/после).
4. **P0-3:** временно сломать инъекцию (неверный `craftPackage` в `Events/EventHelper.cfg`) → в логе `ERROR`, действия в регионах **запрещены** (fail-closed), а не разрешены.
5. **P0-4/P0-5:** игрок-«доверенный» в клейме GPP должен проходить `isPrivateMember`; владелец региона WG в другом мире — не получать ложный отказ.
6. **P0-6:** плагин, зарегистрировавший листенер после старта (например, после `reload`), получает события; выключенный плагин — нет.
7. **P0-12:** тайл с фейковым владельцем → сбросить владельца → перезайти/перезагрузить чанк: владелец не возвращается.
8. **P0-9/P0-10:** float-конфиг с отрицательным значением читается как есть; кулдаун `500 ms` реально ограничивает частоту.
9. **P1-6:** `/reloadallconfigs` под OP — меняет `debug` в `Events/EventHelper.cfg` и сообщает об этом.
