package com.gamerforea.eventhelper.inject;

import com.gamerforea.eventhelper.EventHelper;
import com.gamerforea.eventhelper.inject.gpp.GPPInjection;
import com.gamerforea.eventhelper.inject.wg.WGInjection;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class InjectionManager
{
	// Читается в горячем пути (проверка на каждый блок взрыва), меняется только в init/reset:
	// CopyOnWriteArrayList даёт итерацию без блокировки и без ConcurrentModificationException.
	private static final List<PluginInjection> injections = new CopyOnWriteArrayList<>();

	private static volatile boolean initialized;
	private static volatile boolean failed;

	public static synchronized void init()
	{
		injections.clear();
		failed = false;

		try
		{
			initInjection("WorldGuard", WGInjection.getInjection());
			initInjection("GriefPreventionPlus", GPPInjection.getInjection());
		}
		catch (Throwable throwable)
		{
			// Исключение здесь (например, Bukkit ещё не поднялся) раньше оставляло менеджер
			// в состоянии "не инициализирован" - это fail-open: проверки разрешают всё.
			// Кроме того, исключение уходило в FMLServerStartedEvent и роняло старт сервера.
			failed = true;
			EventHelper.LOGGER.error("Failed initializing region protection hooks", throwable);
		}
		finally
		{
			initialized = true;
		}

		if (failed)
			EventHelper.LOGGER.error("Region protection is not hooked: checks work fail-closed and deny actions in protected areas!");
		else if (injections.isEmpty())
			EventHelper.LOGGER.warn("No protection plugins hooked: region checks are unavailable");
	}

	/**
	 * Сбрасывает состояние проверок (используется, когда pluginHooking выключили в конфиге
	 * и перечитали настройки командой /reloadallconfigs).
	 */
	public static synchronized void reset()
	{
		injections.clear();
		initialized = false;
		failed = false;
	}

	@Nullable
	private static Plugin findPlugin(String pluginName)
	{
		PluginManager manager = Bukkit.getPluginManager();
		// Bukkit может быть ещё не готов (мод вызвал init() слишком рано).
		return manager == null ? null : manager.getPlugin(pluginName);
	}

	private static void initInjection(String pluginName, PluginInjection injection)
	{
		if (injection != null)
		{
			injections.add(injection);
			return;
		}

		Plugin plugin = findPlugin(pluginName);
		if (plugin == null)
			return;

		if (!plugin.isEnabled())
		{
			// Плагин установлен, но выключен: он регионы не защищает, поэтому и проверять нечего.
			// Раньше это переводило всю проверку в fail-closed и запрещало модам всё.
			EventHelper.LOGGER.warn("Plugin {} is installed but disabled: its regions are not checked", pluginName);
			return;
		}

		// Плагин включён, но заинжектить его не удалось: молча отключать защиту нельзя.
		failed = true;
		EventHelper.LOGGER.error("Failed to hook into {}: region protection through this plugin is DISABLED", pluginName);
	}

	/**
	 * @return true, если {@link #init()} выполнялся (проверки регионов включены в конфиге)
	 */
	public static boolean isInitialized()
	{
		return initialized;
	}

	/**
	 * @return true, если проверки регионов включены, но заинжектить плагины защиты не удалось
	 */
	public static boolean isFailed()
	{
		return failed;
	}

	public static boolean isInPrivate(@Nullable World world, int x, int y, int z)
	{
		if (!initialized)
			return false;
		if (failed || world == null)
			return true;

		for (PluginInjection inj : injections)
		{
			if (inj.isInPrivate(world, x, y, z))
				return true;
		}
		return false;
	}

	public static boolean isPrivateMember(@Nullable World world, @Nonnull Player player, int x, int y, int z)
	{
		return isPrivateAllow(world, player, x, y, z, true);
	}

	public static boolean isPrivateOwner(@Nullable World world, @Nonnull Player player, int x, int y, int z)
	{
		return isPrivateAllow(world, player, x, y, z, false);
	}

	/**
	 * @deprecated оставлено для двоичной совместимости с 1.7.10-1.13.1: тогда мир не
	 * передавался и брался из игрока. Используйте {@link #isPrivateMember(World, Player, int, int, int)}.
	 */
	@Deprecated
	public static boolean isPrivateMember(@Nonnull Player player, int x, int y, int z)
	{
		if (player == null)
			return false;

		return isPrivateMember(player.getWorld(), player, x, y, z);
	}

	/**
	 * @deprecated см. {@link #isPrivateMember(Player, int, int, int)}
	 */
	@Deprecated
	public static boolean isPrivateOwner(@Nonnull Player player, int x, int y, int z)
	{
		if (player == null)
			return false;

		return isPrivateOwner(player.getWorld(), player, x, y, z);
	}

	/**
	 * Спрашивает только те плагины, которые считают это место приватным.
	 *
	 * <p>Раньше "приватность" комбинировалась через OR, а права - через AND, из-за чего при
	 * одновременно установленных WorldGuard и GriefPreventionPlus ответ почти всегда был false
	 * (WG считает владельцем в незащищённой зоне, GPP - нет).</p>
	 */
	private static boolean isPrivateAllow(@Nullable World world, @Nonnull Player player, int x, int y, int z, boolean member)
	{
		if (!initialized)
			return true;
		if (failed || world == null)
			return false;

		for (PluginInjection inj : injections)
		{
			if (!inj.isInPrivate(world, x, y, z))
				continue;

			if (!isAllowed(inj, world, player, x, y, z, member))
				return false;
		}
		return true;
	}

	/**
	 * Спрашивает инъекцию, может ли игрок действовать в этом привате.
	 *
	 * <p>Инъекция может быть собрана под 1.7.10-1.13.1, где мир не передавался: тогда вызов
	 * нового метода даёт {@link AbstractMethodError}, и мы переходим на старый вариант (мир
	 * берётся из игрока), чтобы мод не падал целиком.</p>
	 */
	private static boolean isAllowed(PluginInjection inj, World world, Player player, int x, int y, int z, boolean member)
	{
		try
		{
			return member ? inj.isPrivateMember(world, player, x, y, z) : inj.isPrivateOwner(world, player, x, y, z);
		}
		catch (AbstractMethodError error)
		{
			EventHelper.LOGGER.warn("Injection {} implements the old PluginInjection API without the world argument, using the player's world", inj.getClass().getName());
			return member ? inj.isPrivateMember(player, x, y, z) : inj.isPrivateOwner(player, x, y, z);
		}
	}
}
