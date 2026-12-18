package com.gamerforea.eventhelper.inject;

import com.gamerforea.eventhelper.EventHelper;
import com.gamerforea.eventhelper.inject.gpp.GPPInjection;
import com.gamerforea.eventhelper.inject.wg.WGInjection;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;

import javax.annotation.Nullable;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class InjectionManager
{
	private static final List<PluginInjection> injections = new CopyOnWriteArrayList<>();
	// EH-04: плагин приватов установлен, но хук не удался -> запрет вместо разрешения
	private static volatile boolean degraded;
	private static volatile boolean enabled = true;

	public static void init()
	{
		init(EventHelper.pluginHooking);
	}

	public static synchronized void init(boolean hooking)
	{
		injections.clear();
		degraded = false;
		enabled = hooking;

		if (!hooking)
		{
			EventHelper.LOGGER.warn("Plugin hooking is disabled by config, region checks are unavailable");
			return;
		}

		PluginInjection wgInj = WGInjection.getInjection();
		if (wgInj != null)
			injections.add(wgInj);
		else if (Bukkit.getPluginManager().getPlugin("WorldGuard") != null)
			degraded = true;

		PluginInjection gppInj = GPPInjection.getInjection();
		if (gppInj != null)
			injections.add(gppInj);
		else if (Bukkit.getPluginManager().getPlugin("GriefPreventionPlus") != null)
			degraded = true;

		if (degraded)
			EventHelper.LOGGER.error("Protection plugin is present but hooking FAILED! Member/owner checks will DENY by default.");
		else if (injections.isEmpty())
			EventHelper.LOGGER.warn("No protection plugins hooked, region checks are unavailable");
		else
			EventHelper.LOGGER.info("Hooked {} protection plugin(s)", injections.size());
	}

	public static boolean isDegraded()
	{
		return degraded;
	}

	private static boolean noInjections()
	{
		// Приватов нет вовсе (или хукинг выключен в конфиге) -> не мешаем.
		// Плагин есть, но хук сломан -> запрещаем.
		return !degraded;
	}

	public static boolean isInPrivate(@Nullable World world, int x, int y, int z)
	{
		if (world == null || degraded)
			return true;
		for (PluginInjection inj : injections)
		{
			if (inj.isInPrivate(world, x, y, z))
				return true;
		}
		return false;
	}

	public static boolean isPrivateMember(Player player, int x, int y, int z)
	{
		return isPrivateMember(player, player.getWorld(), x, y, z);
	}

	public static boolean isPrivateMember(Player player, @Nullable World world, int x, int y, int z)
	{
		if (world == null || degraded)
			return false;
		if (injections.isEmpty())
			return noInjections();
		for (PluginInjection inj : injections)
		{
			if (!inj.isPrivateMember(player, world, x, y, z))
				return false;
		}
		return true;
	}

	public static boolean isPrivateOwner(Player player, int x, int y, int z)
	{
		return isPrivateOwner(player, player.getWorld(), x, y, z);
	}

	public static boolean isPrivateOwner(Player player, @Nullable World world, int x, int y, int z)
	{
		if (world == null || degraded)
			return false;
		if (injections.isEmpty())
			return noInjections();
		for (PluginInjection inj : injections)
		{
			if (!inj.isPrivateOwner(player, world, x, y, z))
				return false;
		}
		return true;
	}
}
