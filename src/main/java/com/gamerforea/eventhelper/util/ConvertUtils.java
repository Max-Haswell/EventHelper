package com.gamerforea.eventhelper.util;

import com.gamerforea.eventhelper.EventHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import org.bukkit.Bukkit;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class ConvertUtils
{
	private static final Set<String> WARNED_WORLDS = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

	private static volatile Method getBukkitEntity;
	private static volatile Method asCraftMirror;
	private static volatile boolean initialized;
	private static volatile String usedCraftPackage;
	private static volatile String failedCraftPackage;
	private static volatile IllegalStateException failure;

	public static org.bukkit.entity.Entity toBukkitEntity(Entity entity) throws Exception
	{
		return (org.bukkit.entity.Entity) entityMethod().invoke(entity);
	}

	public static Player toBukkitEntity(EntityPlayer player) throws Exception
	{
		return (Player) entityMethod().invoke(player);
	}

	@Nullable
	public static org.bukkit.World toBukkitWorld(World world)
	{
		if (world == null)
			return null;

		String worldName = world.getWorldInfo().getWorldName();
		org.bukkit.World bukkitWorld = Bukkit.getWorld(worldName);
		if (bukkitWorld == null && WARNED_WORLDS.add(worldName))
			EventHelper.LOGGER.error("Bukkit world '{}' not found: region checks and Bukkit events are blocked for it (fail-closed)", worldName);

		return bukkitWorld;
	}

	public static org.bukkit.inventory.ItemStack toBukkitItemStackMirror(ItemStack stack) throws Exception
	{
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
