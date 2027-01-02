# EventHelper

Серверная библиотека для Forge-модов Minecraft **1.7.10** на Bukkit-совместимом ядре
(Cauldron / KCauldron). Она отвечает на два вопроса, которые мод не может решить сам:

* **можно ли здесь действовать** — спросить у плагинов защиты (`WorldGuard`,
  `GriefPreventionPlus`), приватная ли точка и есть ли у игрока права;
* **что об этом думают плагины** — отправить Bukkit-событие (`BlockBreakEvent`,
  `EntityDamageByEntityEvent`, `PlayerInteractEvent`, …) только тем плагинам, которые
  перечислены в конфиге, и узнать, отменили ли они действие.

Всё, что делает мод «от лица» игрока или механизма, проходит через фейкового игрока
(`FakePlayer`), поэтому проверки работают и для автоматики: труб, генераторов, взрывов.

* Версия: **v11** · MC 1.7.10 · Forge 10.13.4.1614+ · Java 8 · лицензия GPL-3.0
* Релизы: <https://github.com/Max-Haswell/EventHelper/releases>

## Установка на сервер

1. Скачайте `EventHelper-<версия>.jar` из раздела Assets нужного релиза.
2. Положите в `mods/` сервера. Мод серверный (`acceptableRemoteVersions = "*"`), на клиент
   его ставить не нужно и не следует.
3. Запустите сервер — при первом старте появятся конфиги в `config/Events/`.

Артефакты `-dev` и `-sources` — вспомогательные, в `mods/` их класть нельзя.

## Конфиги

`config/Events/EventHelper.cfg` — настройки самой библиотеки:

| Ключ | По умолчанию | Что делает |
| --- | --- | --- |
| `craftPackage` | `org.bukkit.craftbukkit.v1_7_R4` | пакет CraftBukkit (нужен для рефлексии; менять только если ядро другое) |
| `explosions` | `true` | `true` — взрывы модов проверяются регионами/плагинами, `false` — обычное ванильное поведение без проверок |
| `debug` | `true` | печатать стектрейсы ошибок (частота одинаковых сообщений ограничена) |
| `plugins` | `WorldGuard`, `GriefPreventionPlus` | кому из плагинов отправлять Bukkit-события |
| `pluginHooking` | `true` | включить проверки регионов через плагины защиты |

Конфиги модов, читаемые через `ConfigUtils`, лежат там же — по одному файлу на имя конфига.
Команда `/reloadallconfigs` (только для операторов) перечитывает их все, включая настройки
самой библиотеки, список плагинов и хук регионов.

## API для авторов модов

Подключение: `compile files('lib/EventHelper-<версия>.jar')` (или maven-артефакт из релиза).

### Проверки действий

```java
import com.gamerforea.eventhelper.util.EventUtils;

// ломание блока (игроком или фейковым игроком)
if (EventUtils.cantBreak(player, x, y, z))
    return;

// урон сущности: причина и величина уходят плагинам как есть
if (EventUtils.cantDamage(attacker, victim, DamageCause.ENTITY_ATTACK, damage))
    return;

// клик по блоку, распространение жидкости, телепорт
EventUtils.cantInteract(player, stack, x, y, z, ForgeDirection.UP);
EventUtils.cantFromTo(world, x, y, z, direction);
EventUtils.cantTeleport(player, toWorld, toX, toY, toZ);
```

Все методы возвращают `true`, если действие **запрещено**, и ведут себя fail-closed:
ошибка, неизвестный мир или сломанный хук плагина означают «нельзя».

### Регионы

```java
EventUtils.isInPrivate(world, x, y, z);        // точка под защитой?
EventUtils.isPrivateMember(player, x, y, z);   // игрок допущен (владелец/доверенный/публичные права)
EventUtils.isPrivateOwner(player, x, y, z);    // игрок — владелец
```

### Фейковые игроки

```java
@ModNexus(name = "MyMod")            // имя и UUID фейкового игрока выводятся из аннотации
public class MyMod { ... }

ModNexusFactory factory = NexusUtils.getFactory();
FakePlayerContainer fake = factory.wrapFake(tileEntity);   // или wrapFake(entity) / wrapFake(world)

fake.setRealPlayer(realPlayer);      // действие «от лица» игрока
fake.writeToNBT(nbt);                // владелец сохраняется в NBT тайла
fake.readFromNBT(nbt);

if (fake.cantBreak(x, y, z))
    return;
fake.createExplosion(entity, x, y, z, strength, smoking);
```

### Взрывы

```java
// взрыв, который уважает регионы и приходит плагинам как ExplosionEvent.Detonate
ExplosionByPlayer.newExplosion(player, world, exploder, x, y, z, strength, flaming, smoking);
```

### Конфиги с аннотациями

```java
@Config(name = "MyMod")
public final class MyModConfig {
    @ConfigBoolean(comment = "Включить механизм") public static boolean enabled = true;
    @ConfigInt(min = 1, max = 100)                public static int limit = 10;
    @ConfigFloat(min = 0F, max = 1F)              public static float chance = 0.5F;
    @ConfigString(name = "greeting", oldName = "hello") public static String text = "hi";
    @ConfigItemBlockList public static final ItemBlockList blocks = new ItemBlockList();
}

ConfigUtils.readConfig(MyModConfig.class);   // читает config/Events/MyMod.cfg
```

### Кулдауны

```java
PlayerCooldownManager cooldowns = new PlayerCooldownManager(500, TimeUnit.MILLISECONDS);
if (cooldowns.add(player)) { /* раз в полсекунды */ }
cooldowns.unregister();   // обязательно, если менеджер живёт вместе с тайлом/сущностью
```

### Валидация предметов «тот же самый»

```java
ItemInventoryValidator validator = new ItemInventoryValidator(stack);
validator.setSlotIndex(player.inventory.currentItem);
if (!validator.canInteractWith(player)) return;   // предмет подменили/сдублировали
```

## Поведение, на которое можно рассчитывать

* События уходят **только** плагинам из списка `plugins` и только включённым.
* Если инъекция в плагин защиты не удалась, а сам плагин включён, проверки работают
  fail-closed (регион считается защищённым) с `ERROR` в логе.
* Если плагин защиты выключен, его регионы не проверяются (предупреждение в логе).
* Bukkit-мир ищется по измерению, поэтому Нижний мир и Энд проверяются в своих мирах.
* В мире, где WorldGuard регионы выключены, приватных зон нет — проверка не падает и не
  считает такой мир целиком защищённым (одно `INFO` в логе).
* `EventUtils.cantBreak(player, bukkitWorld, x, y, z)` строит событие по указанному миру:
  нужен, когда игрок (фейковый) находится не в том мире, где ломается блок.
* Повторный `/reloadallconfigs` безопасен: конфиги перечитываются в тот же экземпляр,
  инъекции переиспользуются.

## Совместимость

Моды, собранные под `EventHelper-1.7.10-1.13.1.jar`, работают с новыми версиями без пересборки:
публичный API не сокращается, старые члены остаются с пометкой `@Deprecated` и делегируют в
новые методы. В частности:

* `InjectionManager.isPrivateMember/isPrivateOwner(Player, x, y, z)` — оставлены ради
  совместимости, мир берётся из игрока (правильнее передавать мир явно);
* `EventHelper.listeners` — публичный список обработчиков, как в базовой версии; события
  рассылаются по живым спискам, а из этого списка вызывается то, что мод добавил в него сам;
* `PluginInjection` — реализация, собранная под старое API (без мира), подхватывается через
  старые перегрузки (см. обработку `AbstractMethodError` в `InjectionManager`).

## Сборка

```bash
./gradlew setupCIWorkspace build     # jar'ы появятся в build/libs
```

CI (`.github/workflows/release.yml`) собирает мод на каждый тег `v*` и публикует релиз
с описанием, собранным из `release-notes/<тег>.md`; правила оформления — в `RELEASES.md`.

## Документация

| Файл | Что внутри |
| --- | --- |
| `ANALYSIS.md` | исходный разбор дефектов версии `1.7.10-1.13.1` |
| `FIXES.md` | карта исправлений `v1` и чек-лист приёмки на живом сервере |
| `AUDIT-v2.md` … `AUDIT-v11.md` | последующие проходы аудита: что найдено и как исправлено |
| `RELEASES.md` | как оформляются релизы |

## Лицензия

GPL-3.0, см. `LICENSE`. Оригинальный мод — GamerForea.
