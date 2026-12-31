# Аудит кода EventHelper: шестой проход (v6)

Фокус: что происходит, когда внешние зависимости ведут себя не так, как в «идеальной»
установке — WorldGuard с выключенными регионами, необязательный LoadBalancer, плагин защиты
во время `/reloadallconfigs`, фейковый игрок не в том мире, что и блок.

Коммит с исправлениями: **`f8c30dd`**. Синтаксис 51 файла — `javalang`, компиляция — сборка
CI на теге `v6` (см. `RELEASES.md`).

## Сводка

| # | Приоритет | Где | Что было не так |
| --- | --- | --- | --- |
| 1 | P1 | `inject/wg/WGInjection` | `getRegionManager(world)` документированно возвращает `null` → NPE, и весь мир считается приватным |
| 2 | P1 | `EventHelper` | набор плагинов чистился и заполнялся заново → окно, в котором события не уходят никому |
| 3 | P2 | `api/LoadBalancerAPIProvider` | `ServiceConfigurationError` вылетал из `ILoadBalancerAPI.getInstance()` на каждом вызове |
| 4 | P2 | `api/meter/ITickMeterView` | родитель без данных (dummy) давал «100 % тика» вместо «данных нет» |
| 5 | P2 | `util/ExplosionByPlayer` | `BlockBreakEvent` строился по миру игрока, а не по миру взрыва |
| 6 | P3 | `config/ItemBlockList` | карты публиковались не атомарно: читатель мог увидеть пустой список |

## Подробно

### 1. P1. WorldGuard с выключенными регионами ронял проверку в «весь мир приватный»

`WorldGuardPlugin#getRegionManager(World)` в 6.1 описан так:

```java
// @return the region manager or null if regions are not enabled
public RegionManager getRegionManager(World world) { ... }
```

`WGInjection.Inj` вызывал на результате `.getApplicableRegions(...)` без проверки:

```java
WorldGuardPlugin.inst().getRegionManager(world).getApplicableRegions(new Vector(x, y, z))
```

В мире, где регионы WG выключены (`useRegions: false`, отдельные миры-«арены», миры модов),
это `NullPointerException`. Дальше срабатывает fail-closed в `EventUtils.isInPrivate`: исключение
превращается в «точка под защитой», то есть **весь мир считается приватным**, моды отказывают
в любом действии, а в горячем пути (взрыв) исключение создаётся на каждый блок.

**Решение:** менеджер регионов резолвится через `getRegionManager(world)` (внутри метода —
`try/catch` на случай версий WG, где неизвестный мир даёт исключение, а не `null`) и кэшируется
по `UUID` мира. Миры без регионов кэшируются отдельно и пишутся в лог один раз: в них
`isInPrivate` = `false` (приватных зон нет), а `isPrivateMember/Owner` = `true` — этот ответ
всё равно используется только для миров, где `isInPrivate` уже вернул `true`. Кэш живёт до
`/reloadallconfigs`: команда создаёт новый экземпляр инъекции, так что включённые позже регионы
подхватятся.

### 2. P1. Набор плагинов-получателей событий мог оказаться пустым во время перезагрузки

`applyPluginHooks()` делал:

```java
HOOK_PLUGINS.clear();
for (String plName : plugins) { ... HOOK_PLUGINS.add(plugin.getName()); }
```

`callEvent` фильтрует листенеры по этому набору. Всё, что попадает в окно между `clear()` и
заполнением (мод ломает блок в момент `/reloadallconfigs`, задача в главном потоке, событие из
другого потока), не уходит **ни одному** плагину — то есть защита региона вообще не видит
`BlockBreakEvent`, и действие в привате проходит. Дополнительно `Collections.synchronizedSet`
брал блокировку на каждый `contains` в горячем пути.

**Решение:** набор собирается в локальную `HashSet` и публикуется одной ссылкой
(`private static volatile Set<String> hookPlugins`). Читатель видит либо старый полный набор,
либо новый полный набор — пустого промежуточного состояния больше нет; ранний выход по
«Bukkit ещё не готов» больше не стирает список.

### 3. P2. Сломанный провайдер LoadBalancer ронял вызывающий мод

```java
ServiceLoader<ILoadBalancerAPI> serviceLoader = ServiceLoader.load(ILoadBalancerAPI.class);
List<ILoadBalancerAPI> implementations = Lists.newArrayList(serviceLoader);
```

`ServiceLoader` при обходе бросает `ServiceConfigurationError` — это `Error`, а не `Exception`.
Он возникает в самой обычной ситуации: сервис-файл остался, а класс провайдера не загружается
(LoadBalancer не установлен, у провайдера нет зависимости, сменилась версия). Исключение
покидало `ILoadBalancerAPI.getInstance()`, кэш оставался пустым, поэтому **каждый** следующий
вызов падал снова — мод, который просто хотел спросить метрику, не мог работать.

**Решение:** обход и выбор реализации обёрнуты в `try/catch (Throwable)` с предупреждением и
`Dummy`-реализацией; `getPriority()` проблемного провайдера попадает в тот же `catch`.
Кэширование (`volatile` + `synchronized`) сохранено.

### 4. P2. `averageTickTimePercentage` возвращал 100 % при отсутствии данных

```java
long parentTickTime = parentTickMeter.averageTickTime(period);
return tickTime < parentTickTime ? (float) tickTime / (float) parentTickTime : 1.0F;
```

Если LoadBalancer не установлен, `getServerTickMeter()` — это `DummyTickMeter`, у которого
`averageTickTime()` всегда `0`. Тогда для любого положительного `tickTime` условие ложно и метод
возвращает `1.0` — «мод занимает 100 % тика». Именно этот процент `ITickSkipStrategy` использует
для включения пропуска тиков, то есть мод отключал свои функции на пустом сервере.

**Решение:** «у родителя нет данных» (`parentTickTime <= 0`) и «у нас нет данных»
(`tickTime == 0`) дают `0.0F` — нет данных, нет и троттлинга; результат нормируется в `[0, 1]`.

### 5. P2. Событие разрушения от взрыва создавалось по миру игрока

```java
public static boolean cantBreak(@Nonnull Player bPlayer, int x, int y, int z)
{
    BlockBreakEvent event = new BlockBreakEvent(bPlayer.getWorld().getBlockAt(x, y, z), bPlayer);
```

Взрыв знает свой мир, но событие строилось по миру игрока. Фейковый игрок из
`FakePlayerContainer` (и обычный игрок, телепортированный/перешедший в другое измерение между
постановкой задачи и взрывом) может быть не в том мире, где рвётся блок: WG/GPP получают блок
**чужого** мира и проверяют чужие регионы — разрушение внутри привата в мире взрыва проходит.

**Решение:** добавлена перегрузка `EventUtils.cantBreak(Player, org.bukkit.World, x, y, z)`
(блок берётся из явного мира, неизвестный мир → «нельзя»), старая перегрузка делегирует в неё
с миром игрока. `ExplosionByPlayer.getPositions()` резолвит `ConvertUtils.toBukkitWorld(this.world)`
один раз на взрыв и передаёт его в проверку; если мир не найден — блоки не ломаются.

### 6. P3. `ItemBlockList` публиковал разобранные карты не атомарно

Разбор уже шёл в локальные карты, но публикация была пошаговой:

```java
this.items.clear();
this.items.putAll(items);
```

Мод может спрашивать список из другого потока (взрыв в отдельном потоке, асинхронная задача
мода) и попасть в окно между `clear()` и `putAll()` — тогда ответ «такого блока в списке нет»,
и ограничение (например, запрет ломать bedrock) тихо снимается.

**Решение:** поля стали `volatile` и инициализируются пустыми неизменяемыми картами; `load()`
собирает карты локально и публикует их присваиванием (`this.items = items`), `clear()`/`addRaw()`
ставят `Collections.emptyMap()`. Читатель видит либо старый полный список, либо новый полный.

## Что проверено и правки не потребовало

* **GPP: высота клейма.** `DataStore.getClaimAt(loc, false)` уже учитывает высоту
  (`ignoreHeight == false` → `claim.checkHeight(loc)`), то есть `claims_maxDepth` соблюдается.
* **GPP: права.** `Claim.canBuild(Player)` — это `canBuild(player, Material.AIR)`, то есть самый
  строгий вопрос («может ли строить»); материальный вариант отличается только поблажкой
  containertrust-игрокам на farming-предметы, и для проверки «свой/чужой» он не нужен.
* **WG: членство/владение.** `isMemberOfAll`/`isOwnerOfAll` из `ApplicableRegionSet` (WG 6.1) —
  корректная семантика «во всех применимых регионах», мир передаётся аргументом.
* **Bukkit `HandlerList`.** `getRegisteredListeners()` возвращает «испечённый» массив в порядке
  приоритетов (`EnumMap` + `bake()`), поэтому `callEvent` действительно идёт от `LOWEST` к
  `MONITOR` и видит динамическую регистрацию.

## Что осталось вне правок

- Живой Cauldron: взрывы, регионы в Нижнем мире/Энде, реальные инъекции WG/GPP, WG с
  выключенными регионами и без установленного LoadBalancer — по чек-листу `FIXES.md` §5.
