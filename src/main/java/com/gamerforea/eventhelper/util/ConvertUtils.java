package com.gamerforea.eventhelper.util;

import com.gamerforea.eventhelper.EventHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraft.world.storage.WorldInfo;
import net.minecraftforge.common.util.ForgeDirection;
import org.bukkit.Bukkit;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class ConvertUtils
{
	private static final Set<Integer> WARNED_DIMENSIONS = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
	private static final Set<Integer> WARNED_MISSING_WORLDS = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
	/**
	 * Кэш «измерение -> имя Bukkit-мира»: поиск выполняется один раз на измерение,
	 * а не в каждом вызове из горячего пути (проверки ломания блоков, взрывы).
	 */
	private static final Map<Integer, String> DIMENSION_WORLDS = new ConcurrentHashMap<>();
	private static final int UNKNOWN_DIMENSION = Integer.MIN_VALUE;
	// Маркер "handle получить не удалось": не пустое значение и не настоящий мир,
	// поэтому по нему нельзя ни подтвердить, ни опровергнуть совпадение миров.
	private static final Object HANDLE_UNAVAILABLE = new Object();

	private static volatile Method getBukkitEntity;
	private static volatile Method asCraftMirror;
	private static volatile Method getHandle;
	private static volatile boolean initialized;
	private static volatile String usedCraftPackage;
	private static volatile String failedCraftPackage;
	private static volatile IllegalStateException failure;

	public static org.bukkit.entity.Entity toBukkitEntity(Entity entity) throws Exception
	{
		if (entity == null)
			return null;

		return (org.bukkit.entity.Entity) entityMethod().invoke(entity);
	}

	public static Player toBukkitEntity(EntityPlayer player) throws Exception
	{
		if (player == null)
			return null;

		return (Player) entityMethod().invoke(player);
	}

	/**
	 * Возвращает Bukkit-мир, соответствующий этому измерению, либо {@code null}, если такого
	 * мира нет (тогда все потребители работают fail-closed).
	 *
	 * <p>Имя мира брать из {@code getWorldInfo().getWorldName()} нельзя: в 1.7.10 Нижний мир
	 * и Энд создаются с тем же именем level.dat, что и обычный мир, поэтому для них возвращался
	 * <b>оверворлд</b> — проверки регионов и Bukkit-события уходили в чужой мир (обход защиты).
	 * Теперь мир ищется по {@code provider.dimensionId}, а имя используется только как фолбэк.</p>
	 */
	@Nullable
	public static org.bukkit.World toBukkitWorld(World world)
	{
		if (world == null)
			return null;

		int dimension = world.provider.dimensionId;

		String cachedName = DIMENSION_WORLDS.get(dimension);
		if (cachedName != null)
		{
			org.bukkit.World cached = getWorld(cachedName);
			if (cached != null)
			{
				// По имени возвращается только тот мир, чьим NMS-миром является именно
				// этот мир. Раньше сверялось только имя: мир, пересозданный после выгрузки
				// под тем же именем (другой объект, возможно, другое измерение), попадал
				// в кэш, и проверки регионов уходили в чужой мир. Если handle недоступен
				// (вариант сервера без CraftWorld#getHandle), верим кэшу по имени, как раньше.
				Object handle = handleOf(cached);
				if (handle == HANDLE_UNAVAILABLE || handle == world)
					return cached;
			}

			// Мир выгрузили/переименовали - разрешаем заново.
			DIMENSION_WORLDS.remove(dimension, cachedName);
		}

		org.bukkit.World bukkitWorld = resolveBukkitWorld(world, dimension);
		if (bukkitWorld != null)
		{
			// Кэшируется только мир, который действительно относится к этому измерению.
			// Фолбэк по имени (resolveBukkitWorld его возвращает, когда совпадение по
			// измерению не нашлось) в кэш класть нельзя: на сервере без доступного
			// CraftWorld#getHandle сверки на чтении кэша нет, и чужой мир остался бы
			// ответом для этого измерения навсегда, даже когда настоящий мир загрузится.
			if (handleOf(bukkitWorld) == world || dimensionOf(bukkitWorld) == dimension)
				DIMENSION_WORLDS.put(dimension, bukkitWorld.getName());
			return bukkitWorld;
		}

		String worldName = worldInfoName(world);
		// Ключ - измерение, а не имя мира: getWorldInfo().getWorldName() возвращает имя
		// level.dat, одинаковое для всех измерений сервера, поэтому ошибка печаталась только
		// для первого ненайденного мира, а остальные измерения блокировались молча.
		if (WARNED_MISSING_WORLDS.add(dimension))
			EventHelper.LOGGER.error("Bukkit world '{}' (dimension {}) not found: region checks and Bukkit events are blocked for it (fail-closed)", worldName, dimension);

		return null;
	}

	@Nullable
	private static org.bukkit.World resolveBukkitWorld(@Nonnull World world, int dimension)
	{
		String worldName = worldInfoName(world);
		org.bukkit.World byName = getWorld(worldName);
		if (byName != null && dimensionOf(byName) == dimension)
			return byName;

		for (org.bukkit.World candidate : getWorlds())
		{
			if (dimensionOf(candidate) == dimension)
				return candidate;
		}

		if (byName != null && WARNED_DIMENSIONS.add(dimension))
			EventHelper.LOGGER.warn("Bukkit world for dimension {} not found, falling back to the world named '{}': region checks may use the wrong world", dimension, worldName);

		return byName;
	}

	@Nullable
	private static String worldInfoName(@Nonnull World world)
	{
		WorldInfo info = world.getWorldInfo();
		return info == null ? null : info.getWorldName();
	}

	/**
	 * Измерение Bukkit-мира. Отдельного API в 1.7.10 нет, поэтому берётся NMS-мир
	 * через {@code CraftWorld#getHandle()}.
	 */
	private static int dimensionOf(@Nonnull org.bukkit.World bukkitWorld)
	{
		Object handle = handleOf(bukkitWorld);
		return handle instanceof World ? ((World) handle).provider.dimensionId : UNKNOWN_DIMENSION;
	}

	/**
	 * NMS-мир Bukkit-мира либо {@link #HANDLE_UNAVAILABLE}, если {@code CraftWorld#getHandle()}
	 * недоступен или выбросил исключение.
	 */
	@Nonnull
	private static Object handleOf(@Nonnull org.bukkit.World bukkitWorld)
	{
		try
		{
			Method method = handleMethod(bukkitWorld);
			if (method == null)
				return HANDLE_UNAVAILABLE;

			Object handle = method.invoke(bukkitWorld);
			return handle != null ? handle : HANDLE_UNAVAILABLE;
		}
		catch (Throwable throwable)
		{
			return HANDLE_UNAVAILABLE;
		}
	}

	@Nullable
	private static Method handleMethod(@Nonnull org.bukkit.World bukkitWorld)
	{
		Method method = getHandle;
		if (method != null)
			return method;

		try
		{
			method = bukkitWorld.getClass().getMethod("getHandle");
			method.setAccessible(true);
			getHandle = method;
			return method;
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed resolving CraftWorld#getHandle: worlds are resolved by name");
			return null;
		}
	}

	@Nullable
	private static org.bukkit.World getWorld(@Nullable String name)
	{
		if (name == null)
			return null;

		try
		{
			return Bukkit.getWorld(name);
		}
		catch (Throwable throwable)
		{
			// Сервер ещё не поднялся: Bukkit.getServer() == null.
			return null;
		}
	}

	@Nonnull
	private static List<org.bukkit.World> getWorlds()
	{
		try
		{
			return Bukkit.getWorlds();
		}
		catch (Throwable throwable)
		{
			return Collections.emptyList();
		}
	}

	public static org.bukkit.inventory.ItemStack toBukkitItemStackMirror(ItemStack stack) throws Exception
	{
		// Пустая рука - легальный null (EventUtils.cantInteract принимает @Nullable stack):
		// не полагаемся на то, что реализация CraftItemStack обработает null сама.
		if (stack == null)
			return null;

		return (org.bukkit.inventory.ItemStack) mirrorMethod().invoke(null, stack);
	}

	public static BlockFace toBukkitFace(ForgeDirection direction)
	{
		switch (direction)
		{
			case DOWN:
				return BlockFace.DOWN;
			case UP:
				return BlockFace.UP;
			case NORTH:
				return BlockFace.NORTH;
			case SOUTH:
				return BlockFace.SOUTH;
			case WEST:
				return BlockFace.WEST;
			case EAST:
				return BlockFace.EAST;
			case UNKNOWN:
				return BlockFace.SELF;
			default:
				return BlockFace.SELF;
		}
	}

	private static Method entityMethod()
	{
		init();
		return getBukkitEntity;
	}

	private static Method mirrorMethod()
	{
		init();
		return asCraftMirror;
	}

	/**
	 * Ленивая инициализация вместо статического блока: раньше любая ошибка (сервер без
	 * Cauldron, неверный craftPackage) навсегда ломала класс с NoClassDefFoundError.
	 * Теперь исключение содержит причину, а при смене craftPackage хуки пересобираются.
	 */
	private static synchronized void init()
	{
		String craftPackage = EventHelper.craftPackage;
		if (initialized && craftPackage != null && craftPackage.equals(usedCraftPackage))
			return;

		// Ошибка рефлексии с тем же craftPackage уже известна: не тратим время на повторную
		// попытку в горячем пути (проверки ломания блоков, взрывы), бросаем закэшированную.
		IllegalStateException cached = failure;
		if (cached != null && craftPackage != null && craftPackage.equals(failedCraftPackage))
			throw cached;

		initialized = false;
		try
		{
			Method entityMethod = Entity.class.getDeclaredMethod("getBukkitEntity");
			entityMethod.setAccessible(true);

			Method mirrorMethod = CraftUtils.getCraftClass("inventory.CraftItemStack").getDeclaredMethod("asCraftMirror", ItemStack.class);
			mirrorMethod.setAccessible(true);

			getBukkitEntity = entityMethod;
			asCraftMirror = mirrorMethod;
			usedCraftPackage = craftPackage;
			failure = null;
			failedCraftPackage = null;
			initialized = true;
		}
		catch (Throwable throwable)
		{
			IllegalStateException error = new IllegalStateException("Failed hooking CraftBukkit methods (craftPackage = " + craftPackage + ')', throwable);
			failure = error;
			failedCraftPackage = craftPackage;
			throw error;
		}
	}
}
