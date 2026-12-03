# Задача: исправления и улучшения EventHelper

**Репозиторий:** `Max-Haswell/EventHelper`
**Ветка:** `1.7.10` (проверено на HEAD `afc05ad`)
**Сборка:** JDK 8, `./gradlew --no-daemon setupCIWorkspace build` → `build/libs/EventHelper-<версия>.jar`
**Релизы:** push в `1.7.10` → CI сам поднимает патч-версию и публикует **полный релиз** для Minecraft 1.7.10 с русским описанием. Ничего в CI менять не нужно.

**Совместимость с ядром:** правки должны работать и на текущем `Crucible-Haswell`, и на чистом Forge/Cauldron. Возможности ядра (`World#getWorld()`, будущий `HaswellCoreAPI`) использовать через кэшированную рефлексию с fallback — прямых зависимостей на классы ядра не добавлять.

**Главное правило:** все существующие публичные подписи сохраняются. Новое — перегрузками и default-методами. Моды не должны пересобираться.

---

## P0 — критично: защита и работоспособность

### EH-01. Мир ищется по имени, а не берётся из мира
**Файл:** `util/ConvertUtils.java:29`
**Проблема:** `Bukkit.getWorld(world.getWorldInfo().getWorldName())` возвращает `null` или чужой мир при `useWorldRealNames=false`, кастомных измерениях и дублях имён.
**Правка:** кэшировать `Method` `World#getWorld()` (есть в патче ядра `World.java.patch:255`) и вызывать его; fallback — поиск по имени, затем `"DIM" + provider.dimensionId`. Метод сделать `null`-безопасным, вызывающие места проверяют `null` и логируют один раз.

### EH-02. Проверка привата идёт в мире игрока, а не в мире координат
**Файл:** `util/EventUtils.java:41` и `:81`, `fake/FakePlayerContainer.java:128-136`
**Проблема:** `bPlayer.getWorld().getBlockAt(x, y, z)` — координаты приходят из мира машины/снаряда, а блок берётся из мира игрока. Защита обходится при работе в другом измерении.
**Правка:** добавить перегрузки `cantBreak(player, World world, x, y, z)` и `cantInteract(player, World world, stack, x, y, z, side)`; в старых подписях использовать `player.worldObj`; `FakePlayerContainer` передаёт `this.getWorld()` явно.

### EH-03. Инъекция классов не работает на Java 9+
**Файл:** `util/InjectionUtils.java:24,37`
**Проблема:** рефлексия `ClassLoader.defineClass` + `setAccessible` запрещена на Java 9+ (ядро поддерживает Java 8–21) → хуки WorldGuard и GPP молча отключаются.
**Правка:** вместо рефлексии — свой загрузчик-наследник:
```java
private static final class InjectLoader extends ClassLoader {
    InjectLoader(ClassLoader parent) { super(parent); }
    Class<?> define(byte[] b) { return defineClass(null, b, 0, b.length); }
}
```
Плюс: проверка `in == null` (сейчас NPE) и вывод ошибок через `EventHelper.error`, а не `printStackTrace`.

### EH-04. «Fail-open»: при пустом списке инъекций все считаются владельцами
**Файл:** `inject/InjectionManager.java:36-54`
**Проблема:** цикл по пустому списку возвращает `true` → вместе с EH-03 любой игрок получает права члена/владельца любого привата.
**Правка:** различать «приват-плагинов нет» (можно `true`) и «плагин есть, но хук не удался» (`false` + одна запись SEVERE в лог). `init()` сделать идемпотентным (`injections.clear()` в начале).

### EH-05. Разовый снимок всех слушателей плагина
**Файл:** `EventHelper.java:36,59-67,72-86`
**Проблема:** на `FMLServerStartedEvent` собираются **все** слушатели плагина по **всем** событиям и вызываются для каждого события; тип фильтруется только внутри executor'а. Список не обновляется после `/reload`/PlugMan, `ArrayList` не синхронизирован.
**Правка:** брать `event.getHandlers().getRegisteredListeners()` (O(1), уже отсортирован по приоритету), фильтровать по белому списку плагинов, кэшировать по классу события. Инвалидация — сравнением ссылки на массив (Bukkit пересоздаёт его только при register/unregister). Перед вызовом проверять `listener.getPlugin().isEnabled()`.

### EH-06. Мутация общего FakePlayer и возможный `null` от фабрики
**Файл:** `util/FastUtils.java:100-110`
**Проблема:** ядро кэширует фейков по имени на весь сервер и может вернуть `null`; `fake.worldObj = world` мутирует общий объект → гонки между измерениями и NPE.
**Правка:** свой кэш `(WorldServer, GameProfile) → FakePlayer` с созданием через `new FakePlayer(ws, profile)`; очистка бакета на `WorldEvent.Unload`. Старую перегрузку `getFake(World, FakePlayer)` оставить как `@Deprecated`, `worldObj` не менять, если мир уже совпадает.
**Связь с ядром:** после HC-01/HC-02 часть работы возьмёт на себя ядро, но свой кэш всё равно полезен для старых ядер.

### EH-07. Bukkit-события вызываются из async-потоков модов
**Файл:** `EventHelper.java` (`callEvent`), `util/EventUtils.java` (`cantTeleport0`)
**Проблема:** нет проверки потока; плагины приватов ломают свои кэши, ответ получается случайным.
**Правка:** в начале `callEvent` — `if (!Bukkit.isPrimaryThread())`: пометить событие отменённым (deny-by-default), написать троттлированное предупреждение (первые 20, дальше каждое 1000-е), выйти. Режим настраивается: `asyncCheckMode = deny | allow | log`.

---

## P1 — важно: производительность, приваты, дюпы

### EH-08. Взрыв: тысячи событий и отсутствие лога
**Файл:** `util/ExplosionByPlayer.java:69-70,159-161`
**Проблема:** `cantBreak` вызывается на каждом шаге каждого из 1352 лучей (один блок проверяется десятки раз); `EntityExplodeEvent` не создаётся → CoreProtect/LogBlock не логируют взрыв; при `explosions=false` взрыв исчезает целиком вместо отключения проверок.
**Правка:**
1. Сначала собрать геометрию в `Set<ChunkPosition>` **без** проверок;
2. один `EntityExplodeEvent(bExploder, location, blocks, 1F)` через `EventHelper.callEvent`, результат брать из `event.blockList()`;
3. опция `explosions.strictBlockCheck=false` — если включена, оставшиеся блоки дополнительно проверяются `cantBreak` **один раз на блок**;
4. при `explosions=false` вызывать `super.doExplosionA()` вместо `return`.

### EH-09. `cantInteract` теряет половину запретов
**Файл:** `util/EventUtils.java:81-83`
**Проблема:** проверяется только `isCancelled()` (= `useInteractedBlock() == DENY`), игнорируется `useItemInHand() == DENY`; действие всегда `RIGHT_CLICK_BLOCK`.
**Правка:** возвращать `useInteractedBlock() == DENY || useItemInHand() == DENY`; добавить перегрузку с явным `Action` (для `LEFT_CLICK_BLOCK`/`PHYSICAL`).

### EH-10. CooldownManager: утечка подписки, O(N) каждый тик, потеря точности
**Файл:** `util/CooldownManager.java:20,26-27,52-65`
**Проблема:** регистрация на FML-шине в конструкторе без `unregister` (менеджеры живут вечно и получают тики); полный проход карты каждый тик; `timeUnit.toSeconds(500 ms) = 0` → кулдаун меньше секунды **отключается**; `TObjectLongHashMap` не потокобезопасен.
**Правка:** хранить абсолютное время истечения (`MinecraftServer.getSystemTimeMillis() + cooldownMillis`), проверять лениво в `canAdd`/`add`, чистить карту при размере > 4096, синхронизировать доступ. Тиковый обработчик убрать совсем. `cooldownMillis = ticks * 50`, точность входа — `Math.round(timeUnit.toMillis(cooldown) / 50.0)`, минимум 1 тик.
**Совместимость:** `getCooldown()` начнёт возвращать **остаток**, а не полное значение — указать в описании релиза.

### EH-11. `readFromNBT` не сбрасывает кэш владельца
**Файл:** `fake/FakePlayerContainer.java:173-178`
**Проблема:** обновляется только `profile`, а `player` и `realPlayer` остаются прежними → после переноса машины (WorldEdit, schematic, копирование NBT) она работает от имени старого владельца.
**Правка:** первой строкой `this.reset();`. Обернуть `UUID.fromString` в try/catch (битый NBT не должен ронять загрузку чанка). Поле `public profile` пометить `@Deprecated`, в доке указать сеттеры.

### EH-12. GPP: член привата приравнен к владельцу
**Файл:** `inject/gpp/GPPInjection.java:39-42`
**Проблема:** `isPrivateMember` делегирует в `isPrivateOwner` → игроки с `/trust`, публичными правами и админ-клеймами получают отказ.
**Правка:** `claim.checkPermission(player, ClaimPermission.BUILD.perm) == null` (метод учитывает владельца, админов, траст и публичные права — проверено по исходникам GPP 13.3). Для владельца — сравнение с `claim.getOwnerID()` плюс владелец родительского клейма (`getParent()`).

### EH-13. Телепорты идут через общий Bukkit-бус
**Файл:** `util/EventUtils.java:157,176`
**Проблема:** `Bukkit.getPluginManager().callEvent(...)` вместо `EventHelper.callEvent(...)` → синтетический телепорт видят все плагины (Essentials, античиты, логгеры).
**Правка:** использовать `EventHelper.callEvent`, оставив флаг `teleportGlobalBus=false` для возврата старого поведения. Изменение отметить в описании релиза.

### EH-14. Валидатор предмета пропускает стеки без UID
**Файл:** `util/ItemInventoryValidator.java:159-173`
**Проблема:** если ключа `UID` нет у обоих стеков, `getString` даёт `""` у обоих → «предметы совпали» для любого предмета того же типа с любым NBT (обход привязки GUI, дюп-вектор).
**Правка:** требовать `hasKey(nbtIdKey)` у **обоих** стеков и непустое значение. Заменить `new Random()` на `ThreadLocalRandom`, генерировать ненулевой UID.
**Примечание:** сама пара «пишем `setInteger` / читаем `getString`» в 1.7.10 корректна — проверено запуском, менять не нужно.

---

## P2 — качество и переносимость

### EH-15. `cantDamage` с нулевым уроном
**Файл:** `util/EventUtils.java:64`
Плагины, игнорирующие `damage <= 0`, пропускают проверку. Добавить перегрузку с `DamageCause` и уроном; старая подпись → урон `1D`. Во взрыве передавать реальную величину и причину `ENTITY_EXPLOSION`/`BLOCK_EXPLOSION`.

### EH-16. Падение в статическом инициализаторе, рефлексия на каждый вызов
**Файлы:** `util/ConvertUtils.java:62-76`, `util/CraftUtils.java`
`<clinit>` бросает `RuntimeException` на чистом Forge. Сделать инициализацию ленивой с флагом `isAvailable()`, а `Method.invoke` в горячем пути заменить на кэшированный `MethodHandle`.

### EH-17. `ReflectionUtils` через `SecurityManager`
**Файл:** `util/ReflectionUtils.java`
Дорого и упирается в потолок Java 24. На Java 9+ использовать `StackWalker` (получать рефлексией один раз), на Java 8 — текущий путь; кэшировать результат для повторяющихся вызывающих классов.

### EH-18. Ошибки в логах и NPE внутри обработчика ошибок
**Файл:** `util/EventUtils.java:162,181,278,295`
Подписи «Player name» и «Player UUID» перепутаны местами. В `catch` телепортов `toWorld.getWorldInfo()` падает с NPE, если мир и был `null` → исходная ошибка теряется. Ввести хелпер `worldName(World)` с проверкой на `null`.

### EH-19. WG/GPP-хуки берут мир игрока
**Файлы:** `inject/wg/WGInjection.java:45,52`, `inject/gpp/GPPInjection.java:48`, `inject/PluginInjection.java`
Тот же кросс-мир дефект внутри хуков. Добавить в интерфейс **default-методы** с явным `World`, реализации использовать переданный мир, `InjectionManager`/`EventUtils` — перегрузки. `wrapPlayer(player, true)` не трогать: второй аргумент — `silenced`, это правильно.

### EH-20. `/reloadallconfigs` не применяет главный конфиг
**Файлы:** `EventHelper.java:50-57`, `config/ConfigUtils.java:21`
Настройки читаются вручную, поэтому класс не попадает в `LOADED_CONFIG_CLASSES` и команда их не перечитывает. Вынести настройки в `@Config`-класс (`plugins`, `pluginHooking`, `explosions`, `debug`, `craftPackage`), читать через `ConfigUtils.readConfig`, после перезагрузки обновлять белый список, кэш слушателей и `InjectionManager.init()`. `LOADED_CONFIG_CLASSES` сделать потокобезопасным.

---

## Что НЕ является дефектом (не чинить)

* `setInteger` + `getString` в NBT 1.7.10 — работает (проверено запуском на Forge-бинарнике).
* `wrapPlayer(player, true)` в WG 6.1 — корректный `silenced`.
* `isMemberOfAll` / `isOwnerOfAll` / `getRegionManager(World)` — сигнатуры совпадают с WG 6.1.
* Порядок приоритетов слушателей сейчас формально соблюдается — проблема в объёме и устаревании, не в порядке.
* `/reloadallconfigs` требует уровень прав 4 (`CommandBase`) — отдельная проверка прав не нужна.

---

## Порядок работ

| Этап | Что входит | Новые ключи конфига |
|---|---|---|
| **1 → `1.13.4`** | EH-01 … EH-07 | `asyncCheckMode = deny` |
| **2 → `1.13.5`** | EH-08 … EH-14 | `explosions.entityExplodeEvent = true`, `explosions.strictBlockCheck = false`, `teleportGlobalBus = false` |
| **3 → `1.13.6`** | EH-15 … EH-20 | — |

Каждый этап — один коммит в `1.7.10`, дальше CI сам собирает и публикует полный релиз.
В описании релиза обязательно отметить смену поведения: мир координат вместо мира игрока, deny для async, fail-closed при сломанном хуке (этап 1); `getCooldown()` возвращает остаток, телепорты через белый список (этап 2).

## Чек-лист приёмки

1. Машина в `DIM-1` от имени игрока в оверворлде → работа в чужом привате **запрещена**.
2. `useWorldRealNames: false` → проверки работают, NPE в логе нет.
3. Запуск на Java 21 → инъекции WG и GPP успешны, чужой игрок не член привата.
4. Приват-плагин сломан/удалён → SEVERE в логе и **запрет** доступа, а не разрешение.
5. После `/reload` проверки корректны, старые обработчики не вызываются.
6. Взрыв у привата: приват цел, CoreProtect пишет запись, число событий в Timings упало на порядки.
7. `explosions = false` → взрыв происходит как ванильный, а не исчезает.
8. Кулдаун 500 мс реально ограничивает; 10 000 менеджеров не увеличивают стоимость тика.
9. Машина, перенесённая WorldEdit в чужой приват, не работает от имени прежнего владельца.
10. Игрок с `/trust` в GPP имеет доступ, посторонний — нет.
11. Предмет без UID не открывает GUI, привязанный к предмету с UID.
12. Async-вызов из мода → запрет и одно предупреждение в логе, без спама и `ConcurrentModificationException`.
