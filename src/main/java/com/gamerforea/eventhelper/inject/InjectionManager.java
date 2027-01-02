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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

public final class InjectionManager
{
	// Читается в горячем пути (проверка на каждый блок взрыва), меняется только в init/reset:
	// список публикуется целой ссылкой, поэтому читатель видит либо старый набор, либо новый.
	// Раньше набор чистился и заполнялся на месте: во время /reloadallconfigs проверка видела
	// пустой список и разрешала всё - то есть защита регионов исчезала на время перезагрузки.
	private static volatile List<PluginInjection> injections = Collections.emptyList();

	private static volatile boolean initialized;
	private static volatile boolean failed;

	public static synchronized void init()
	{
		failed = false;
		List<PluginInjection> hooks = new ArrayList<>(2);

		if (Bukkit.getPluginManager() == null)
		{
			// Bukkit ещё не поднялся: про защитные плагины ничего не известно. Не выдаём
			// это за "плагинов нет" - иначе администратор ищет причину не в том месте.
			// И это не "успешно инициализировано без плагинов": пустой набор при
			// failed = false означал бы fail-open (isInPrivate = false, разрешить всё),
			// поэтому неизвестное состояние помечается как отказ - проверки работают
			// fail-closed до запуска Bukkit и следующего /reloadallconfigs.
			failed = true;
			EventHelper.LOGGER.error("Bukkit plugin manager is not available: protection plugins cannot be hooked yet, run /reloadallconfigs after the server is fully started");
		}
		else
		{
			try
			{
				if (initInjection(hooks, "WorldGuard", WGInjection::getInjection))
					failed = true;
				if (initInjection(hooks, "GriefPreventionPlus", GPPInjection::getInjection))
					failed = true;
			}
			catch (Throwable throwable)
			{
				// Исключение здесь (например, Bukkit ещё не поднялся) раньше оставляло менеджер
				// в состоянии "не инициализирован" - это fail-open: проверки разрешают всё.
				// Кроме того, исключение уходило в FMLServerStartedEvent и роняло старт сервера.
				failed = true;
				EventHelper.LOGGER.error("Failed initializing region protection hooks", throwable);
			}
		}

		// Порядок важен: сначала публикуется набор и флаг отказа, и только потом "инициализирован".
		// Иначе читатель увидел бы initialized = true рядом с ещё пустым списком инъекций.
		injections = hooks;
		initialized = true;

		if (failed)
			EventHelper.LOGGER.error("Region protection is not hooked: checks work fail-closed and deny actions in protected areas!");
		else if (hooks.isEmpty())
			EventHelper.LOGGER.warn("No protection plugins hooked: region checks are unavailable");
	}

	/**
	 * Сбрасывает состояние проверок (используется, когда pluginHooking выключили в конфиге
	 * и перечитали настройки командой /reloadallconfigs).
	 */
	public static synchronized void reset()
	{
		injections = Collections.emptyList();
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

	/**
	 * Заводит инъекцию в набор.
	 *
	 * @return true, если плагин установлен и включён, но заинжектить его не удалось
	 */
	private static boolean initInjection(List<PluginInjection> hooks, String pluginName, Supplier<PluginInjection> injectionSupplier)
	{
		Plugin plugin = findPlugin(pluginName);
		if (plugin == null)
			return false;

		if (!plugin.isEnabled())
		{
			// Плагин установлен, но выключен: он регионы не защищает, поэтому и проверять нечего.
			// Раньше это переводило всю проверку в fail-closed и запрещало модам всё.
			// Созданную инъекцию при этом не заводим: у выключенного плагина его объекты
			// состояния (менеджер WG, datastore GPP) могут отсутствовать или быть старыми,
			// и проверки вели себя непредсказуемо (исключение = fail-closed у InjectionManager
			// против "регионов нет" у WG) вместо честного "плагин не участвует".
			EventHelper.LOGGER.warn("Plugin {} is installed but disabled: its regions are not checked", pluginName);
			return false;
		}

		PluginInjection injection = injectionSupplier.get();
		if (injection != null)
		{
			hooks.add(injection);
			return false;
		}

		// Плагин включён, но заинжектить его не удалось: молча отключать защиту нельзя.
		EventHelper.LOGGER.error("Failed to hook into {}: region protection through this plugin is DISABLED", pluginName);
		return true;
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
			try
			{
				if (inj.isInPrivate(world, x, y, z))
					return true;
			}
			catch (Throwable throwable)
			{
				// Плагин защиты не ответил. Раньше исключение уходило наружу: EventUtils
				// превращал его в "место приватное", а прямой вызов из мода - в падение
				// проверки (и, у плохого вызывающего, в разрешение действия).
				logInjectionError(throwable, inj, "isInPrivate");
				return true;
			}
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
			try
			{
				if (!inj.isInPrivate(world, x, y, z))
					continue;
			}
			catch (Throwable throwable)
			{
				// Не знаем, приватное ли место: отвечаем "нельзя" (fail-closed).
				logInjectionError(throwable, inj, "isInPrivate");
				return false;
			}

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
			try
			{
				return member ? inj.isPrivateMember(player, x, y, z) : inj.isPrivateOwner(player, x, y, z);
			}
			catch (Throwable throwable)
			{
				logInjectionError(throwable, inj, member ? "isPrivateMember" : "isPrivateOwner");
				return false;
			}
		}
		catch (Throwable throwable)
		{
			// Плагин защиты не смог ответить: действие запрещается (fail-closed), а не
			// превращается в исключение, которое мод может истолковать как "можно".
			logInjectionError(throwable, inj, member ? "isPrivateMember" : "isPrivateOwner");
			return false;
		}
	}

	/**
	 * Сообщение об ошибке инъекции не чаще одного раза в несколько секунд на сообщение:
	 * проверки вызываются на каждый блок взрыва, и упавший плагин залил бы лог.
	 */
	private static void logInjectionError(Throwable throwable, PluginInjection inj, String method)
	{
		EventHelper.error(throwable, "Failed protection plugin check: [Injection: {}, Method: {}]", inj.getClass().getName(), method);
	}
}
