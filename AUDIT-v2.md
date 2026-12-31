# Аудит кода EventHelper: второй проход (v2)

Объём проверки: 51 файл Java (~3.4 тыс. строк) — весь `com.gamerforea.eventhelper` плюс
вкомпилированное API LoadBalancer. Первый проход закрыт в `v1` (см. `FIXES.md`), здесь —
только то, что осталось после него: ошибки, найденные чтением кода по слоям
(конфиги → конвертация Bukkit/NMS → события → взрывы → инъекции → фейковые игроки → nexus).

Коммит с исправлениями: **`a9f429a`**. Все правки проверены парсером `javalang` (51/51 файлов)
и сверены с API 1.7.10 / Cauldron вручную; компиляция и запуск выполняются CI на теге (см. `RELEASES.md`).

## Сводка

| # | Приоритет | Где | Что было не так |
| --- | --- | --- | --- |
| 1 | P0 | `config/ConfigUtils` | `/reloadallconfigs` не перечитывал файлы: флаг `reload` терялся по пути |
| 2 | P0 | `fake/FakePlayerContainer` | битый UUID владельца в NBT вылетал исключением из `readFromNBT` |
| 3 | P0 | `util/ExplosionByPlayer` | при `explosions=false` взрыв становился пустышкой без урона и разрушений |
| 4 | P0 | `util/InjectionUtils` | ошибка в статическом инициализаторе навсегда ломала инъекции |
| 5 | P1 | `EventHelper` | `@SideOnly(Side.SERVER)` на `@Mod`-классе (отложенный P0-8 из `ANALYSIS.md`) |
| 6 | P1 | `util/ConvertUtils` | повторная рефлексия на каждый вызов события после неудачи |
| 7 | P1 | `util/EventUtils` | NPE-через-`catch` в горячем пути и NPE внутри обработчика ошибки |
| 8 | P1 | `util/FastUtils` | `ClassCastException` на несерверном мире, NPE без запущенного сервера |
| 9 | P1 | `util/ExplosionByPlayer` | NPE при рассылке `S27PacketExplosion` ронял взрыв целиком |
| 10 | P1 | `command/CommandReloadAllConfigs` | команда не применяла `plugins`/`pluginHooking` |
| 11 | P1 | `config/ConfigUtils` | не потокобезопасные коллекции, не создавался каталог `Events/`, enum печатал стектрейс |
| 12 | P1 | `config/ClassSet` | `NoClassDefFoundError` рушил чтение конфига |
| 13 | P2 | `nexus/NexusUtils` | битый `uuid` в `@ModNexus` — исключение без контекста |
| 14 | P2 | `util/ReflectionUtils` | `new SecurityManager()` под установленным SecurityManager ломал класс |
| 15 | P2 | `EventHelper` | при `debug=false` из лога пропадала причина исключения |

## Подробно

### 1. P0. `/reloadallconfigs` ничего не перечитывал

`ConfigUtils.readConfig(Class, String, boolean)` получал флаг `reload`, но вызывал
`getConfig(configName)` — версию без флага. Она возвращала **уже загруженный в память**
`Configuration`, поэтому команда заново читала те же (старые) значения, а в чат писала
`config has been reloaded`. Правка конфига «на живом сервере» не работала вообще — только
перезапуск.

**Решение:** флаг передаётся в `getConfig(cfgName, reload)`; тело чтения полей вынесено в
`readConfigProperties(cfg, class)`, поэтому каждый зарегистрированный класс перечитывается
всегда, а файл — один раз за вызов команды (несколько классов могут жить в одном файле).

### 2. P0. Битый UUID владельца ронял загрузку чанка

`FakePlayerContainer.readFromNBT` вызывал `UUID.fromString(nbt.getString(...))` без проверки:
одно испорченное (или отредактированное вручную) значение в тайле/сущности → `IllegalArgumentException`
из `readFromNBT` → исключение уходило в загрузку чанка. Кроме того, состояние (`player`,
`realPlayer`) не сбрасывалось: после чтения профиля из NBT кэшированный фейковый игрок мог
остаться с прежним владельцем.

**Решение:** `reset()` перед чтением, `UUID.fromString` в `try/catch` с `WARN` — владелец
просто считается отсутствующим (fail-closed: прав у «ничьего» фейкового игрока нет).

### 3. P0. `explosions=false` отключал сами взрывы

`ExplosionByPlayer.doExplosionA` при выключенном конфиге делал `return` до заполнения
`affectedBlockPositions` и до урона — взрыв не разрушал блоки и не наносил урон вообще.
Настройка задумана как «не проверять регионы/плагины», а не «взрывы не работают».

**Решение:** ветка вызывает `super.doExplosionA()` — ванильное поведение (с
`ForgeEventFactory.onExplosionDetonate` из патча Forge), но без `BlockBreakEvent`-проверок.

### 4. P0. Инъекции ломались навсегда из-за статического инициализатора

`InjectionUtils` получал `ClassLoader#defineClass` в `static {}` и при ошибке бросал
`ExceptionInInitializerError`. После этого любое обращение к классу давало
`NoClassDefFoundError`, а `injectClass` не мог даже вернуть `null` — падало до вызова.

**Решение:** ленивое получение метода под `synchronized`, причина сохраняется и попадает в
`IllegalStateException`; `injectClass` возвращает `null`, и `InjectionManager` переводит
проверки регионов в fail-closed (как и было задумано в v1).

### 5. P1. `@SideOnly(Side.SERVER)` на `@Mod`-классе (закрытие P0-8)

`@SideOnly` обрабатывается ASM-трансформером FML: на клиенте класс мода может быть вырезан
вместе с `@Mod`, что даёт «mod class not found» вместо понятного сообщения. Дефект был
отложен в v1 «до проверки на живом сервере»; риск от аннотации нулевой выгоды не оправдывает.

**Решение:** аннотация и импорты `Side`/`SideOnly` удалены. Серверная логика и так не
вызывается на клиенте (`Bukkit`-классы резолвятся лениво, только в `serverStarted`/командах).

### 6. P1. Рефлексия в горячем пути после неудачи

`ConvertUtils.init()` при ошибке (`сервер без Cauldron`, неверный `craftPackage`) бросал
исключение, но ничего не запоминал: следующий `cantBreak`/`cantDamage` снова делал три
`getDeclaredMethod` + `setAccessible`, выбрасывал новое исключение и уходил в `catch` в
`EventUtils`. На взрыве это десятки тысяч попыток за тик.

**Решение:** неудачный `craftPackage` и сам `IllegalStateException` кэшируются — повторная
попытка только при смене `craftPackage` в конфиге (то есть после `/reloadallconfigs`).

### 7. P1. NPE вместо штатного fail-closed в `EventUtils`

`toBukkitEntity(...)` может вернуть `null` (мир не найден в Bukkit, сущность без
`getBukkitEntity`), и это ловилось общим `catch (Throwable)`: на каждый вызов строилось
исключение и (с троттлингом) писалось в лог. Хуже — сам обработчик ошибки в `cantTeleport0`
обращался к `toWorld.getWorldInfo()` и падал уже **внутри** `catch`, теряя исходное исключение.

**Решение:** явные проверки `bPlayer/bAttacker/bVictim/bukkitEntity == null` → сразу `true`
(fail-closed), имя мира для лога берётся из null-безопасного `worldName(...)`.

### 8. P1. `FastUtils`: каст мира и отсутствующий сервер

`getFake(World, GameProfile)` делал `(WorldServer) world` без проверки: клиентский мир или
мир, не принадлежащий серверу, давали `ClassCastException` прямо в конструкторе фейкового
игрока. `isOnline` обращался к `FMLCommonHandler.instance().getMinecraftServerInstance()`
без проверки на `null` (NPE до старта сервера / после остановки).

**Решение:** `getServerWorld(...)` проверяет `instanceof WorldServer`, иначе берёт мир сервера,
иначе — понятный `IllegalStateException`; `isOnline` при отсутствии сервера возвращает `false`.

### 9. P1. `NullPointerException` в рассылке взрыва

`newExplosion` кастовал каждого игрока из `world.playerEntities` к `EntityPlayerMP` и сразу
вызывал `playerNetServerHandler.sendPacket(...)`. У фейкового или отключённого игрока
соединения нет → NPE уже **после** разрушений, то есть взрыв падал на середине (не уходил
пакет, рвался тик).

**Решение:** проверка `instanceof EntityPlayerMP` + `connection == null` → `continue`.

### 10. P1. `/reloadallconfigs` не применял настройки плагинов

`plugins` и `pluginHooking` читались только в `FMLServerStartedEvent`: команда перечитывала
аннотированные конфиги и ядро, а список плагинов для событий и хук регионов оставались
прежними до перезапуска.

**Решение:** логика вынесена в `EventHelper.applyPluginHooks()`, её вызывают и старт сервера,
и команда; при выключенном `pluginHooking` вызывается `InjectionManager.reset()`, чтобы
проверки регионов действительно отключались, а не оставались в прежнем состоянии.

### 11. P1. Конфиги: синхронизация, каталог, значения enum

- `CONFIGS`/`LOADED_CONFIG_CLASSES` были `HashMap`/`HashSet`, хотя `getConfig` — `synchronized`;
  теперь `ConcurrentHashMap` и `Collections.synchronizedSet`, а копия множества берётся под
  блокировкой.
- Каталог `config/Events/` не создавался: на свежей установке `Configuration` не мог создать
  файл, и настройки молча не сохранялись. Теперь каталог создаётся перед открытием файла.
- Неверное значение enum-свойства обрабатывалось `e.printStackTrace()`: поток в stderr,
  поле оставалось с прежним значением без записи в лог. Теперь `WARN` с именем свойства,
  файлом и оставленным значением.

### 12. P1. `ClassSet` падал на битой зависимости

`addRaw` ловил только `ClassNotFoundException`. Если класс существует, но не может быть
загружен (`NoClassDefFoundError` из-за отсутствующего мода), исключение вылетало из чтения
конфига — и остальные свойства этого файла уже не читались.

**Решение:** `catch (Throwable)` с записью причины; ошибка больше не прерывает чтение конфига.

### 13. P2. Битый `uuid` в `@ModNexus`

`UUID.fromString(annotation.uuid())` бросал `IllegalArgumentException` без указания класса —
по стектрейсу невозможно понять, чья аннотация испорчена. Теперь сообщение содержит
значение и класс.

### 14. P2. `ReflectionUtils` под установленным SecurityManager

`NexusUtils.getGameProfile()` ищет вызывающий класс через `SecurityManager.getClassContext()`.
Создание собственного `SecurityManager` может быть запрещено (`RuntimePermission("createSecurityManager")`),
и тогда статический инициализатор ломал класс (`ExceptionInInitializerError`) — поиск
`@ModNexus` переставал работать целиком.

**Решение:** экземпляр создаётся в `try/catch`, при недоступности используется фолбэк по
стек-трейсу (классы резолвятся через контекстный, затем собственный classloader).

### 15. P2. Потеря причины исключения при `debug=false`

`EventHelper.error(...)` в этом режиме писал только форматированное сообщение, без типа и
текста исключения — по логу нельзя было понять, что именно сломалось. Теперь в конце
сообщения добавляется `(<класс>: <сообщение>)`.

## Что осталось вне правок

- Проверка инъекций WG/GPP на живом Cauldron с реальными плагинами (нужен сервер, в CI этого
  не сделать) — код инъекций не менялся с v1, кроме обработки ошибок.
- Замена `SecurityManager`-based поиска вызывающего класса на явный API: фолбэк добавлен, но
  полностью уйти от `SecurityManager` можно только сломав совместимость с существующими модами.
