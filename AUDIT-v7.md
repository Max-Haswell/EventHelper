# Аудит кода EventHelper: седьмой проход (v7)

Фокус: диагностика отказов — что видит админ и мод, когда что-то настроено не так, и какие
«мелкие» ответы библиотеки на самом деле неверны. Плюс сверка документации с кодом и с самим
процессом выпуска.

Коммит с исправлениями: **`eb16f90`**. Синтаксис 51 файла — `javalang`, компиляция — сборка
CI на теге `v7` (см. `RELEASES.md`).

## Сводка

| # | Приоритет | Где | Что было не так |
| --- | --- | --- | --- |
| 1 | P2 | `util/CraftUtils` | `craftPackage` из конфига не нормализовался: опечатка (точка/косая черта/пробел) → `ClassNotFoundException` и запрет всех действий до перезапуска |
| 2 | P2 | `util/FastUtils` | `isOnline` сравнивал игроков через `equals` (для сущностей это сравнение ссылок) |
| 3 | P3 | `util/FastUtils` | `getServer()` возвращал `null` при `@Nonnull` → голый `NullPointerException` вместо объяснения |
| 4 | P3 | `util/EventUtils` | не сконвертировавшийся Bukkit-игрок уходил внутрь плагина (NPE в коде WorldGuard) |
| 5 | P3 | `util/ConvertUtils` | «Bukkit world not found» печаталось один раз на сервер, а не на измерение |
| 6 | P3 | `README.md`, `RELEASES.md` | README заявлял версию `v5`, а шаг 5 в `RELEASES.md` описывал удаление релиза, которого больше нет |

## Подробно

### 1. P2. Опечатка в `craftPackage` блокировала все проверки без внятной причины

`CraftUtils.getCraftClass` собирал имя класса конкатенацией:

```java
return Class.forName((EventHelper.craftPackage + '.' + name).replace("//", ".").replace('/', '.'));
```

Значение приходит из конфига, то есть его пишет живой человек. Обычные варианты —
`org.bukkit.craftbukkit.v1_7_R4/`, `...v1_7_R4.`, `...v1_7_R4 ` (пробел при копировании) — давали
имя `org.bukkit.craftbukkit.v1_7_R4..inventory.CraftItemStack`, `ClassNotFoundException` на первой
же проверке и, поскольку `ConvertUtils` кэширует неудачу до смены `craftPackage`, **полный запрет
всех действий модов до перезапуска сервера**. В логе при этом было только «Failed hooking
CraftBukkit methods», без указания на конфиг.

**Решение:** значение нормализуется (trim, `/` → `.`, удаление ведущих/замыкающих точек и
`..`), пустое значение даёт понятное сообщение с путём к конфигу, а не `ClassNotFoundException`
на имени `null.inventory.CraftItemStack`.

### 2. P2. `isOnline` сравнивал игроков по ссылке

```java
for (EntityPlayer playerOnline : (Iterable<EntityPlayer>) server.getConfigurationManager().playerEntityList)
    if (playerOnline.equals(player))
        return true;
```

`Entity` не переопределяет `equals`, то есть это сравнение ссылок: правильный ответ получал
только тот же самый объект. Мод, который получил игрока иначе (по UUID, из сохранения, через
обёртку), слышал «игрок оффлайн» и молча действовал от фейкового игрока — то есть проверки
прав шли не от того игрока.

**Решение:** сначала сравнение ссылок (быстрый путь), затем сравнение `getUniqueID()`;
`getConfigurationManager()` проверяется на `null`.

### 3. P3. `FastUtils.getServer()` возвращал `null` при `@Nonnull`

`getEntityWorld()` = `getServer().getEntityWorld()`; если сервер ещё не создан (клиентский поток,
очень ранний вызов), вместо объяснения получался `NullPointerException` из `getEntityWorld`.
Аннотация `@Nonnull` при этом врала.

**Решение:** явный `IllegalStateException` с текстом «фейкового игрока можно создать только на
сервере». Для вызывающего кода поведение то же (исключение), но причина видна в логе.

### 4. P3. Не сконвертировавшийся игрок уходил внутрь плагина

`EventUtils.isPrivateMember/isPrivateOwner` передавали результат `toBukkitEntity(player)` в
`InjectionManager` без проверки. Если конвертация вернула `null` (нестандартное ядро, сущность
без Bukkit-представления), `null` попадал в код плагина: `WorldGuardPlugin#wrapPlayer(null)` падал
с NPE **в своём стеке**, GPP отвечал «нельзя». Ответ оставался fail-closed, но в логе было
«Failed check private member» без причины.

**Решение:** `bPlayer == null` → сразу `false` (не участник/не владелец) без вызова плагина.

### 5. P3. Сообщение «Bukkit world not found» печаталось один раз на сервер

```java
String worldName = world.getWorldInfo().getWorldName();
if (WARNED_WORLDS.add(worldName))
    LOGGER.error("Bukkit world '{}' (dimension {}) not found: ...", worldName, dimension);
```

`getWorldInfo().getWorldName()` — это имя `level.dat`, **одинаковое для всех измерений** сервера.
Поэтому ошибка печаталась только для первого ненайденного измерения, а остальные блокировались
(fail-closed) молча: админ видел одну строку и не понимал, что у него отключены ещё три
измерения.

**Решение:** дедупликация по `dimensionId` (отдельный набор от того, что используется для
предупреждения о фолбэке по имени).

### 6. P3. Документация расходилась с кодом и с процессом

* `README.md` в строке состояния заявлял `Версия: **v5**`, хотя релизы `v6` (и этот) уже вышли:
  читатель считал, что скачивает старое.
* `RELEASES.md`, шаг 5, описывал «релиз на этом теге предварительно удаляется
  (`gh release delete … --cleanup-tag=false`), затем создаётся заново». С `v4` workflow так не
  делает: он **обновляет** существующий релиз (`gh release upload --clobber` + `gh release edit`),
  чтобы падение `gh release create` не оставляло сервер без релиза вовсе. Документ обещал
  поведение, которого нет.

**Решение:** версия в README обновлена, в `RELEASES.md` шаг 5 приведён к фактическому поведению
workflow и добавлен пункт «обновить строку версии в `README.md`» — теперь это часть выпуска, а не
напоминание.

## Что проверено и правки не потребовало

* **WG: глобальный регион.** `RegionManager#getApplicableRegions(Vector)` отдаёт `__global__`
  отдельным аргументом `RegionResultSet`, а `iterator()`/`isMemberOfAll`/`isOwnerOfAll` идут только
  по реальным регионам — значит `isMemberOfAll` не «ломается» из-за глобального региона, и
  `isInPrivate` его пропускает корректно.
* **GPP: `canBuild`, высота клейма** — см. `AUDIT-v6.md`: `getClaimAt(loc, false)` учитывает
  `claims_maxDepth`, `canBuild(Player)` = самый строгий вариант.
* **Аннотации конфигов** (`ConfigBoolean/Int/String/Enum/StringCollection/ItemBlockList/ClassSet`):
  значения по умолчанию корректны (`Integer.MIN_VALUE…MAX_VALUE`, `-Float.MAX_VALUE…MAX_VALUE`),
  `checkType`/`checkNotFinal` ловят неверное использование поля.
* **README: список API** сверен с исходниками — все упомянутые методы (`EventUtils.*`,
  `FakePlayerContainer`, `ModNexusFactory`, `ItemInventoryValidator`, кулдауны) существуют с теми
  же сигнатурами.

## Что осталось вне правок

- Живой Cauldron: взрывы, регионы в Нижнем мире/Энде, инъекции WG/GPP, WG с выключенными
  регионами, отсутствующий LoadBalancer, опечатка в `craftPackage` — по чек-листу `FIXES.md` §5.
