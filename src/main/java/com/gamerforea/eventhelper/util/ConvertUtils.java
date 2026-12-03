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
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;

public final class ConvertUtils
{
	// EH-16: ленивая инициализация вместо падения в статическом инициализаторе
	private static volatile boolean initialized;
	private static MethodHandle getBukkitEntity;
	private static MethodHandle asCraftMirror;
	// EH-01: прямой мост World -> CraftWorld (есть в Cauldron/Thermos/Crucible/HaswellCore)
	private static MethodHandle worldGetWorld;

	public static boolean isAvailable()
	{
		init();
		return getBukkitEntity != null;
	}

	private static void init()
	{
		if (initialized)
			return;

		synchronized (ConvertUtils.class)
		{
			if (initialized)
				return;

			try
			{
				MethodHandles.Lookup lookup = MethodHandles.lookup();

				Method entityMethod = Entity.class.getDeclaredMethod("getBukkitEntity");
				entityMethod.setAccessible(true);
				getBukkitEntity = lookup.unreflect(entityMethod);

				Method mirrorMethod = CraftUtils.getCraftClass("inventory.CraftItemStack").getDeclaredMethod("asCraftMirror", ItemStack.class);
				mirrorMethod.setAccessible(true);
				asCraftMirror = lookup.unreflect(mirrorMethod);

				try
				{
					Method worldMethod = World.class.getMethod("getWorld");
					if (org.bukkit.World.class.isAssignableFrom(worldMethod.getReturnType()))
						worldGetWorld = lookup.unreflect(worldMethod);
				}
				catch (Throwable ignored)
				{
					// Чистый Forge: метода нет, остаётся поиск мира по имени
				}
			}
			catch (Throwable throwable)
			{
				getBukkitEntity = null;
				asCraftMirror = null;
				EventHelper.error(throwable, "Failed hooking CraftBukkit methods, Bukkit bridge is unavailable!");
			}
			finally
			{
				initialized = true;
			}
		}
	}

	public static void resetCache()
	{
		synchronized (ConvertUtils.class)
		{
			CraftUtils.clearCache();
			initialized = false;
			getBukkitEntity = null;
			asCraftMirror = null;
			worldGetWorld = null;
		}
	}

	public static org.bukkit.entity.Entity toBukkitEntity(Entity entity) throws Exception
	{
		init();
		MethodHandle handle = getBukkitEntity;
		if (handle == null)
			throw new IllegalStateException("CraftBukkit bridge is not available");

		try
		{
			return (org.bukkit.entity.Entity) handle.invoke(entity);
		}
		catch (Throwable throwable)
		{
			throw asException(throwable);
		}
	}

	public static Player toBukkitEntity(EntityPlayer player) throws Exception
	{
		return (Player) toBukkitEntity((Entity) player);
	}

	/**
	 * EH-01: мир берётся напрямую из NMS-мира, а не подбирается по имени сохранения.
	 * Возвращает null, если мир не удалось определить (вызывающий обязан это проверить).
	 */
	@Nullable
	public static org.bukkit.World toBukkitWorld(@Nullable World world)
	{
		if (world == null)
			return null;

		init();
		MethodHandle handle = worldGetWorld;
		if (handle != null)
		{
			try
			{
				org.bukkit.World bukkitWorld = (org.bukkit.World) handle.invoke(world);
				if (bukkitWorld != null)
					return bukkitWorld;
			}
			catch (Throwable ignored)
			{
				// Падаем в fallback ниже
			}
		}

		try
		{
			org.bukkit.World bukkitWorld = Bukkit.getWorld(world.getWorldInfo().getWorldName());
			if (bukkitWorld == null)
				bukkitWorld = Bukkit.getWorld("DIM" + world.provider.dimensionId);
			return bukkitWorld;
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed resolving Bukkit world for {}", worldName(world));
			return null;
		}
	}

	/**
	 * EH-18: безопасное имя мира для логов, не бросает NPE при null.
	 */
	public static String worldName(@Nullable World world)
	{
		if (world == null)
			return "null";
		try
		{
			return world.getWorldInfo().getWorldName() + " (dim " + world.provider.dimensionId + ')';
		}
		catch (Throwable ignored)
		{
			return String.valueOf(world);
		}
	}

	public static org.bukkit.inventory.ItemStack toBukkitItemStackMirror(ItemStack stack) throws Exception
	{
		init();
		MethodHandle handle = asCraftMirror;
		if (handle == null)
			throw new IllegalStateException("CraftBukkit bridge is not available");

		try
		{
			return (org.bukkit.inventory.ItemStack) handle.invoke(stack);
		}
		catch (Throwable throwable)
		{
			throw asException(throwable);
		}
	}

	private static Exception asException(Throwable throwable)
	{
		return throwable instanceof Exception ? (Exception) throwable : new Exception(throwable);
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
}
