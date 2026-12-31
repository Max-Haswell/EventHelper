package com.gamerforea.eventhelper.inject;

import com.gamerforea.eventhelper.EventHelper;
import com.gamerforea.eventhelper.inject.gpp.GPPInjection;
import com.gamerforea.eventhelper.inject.wg.WGInjection;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public final class InjectionManager
{
	private static final List<PluginInjection> injections = new ArrayList<>();

	private static volatile boolean initialized;
	private static volatile boolean failed;

	public static synchronized void init()
	{
		injections.clear();
		failed = false;

		initInjection("WorldGuard", WGInjection.getInjection());
		initInjection("GriefPreventionPlus", GPPInjection.getInjection());

		initialized = true;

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

	private static void initInjection(String pluginName, PluginInjection injection)
	{
		if (injection != null)
		{
			injections.add(injection);
			return;
		}

		Plugin plugin = Bukkit.getPluginManager().getPlugin(pluginName);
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

			boolean allowed = member ? inj.isPrivateMember(world, player, x, y, z) : inj.isPrivateOwner(world, player, x, y, z);
			if (!allowed)
				return false;
		}
		return true;
	}
}
