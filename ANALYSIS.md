# EventHelper 1.7.10-1.13.1 — технический анализ

Дата: 2026-12-31 · Ветка: `arena/56693438-eventhelper` · База: `f8644a4` (Release 1.7.10-1.13.1, 05.11.2020)

Объём: 51 Java-файл, ~3050 строк, GPL-3.0, сборка ForgeGradle 1.2 / Gradle 2.0 / Java 8.

> Статус исправлений по этому отчёту — в файле [FIXES.md](FIXES.md) (версия 1.7.10-1.14.0).

---

## 1. Что это и в каком состоянии

`EventHelper` — серверная библиотека/мод для **Minecraft 1.7.10 (Forge + Cauldron/KCauldron)**, которая даёт другим модам Bukkit-совместимый слой: возможность «стрелять» Bukkit-событиями (`BlockBreakEvent`, `PlayerInteractEvent`, `EntityDamageByEntityEvent`, `BlockFromToEvent`, `*TeleportEvent`) из NMS-кода, выполнять «взрывы от имени игрока», проверять приватность территории через WorldGuard / GriefPreventionPlus, подставлять «фейковых игроков» и читать аннотированные конфиги.

Фактически это **мост между миром Forge-модов и миром Bukkit-плагинов**. Ниша узкая (только Cauldron-серверы), но именно на ней держатся многие «gamerforea»-моды.

| Аспект | Оценка |
|---|---|
| Архитектура / читаемость | Хорошая: маленькие классы, единый стиль, осмысленные имена |
| Функциональная корректность | **Есть критичные дефекты**, включая подтверждённый обход валидации предметов и потерю Forge-события взрыва |
| Отказоустойчивость | В `EventUtils` — политика «fail-closed», в слое инъекций — **«fail-open»**; противоречиво и опасно |
| Производительность | Есть горячие точки (диспетчеризация событий, взрывы), способные ронять TPS |
| Тесты / CI / документация | Отсутствуют полностью |
| Воспроизводимость сборки | Низкая (HTTP-репозиторий Forge, snapshot-плагин, Gradle 2.0) |

---

## 2. Карта модулей

```
com.gamerforea.eventhelper
├── EventHelper            — @Mod-точка входа, реестр листенеров, ручная диспетчеризация событий, логгер
├── command/               — /reloadallconfigs
├── config/                — собственный «аннотационный» конфиг-фреймворк поверх Forge Configuration
│   ├── Config*            — 8 почти идентичных аннотаций (@ConfigBoolean, @ConfigFloat, …)
│   ├── ClassSet, ItemBlockList — типизированные значения для конфигов
│   └── ConfigUtils        — чтение/перечитывание, миграция переименованных ключей
├── inject/                — мост к плагинам защиты через «инъекцию класса» в classloader плагина
│   ├── InjectionManager   — OR для isInPrivate, AND для isPrivateMember/isPrivateOwner
│   ├── wg/WGInjection     — WorldGuard 6.1
│   └── gpp/GPPInjection   — GriefPreventionPlus 13.3
├── fake/                  — FakePlayerContainer{Entity,TileEntity,World}: «кто» выполняет действие
├── nexus/                 — ModNexus-аннотация + фабрика профилей (детерминированные UUID фейков)
├── util/                  — EventUtils (главный API), ExplosionByPlayer, FastUtils, ConvertUtils,
│                            CraftUtils/ReflectionUtils/InjectionUtils, CooldownManager(+Player/World),
│                            ItemInventoryValidator (анти-дюп валидация предметов)
└── loadbalancer/api       — вкомпилированная копия чужого API (ILoadBalancerAPI + dummy-реализация)
```

Публичный контракт для сторонних модов (ломать нельзя): `EventUtils`, `ExplosionByPlayer`, `FakePlayerContainer`/`ModNexusFactory`, `FastUtils`, `config.*`, `loadbalancer.api.*`.

---

## 3. Что сделано хорошо

1. **Инъекция класса в classloader плагина** (`InjectionUtils.injectClass`) — обход изоляции WorldGuard/GPP без `compileOnly`-конфликтов и без `NoClassDefFoundError` при отсутствии плагина. Идея верная.
2. **Политика fail-closed** в `EventUtils` (`catch → return true` = «нельзя»): при поломке моста лучше запретить действие, чем дать гриф.
3. **`ItemBlockList` / `ClassSet`** — приятные типизированные конфиг-значения с ленивой загрузкой и разбором `modid:block@meta`.
4. **Миграция ключей конфига** (`oldName`/`oldCategory` + `tryMoveProperty`) — редкость для модов 1.7.10.
5. **`FakePlayerContainer` с `WeakReference` на реального игрока** — «фейк наследует права игрока», но не удерживает его в памяти.
6. **`NexusUtils`** — детерминированные UUID фейков (md5/sha1 от имени) вместо случайных: воспроизводимо между рестартами.
7. **LoadBalancer API** с `ServiceLoader` + dummy-fallback — сервер не падает, если реализации нет.
8. Всё общение с CraftBukkit — через рефлексию, без жёсткой привязки к CraftBukkit-jar на этапе компиляции.

---

## 4. Дефекты и риски

### 4.1 Критичные (P0)

#### P0-1. Обход валидации предметов: `int` пишется, `String` читается
`util/ItemInventoryValidator.java:80` и `:170-171`

```java
nbt.setInteger(nbtKeyId, RANDOM.nextInt());                              // пишем INT
...
String baseUID       = base.getTagCompound().getString(this.nbtIdKey);   // читаем STRING
String comparisonUID = comparison.getTagCompound().getString(this.nbtIdKey);
return baseUID != null && baseUID.equals(comparisonUID);
```

`NBTTagCompound.getString()` в 1.7.10 проверяет тип тега и возвращает `""`, если тег не строковый. Итог: **оба UID всегда `""`, сравнение всегда `true`** → проверка вырождается в «тот же `Item` и есть NBT». Любой предмет с NBT (переименованный, зачарованный) считается «тем же самым» — анти-дюп/анти-подмена не работают вовсе.

Дополнительно: `java.util.Random` предсказуем и не гарантирует уникальность; значения могут быть отрицательными.

**Исправление:** писать и читать один тип (`setString(..., UUID.randomUUID().toString())`), плюс тест «две разные копии одного предмета не равны».

#### P0-2. Взрывы: потеря Forge `ExplosionEvent.Detonate` + тысячи событий на один взрыв
`util/ExplosionByPlayer.java:69-120` (переопределённый `doExplosionA`), `:123-170` (`getPositions`), `:160`

Проверено по патчу Forge 1.7.10 (`patches/minecraft/net/minecraft/world/Explosion.java.patch`): хук
`ForgeEventFactory.onExplosionDetonate(this.world, this, entities, size)` вызывается **внутри `Explosion.doExplosionA`**. Подкласс переопределяет метод целиком и хук не вызывает → `ExplosionEvent.Detonate` для «взрывов от игрока» **не срабатывает никогда**. Моды-защитники (и часть анти-грифер-плагинов через мост) теряют событие. При этом `onExplosionStart` в `newExplosion` вызывается — асимметрия.

Второе: `getPositions()` вызывает `EventUtils.cantBreak` для **каждой** точки луча, включая те, где блок — воздух (проверка `Material.air` отсутствует). Для взрыва силой 4–10 это порядка 10⁴–10⁵ вызовов `BlockBreakEvent` + запросов регионов WorldGuard за один тик. Даже при пустом списке листенеров это гарантированный лаг-спайк; с WorldGuard/GPP — секундные фризы и каскад лагов.

**Исправление:** вызывать `ForgeEventFactory.onExplosionDetonate(...)` в начале `doExplosionA`; пропускать воздух (`block.getMaterial() != Material.air`) до вызова события; кэшировать результат проверки региона на чанк/секцию либо ограничиться одним событием на взрыв + фильтрацией `affectedBlockPositions` после `doExplosionB`.

#### P0-3. Fail-open при неудачной инъекции: защита молча отключается
`inject/InjectionManager.java:20-31`, `util/InjectionUtils.java:18-36`

`InjectionManager.init()` складывает инъекции в статический список; при любой ошибке (`ClassLoader.defineClass` заблокирован/изолирован, неверный `craftPackage`, плагин загрузился позже, `NoClassDefFoundError` для `PluginInjection` в закрытом classloader) `getInjection()` возвращает `null`, исключение просто печатается в stderr, список остаётся пустым. Тогда `isInPrivate(...)` **всегда `false`**, `isPrivateMember/Owner` — **всегда `true`**: любой мод, спрашивающий «можно ли ломать здесь», получит «можно».

То есть в самом чувствительном месте системы (защита регионов) библиотека ведёт себя ровно противоположно декларируемой политике fail-closed.

**Исправление:** ввести состояние «инъекции не инициализированы/сломаны» (`initialized`, `failed`) и в этом состоянии возвращать «в приватной зоне / нельзя» либо, как минимум, громкий `ERROR` + предупреждение в чат оператору при старте.

#### P0-4. Логика `InjectionManager`: OR для «приватности», AND для «прав» — ложные `false`
`inject/InjectionManager.java:33-55`, `inject/gpp/GPPInjection.java:44-51`

* `isInPrivate` = **любой** плагин сказал «приватно» (OR);
* `isPrivateMember` / `isPrivateOwner` = **все** плагины согласны (AND).

Проверено по исходникам (worldguard-6.1-sources, GlobalProtectedRegion):

* WorldGuard: глобального региона в `getApplicableRegions` **нет** (`GlobalProtectedRegion.contains()` → `false`), а на пустом множестве `RegionResultSet.isOwnerOfAll()/isMemberOfAll()` возвращают **`true`** → в незащищённой зоне WG отвечает «владелец»;
* GPP: `claim != null && owner` → в незащищённой зоне **`false`**.

Результат при одновременно подключённых WG и GPP: `isPrivateOwner`/`isPrivateMember` возвращают `false` почти всегда — в том числе в зоне, где игрок реально владелец по WorldGuard и одновременно владелец клейма. Логика смешивания несогласована: нужно «спрашивать только у тех плагинов, которые сказали, что здесь приватно».

Отдельно: `GPPInjection.isPrivateMember` — просто алиас `isPrivateOwner`. У GPP есть полноценная модель прав (`Claim.canBuild/canBreak/canEdit/hasExplicitPermission/getPermissionMapPlayers`, проверено по `Claim.java`), но доверенные игроки (builders/managers) не распознаются вовсе → ложное «нельзя» или, если мод-потребитель инвертирует проверку, ложное «можно».

**Исправление:** `isInPrivate` вернул `true` → фильтруем список до этих плагинов и применяем к ним OR/AND согласованно; для GPP использовать `claim.canBuild(player, material)`/`canBreak(...)`.

#### P0-5. Проверка регионов WG выполняется не в том мире
`inject/wg/WGInjection.java:43-53`

```java
wg.getRegionManager(player.getWorld())...   // мир игрока, а не целевые координаты
```

`isInPrivate(world, x, y, z)` принимает мир явно, а `isPrivateMember/isPrivateOwner` — берут его у игрока. Для фейкового игрока из другого измерения (`FakePlayerContainer`, `ExplosionByPlayer`) региональные права проверяются в **чужом** менеджере регионов: при одинаковых ID регионов возможен обход защиты, при разных — ложный отказ.

**Исправление:** передавать мир в `PluginInjection` для всех трёх методов (изменить интерфейс) либо `EventUtils.isPrivateMember(...)` должен пересоздавать фейка в нужном мире.

#### P0-6. `EventHelper.callEvent` — самодельная диспетчеризация с побочными эффектами
`EventHelper.java:36`, `:58-70` (сбор), `:72-86` (вызов)

Список листенеров собирается **один раз** в `FMLServerStartedEvent` из `HandlerList.getRegisteredListeners(plugin)` по списку плагинов из конфига, затем `listener.callEvent(event)` вызывается напрямую. По сравнению с `SimplePluginManager.fireEvent` (bukkit-1.7.10-sources) теряется:

* проверка `registration.getPlugin().isEnabled()` → события уходят выключенным/выгруженным плагинам;
* проверки `isAsynchronous()`, `synchronized (this)`, обработка `AuthorNagException`;
* **динамическая регистрация**: плагины, зарегистрировавшие листенер после старта (или после `reload`), событий не получат никогда; при выгрузке плагина в списке остаются ссылки на классы из старого classloader → утечка памяти и `NoClassDefFoundError`;
* фильтрация по `event.getHandlers()`: каждое событие прогоняется через **все** хендлеры всех плагинов (тип проверяется внутри сгенерированного `EventExecutor`), т.е. O(все листенеры) на каждый вызов — при 100+ хендлерах и частых `cantBreak` это заметно;
* `catch (Throwable)` на каждый вызов гасит в т.ч. `Error`; при исключении в плагине защиты отмена **не произойдёт** → fail-open (см. P0-3).

`public static final List<RegisteredListener> listeners` — публичная изменяемая статика (не потокобезопасна, доступна любому моду).

**Исправление:** `listeners` заменить на `Map<Class<? extends Event>, RegisteredListener[]>`/использовать `event.getHandlers()`, обновлять по `HandlerList.bakeAll()`/периодически, проверять `plugin.isEnabled()`, ловить `Throwable` → трактовать как «событие не отменили, но залогировать и, для событий защиты, считать отменённым».

#### P0-7. Несогласованность: телепорт-события идут через настоящий Bukkit, остальные — через самодельный мост
`util/EventUtils.java:171-195` против `:33-135`

`cantTeleport0` вызывает `Bukkit.getPluginManager().callEvent(event)` — событие получают **все** плагины, с корректными приоритетами и проверками; а `cantBreak`/`cantInteract`/`cantDamage`/`cantFromTo` — только плагины из конфига `plugins`. Поведение одного и того же API зависит от типа события; при этом телепорт-события не защищены от исключений на уровне плагинов (перехват есть, но он «отменяет» действие).
**Исправление:** выбрать одну модель (лучше — `PluginManager.callEvent` для всех; производительность лечить кэшем, а не самодельным вызовом).

#### P0-8. `@SideOnly(Side.SERVER)` на `@Mod`-классе
`EventHelper.java:30-31`

Аннотация side-only на главном классе мода — известный антипаттерн: FML обрабатывает `@SideOnly` ASM-трансформером, и на клиенте класс (вместе с `@Mod`) может быть вырезан → «mod class not found»/крах при попытке поставить мод в клиентский пак. В сочетании с `acceptableRemoteVersions = "*"` (отключена проверка версий) это лишний риск без пользы: серверная логика должна гейтиться внутри методов, а не аннотацией класса.

#### P0-9. `ConfigFloat.min()` по умолчанию = `Float.MIN_VALUE`
`config/ConfigFloat.java:20`

`Float.MIN_VALUE` — это **наименьшее положительное** число (≈1.4e-45), а не «минус бесконечность». Любой float-конфиг без явного `min` получает нижнюю границу > 0: отрицательные значения (типичный кейс — множители, гравитация, смещения) молча клипаются до ~0. Нужно `-Float.MAX_VALUE`.

#### P0-10. `CooldownManager(long, TimeUnit)` теряет доли секунды и отключает кулдаун
`util/CooldownManager.java:18-21`

```java
this(cooldown <= 0 ? 0 : timeUnit.toSeconds(cooldown) * 20);
```

`toSeconds` — целочисленное деление: `500 ms → 0`, `1500 ms → 20 тиков (1 c)`. Кулдаун «полсекунды» превращается в **отсутствие** кулдауна (`cooldown <= 0` → `canAdd` всегда `true`) — потенциальный спам-вектор для модов, ставящих кулдауны на действия. Нужно `timeUnit.toMillis(cooldown) / 50`.

#### P0-11. Хрупкая статика `ConvertUtils` и порядок инициализации
`util/ConvertUtils.java:79-95`, `EventHelper.java:37/54`

Статический инициализатор через рефлексию достаёт `Entity.getBukkitEntity()` и `CraftItemStack.asCraftMirror`. Любая ошибка (сервер без Cauldron, другой `craftPackage`, отсутствие метода) → `ExceptionInInitializerError`, после чего **любое** обращение к классу — `NoClassDefFoundError` до конца жизни JVM. В сочетании с fail-closed в `EventUtils` это означает «весь сервер не может ломать/ставить блоки» с невнятной ошибкой.

Плюс гонка порядка: `craftPackage` читается из конфига только в `FMLServerStartedEvent`, а `ConvertUtils` может инициализироваться раньше (первый вызов из мода) — тогда зафиксируется дефолтный `v1_7_R4`.

**Исправление:** ленивая инициализация с понятным `ERROR`-логом и возможностью ретрая; сохранять причину в поле для диагностики; читать `craftPackage` максимально рано (preInit) или не кэшировать.

#### P0-12. Устаревший владелец «залипает» в NBT
`fake/FakePlayerContainer.java:164-181`

`writeToNBT` пишет ключи только при `profile != null`; при сбросе профиля старые `eventhelper_fakeName/UUID` в переиспользуемом `NBTTagCompound` остаются → после перезагрузки чанка/мира восстанавливается **прежний** владелец (права применяются к тому, кто уже не должен их иметь).

**Исправление:** в ветке `else` — `nbt.removeTag(...)` для обоих ключей (и legacy-ключей `ownerName`/`ownerUUID`).

#### P0-13. `Bukkit.getWorld(worldInfo.getWorldName())` может вернуть `null`
`util/ConvertUtils.java:29-32`, `fake/FakePlayerContainer.java:59-73`

Для модовых измерений/переименованных миров соответствие «имя мира NMS → ключ в реестре Bukkit» не гарантировано. `null` уходит в `WGInjection`/`GPPInjection` → NPE → перехват в `EventUtils` → `true` → **полная блокировка действий в этом мире** (fail-closed) при `debug=true` с полным стектрейсом на каждое действие (лог-флуд).

Родственная проблема: если `FakePlayerContainer.getWorld()` вернул `null` (тайл выгружен), `FastUtils.getFake` подставляет **оверворлд** (`getServer().getEntityWorld()`), и проверки регионов идут по чужому миру.

**Исправление:** явная проверка на `null` с осмысленным сообщением один раз на мир; в `FakePlayerContainer` — отказ от подстановки оверворлда (лучше «нельзя»).

### 4.2 Существенные (P1)

| # | Проблема | Файл:строка | Последствие / что делать |
|---|---|---|---|
| P1-1 | `cantDamage` фабрикует `EntityDamageByEntityEvent` с `DamageCause.ENTITY_ATTACK` и уроном `0D` | `util/EventUtils.java:52-63`, `util/ExplosionByPlayer.java:105` | Плагины (античит, combat-log, WG) видят «удар сущности на 0», а не взрыв. Для взрывов нужен `DamageCause.ENTITY_EXPLOSION` и реальный урон (или отдельный метод `cantExplosionDamage`) |
| P1-2 | `ItemBlockList.load()` необратимо фиксируется | `config/ItemBlockList.java:28/85-89` | Если `load()`/`isEmpty()` вызваны до `FMLPostInitializationEvent` (реестры пусты) — `loaded = true` и список **навсегда пуст**, без диагностики. Нужен флаг «реестры готовы» и отложенная загрузка |
| P1-3 | `safeParseInt` при опечатке в мете молча даёт `ALL_META` | `config/ItemBlockList.java:103/133-142` | Пользователь пишет `minecraft:wool@1б` → под правило попадает **весь** блок/предмет. Нужен `WARN` и игнор записи, а не расширение правила |
| P1-4 | Прямое обращение к обфусцированному `ItemBlock.field_150939_a` | `config/ItemBlockList.java:84` | Жёсткая привязка к SRG/MCP-именам: сломается при смене маппингов/деобфускации. Использовать `Block.getBlockFromItem(item)` |
| P1-5 | Каждый `getConfig` создаёт новый `Configuration` для того же файла (load + save) | `config/ConfigUtils.java:54-60`, `:84-108` | Два экземпляра на один `.cfg` затирают изменения друг друга; `/reloadallconfigs` может «потерять» правки. Нужен кэш `Map<String, Configuration>` |
| P1-6 | `/reloadallconfigs` не перезагружает ядро самого EventHelper | `command/CommandReloadAllConfigs.java`, `EventHelper.java:48-56` | `debug`, `explosions`, `craftPackage`, `plugins`, `pluginHooking` читаются «вручную» и не участвуют в аннотационном механизме → команда их не обновляет, хотя название обещает обратное. Нужно перевести поля на `@ConfigBoolean`/`@ConfigString` |
| P1-7 | `reloadAllConfigs` молча глотает ошибки | `config/ConfigUtils.java:24-37` | `catch (Throwable ignored)` — админ видит «reloaded», хотя часть конфигов не прочиталась. Нужен сбор ошибок и вывод в чат/лог |
| P1-8 | Имя конфиг-файла по умолчанию — **предпоследний сегмент пакета** | `config/ConfigUtils.java:296-321` | `com.example.mymod.config.Settings` → `config.cfg`: конфиги разных классов одного пакета схлопываются в один файл (и перетираются). Документировать или брать полное имя класса |
| P1-9 | `InjectionManager.init()` не идемпотентен, список не очищается | `inject/InjectionManager.java:20-31` | Повторный вызов (релоад) дублирует инъекции → двойные проверки регионов. Добавить `clear()` + guard |
| P1-10 | `InjectionUtils` использует рефлексию `ClassLoader.defineClass` и печатает исключения в stderr | `util/InjectionUtils.java:18-36` | `printStackTrace` вместо логгера; при `null`-ресурсе — NPE в `ByteStreams.toByteArray`; отсутствие проверки на повторное определение класса |
| P1-11 | `CooldownManager` регистрируется на FML-шине навсегда | `util/CooldownManager.java:25-30` | Шина держит сильную ссылку → менеджеры, созданные на тайл/игрока, не собираются GC (утечка). Нужен `unregister`/`@Mod.EventBusSubscriber`-подход или `Cleaner` |
| P1-12 | Проброс алиасов фейкового игрока между контейнерами | `fake/FakePlayerContainer.java:118-126`, `util/FastUtils.java:130-134` | `setParent` копирует `player`/`realPlayer`, `getFake` мутирует `worldObj` у **общего** экземпляра `FakePlayerFactory` → «мигающий» мир и инвентарь у фейка при работе из разных миров |
| P1-13 | `profile` — публичное изменяемое поле | `fake/FakePlayerContainer.java:30-34` | Обход `setProfile()` (который делает `reset()`), рассинхронизация `profile`/`player`/`realPlayer`. Сделать private + getter |
| P1-14 | `NexusUtils` требует `SecurityManager.getClassContext()` и создания `SecurityManager` | `util/ReflectionUtils.java`, `nexus/NexusUtils.java:46-57` | Deprecated (удалён в Java 18+), конфликтует с уже установленным `SecurityManager`, падает под политикой прав. Для 1.7.10 терпимо, но нужен fallback (передача класса явно) |
| P1-15 | `ModNexus.uuid()` без валидации | `nexus/NexusUtils.java:66-70` | `UUID.fromString` бросает `IllegalArgumentException` при старте мода-потребителя — невнятный краш |
| P1-16 | `/reloadallconfigs` без явной проверки прав | `command/CommandReloadAllConfigs.java` | Полагается на дефолт `CommandBase` (0); на Cauldron итог зависит от патчей. Явно задать `getRequiredPermissionLevel()` и Bukkit-право (`eventhelper.command.reload`) |
| P1-17 | Экспорт ненастроенных фич «оптом»: `explosions=false` отключает и урон, и блоки | `util/ExplosionByPlayer.java:69-73` | Ранний `return` из `doExplosionA` выключает и повреждение сущностей, и разрушение блоков — название настройки обещает только блоки. Разделить на два флага |
| P1-18 | `loadbalancer.api` вкомпилирован в jar EventHelper | `loadbalancer/**` | Дубль классов чужого API на classpath → расхождение версий, второй `ServiceLoader`-источник, «тихая» подмена реализации. Вынести в отдельный артефакт или подключать `compileOnly` + `META-INF/services` |

### 4.3 Качество кода и поддерживаемость (P2)

* **Дублирование ванильного кода**: `ExplosionByPlayer.doExplosionA/getPositions` — копия `Explosion` 1.7.10 с косметическими правками. Любой патч Forge/Cauldron в этих методах библиотека не увидит (см. P0-2 — уже привёл к потере `Detonate`).
* **8 почти идентичных аннотаций** (`ConfigBoolean/Float/Int/String/Enum/ItemBlockList/ClassSet/StringCollection`) — 200+ строк копипасты; одна аннотация с `type` или `Class<?> value()` была бы достаточно.
* **Широкие `catch (Throwable)`**: `EventHelper.callEvent`, `ConfigUtils.reloadAllConfigs`, `ItemBlockList.safeParseInt`, `InjectionUtils` — гасят `OutOfMemoryError`/`StackOverflowError`, диагностика теряется.
* **Нет ограничения частоты логов**: `EventHelper.error` пишет полный стектрейс на каждую неудачу при `debug=true` (дефолт!), а вызывается из горячих путей (`cantBreak` для каждого блока взрыва) → лог-флуд и рост диска как вектор DoS.
* **`debug = true` по умолчанию** + предупреждение для `modid:block_name@meta` из `DEFAULT_VALUES` → шумные логи «из коробки».
* **Опечатки в сообщениях**: `"Annotaion ... not found"`, `"classDelimeterIndex"`, `eventConstuctor` — мелочь, но в публичных ошибках видно.
* **Устаревшие API**: `Class.newInstance()`, `SecurityManager`, `Configuration` старый API, `@Deprecated FastUtils.getConfig`, raw `Map` в `ExplosionByPlayer.func_77277_b()`, raw `Class[]` в `ReflectionUtils`.
* **Нет `mcmod.info`/`src/main/resources`** — FML-метаданные мода пустые (нет описания, логотипа, зависимостей, `required-after` для Cauldron).
* **Нет тестов, CI, `.gitignore`, README**. Артефакты сборки (`build/`, `eclipse/`) не игнорируются.

---

## 5. Производительность

| Точка | Оценка стоимости | Комментарий |
|---|---|---|
| `ExplosionByPlayer.getPositions` | до ~10⁵ `BlockBreakEvent` на взрыв | Главный лаг-спайк; см. P0-2. Кэш «регион→результат» на чанк даст выигрыш на порядки |
| `EventHelper.callEvent` | O(число всех листенеров) на событие | Нет индекса по типу события; при 100+ хендлерах и частых `cantBreak` — десятки тысяч бесполезных вызовов в секунду |
| `CooldownManager.onTick` | O(n) на менеджер каждый тик | При менеджерах «на игрока/на тайл» — линейный рост; лучше `TickEvent`-агрегатор или `Long2ObjectMap` с отложенным удалением |
| `ConfigUtils.getConfig` | файловый I/O на каждый вызов | `load()+save()` при каждом чтении; для `/reloadallconfigs` — N файлов, для горячих путей — лучше кэш |
| `FastUtils.isOnline` | O(онлайн) | Легко заменить на lookup по UUID |
| `ItemBlockList.contains` | O(1) после ленивой загрузки | Приемлемо; но `HashMap<Item,TIntSet>` на много мет — ок |

Отдельно: `EventHelper.explosions` и `EventHelper.debug` — `public static` без `volatile`; читаются из разных потоков (основной + асинхронные обработчики событий) без гарантий видимости.

---

## 6. Безопасность (модель угроз — «грифер на сервере»)

1. **P0-1** — обход анти-дюп/анти-подмена валидации предметов (самое серьёзное с точки зрения эксплойтов).
2. **P0-3 / P0-6** — защита регионов может быть молча выключена или «не отменить» действие при ошибке в плагине → гриф без следов в логах.
3. **P0-4 / P0-5** — ложные `true/false` в проверках прав приводят либо к необоснованным запретам, либо к обходу защиты на стыке WG/GPP и при работе фейков в другом мире.
4. **P0-2** — отсутствие `ExplosionEvent.Detonate` обходит сторонние мод-защиты, которые полагаются именно на это событие.
5. `acceptableRemoteVersions = "*"` + `@SideOnly`-на-моде — снижение предсказуемости развёртывания.
6. Секретов/креденшелов в коде нет; сетевого ввода библиотека не обрабатывает (кроме NBT предметов — см. P0-1 и `ItemInventoryValidator`).

---

## 7. Сборка и инфраструктура

* `build.gradle`: `ForgeGradle 1.2-SNAPSHOT` + `http://files.minecraftforge.net/maven` (**plain HTTP, репозиторий давно переехал**) + `oss.sonatype.org/.../snapshots`. Сборка невоспроизводима: снапшот-плагин и мёртвый HTTP-репозиторий.
* `gradle-wrapper.properties`: Gradle **2.0** (2014) — не запускается на современных JDK; в песочнице JDK отсутствует, поэтому сборку проверить не удалось.
* Конфигурация `compile` (устарела с Gradle 7), самописные `devJar`/`sourcesJar`.
* `lib/*.jar`: `gnu.trove` (используется в `CooldownManager`, `ItemBlockList`) **нет ни в одном** из 8 jar → компиляция возможна только при наличии trove4j из окружения (ForgeGradle его не предоставляет) — скрытая зависимость.
* Нет `src/main/resources`, `mcmod.info`, `META-INF/services`, CI-workflow, тестов, README, `.gitignore`.
* Рекомендации: перейти на `RetroFuturaGradle`/актуальный ForgeGradle 1.2-1.0.x с HTTPS-репозиторием Maven Central-прокси, зафиксировать версии, добавить `trove4j` как `compileOnly`, завести GitHub Actions (хотя бы `compileJava`), `.gitignore` для `build/`, `.gradle/`, `eclipse/`.

---

## 8. Приоритизированный план работ

**Сначала (1–2 дня, высокий эффект):**
1. P0-1 — исправить тип NBT-ключа + `UUID`, добавить тест.
2. P0-2 — вернуть `ForgeEventFactory.onExplosionDetonate` + пропуск воздуха + кэш регионов (или единое событие на взрыв).
3. P0-3 — состояние «инъекции не готовы» + fail-closed + `ERROR` в лог при старте.
4. P0-4/P0-5 — переработать контракт `PluginInjection` (мир передаётся всегда; согласованная OR/AND-логика; GPP `canBuild`).
5. P0-9/P0-10/P0-12 — три локальных багфикса в одну строку каждый.
6. P0-6/P0-7 — унифицировать диспетчеризацию (`PluginManager.callEvent`), кэш по типу события, `isEnabled()`.

**Затем (неделя):**
7. P0-8/P0-11/P0-13 — убрать `@SideOnly` с `@Mod`, ленивая инициализация `ConvertUtils`, `null`-безопасный `toBukkitWorld`.
8. P1-1…P1-18 — по таблице (особенно P1-2/P1-3/P1-5/P1-6 — прямо влияют на администрирование сервера).
9. Rate-limit логирования, `debug = false` по умолчанию.

**Позже (техдолг):**
10. Дедупликация конфиг-аннотаций, вынос `loadbalancer.api` в отдельный артефакт, тесты на `EventUtils`/`ItemInventoryValidator`/`ConfigUtils`, README с описанием публичного API, актуализация сборки.

---

## 9. Методика проверки

Анализ статический, по исходникам репозитория (`src/main/java`, 51 файл) с перекрёстной проверкой утверждений по приложенным в `lib/` исходникам и по патчам Forge:

* **Bukkit 1.7.10** (`lib/bukkit-1.7.10-sources.jar`): `RegisteredListener.callEvent` (трактовка `ignoreCancelled`), `HandlerList.getRegisteredListeners(Plugin)` (порядок/снапшот), `SimplePluginManager.callEvent/fireEvent` (что именно теряется при прямом вызове).
* **WorldGuard 6.1** (`lib/worldguard-6.1-sources.jar`): `GlobalProtectedRegion.contains() == false`, `RegionResultSet.isOwnerOfAll/isMemberOfAll` на пустом множестве → `true`, `PermissiveRegionSet` → `true`.
* **GriefPreventionPlus 13.3** (`lib/GriefPreventionPlus-13.3-sources.jar`): `Claim.getOwnerID()`, наличие `canBuild/canBreak/canEdit/hasExplicitPermission/getPermissionMapPlayers` (т.е. `isPrivateMember == isPrivateOwner` — осознанное упрощение, а не ограничение API).
* **Forge 1.7.10** (патч `patches/minecraft/net/minecraft/world/Explosion.java.patch` из ветки `1.7.10` репозитория MinecraftForge): `ForgeEventFactory.onExplosionDetonate` вызывается в `doExplosionA`.

Что **не** проверялось: фактическая сборка и запуск (в песочнице нет JDK, а сборка требует сетевого доступа к мёртвому HTTP-репозиторию Forge), поведение на живом Cauldron-сервере, совместимость с конкретными версиями CraftBukkit `v1_7_R4`.
