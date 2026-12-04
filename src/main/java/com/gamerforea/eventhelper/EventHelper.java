package com.gamerforea.eventhelper;

import com.gamerforea.eventhelper.command.CommandReloadAllConfigs;
import com.gamerforea.eventhelper.compat.HaswellCoreCompat;
import com.gamerforea.eventhelper.config.Config;
import com.gamerforea.eventhelper.config.ConfigBoolean;
import com.gamerforea.eventhelper.config.ConfigString;
import com.gamerforea.eventhelper.config.ConfigStringCollection;
import com.gamerforea.eventhelper.config.ConfigUtils;
import com.gamerforea.eventhelper.config.PluginDefaults;
import com.gamerforea.eventhelper.inject.InjectionManager;
import com.gamerforea.eventhelper.network.ServerOnlyNetworkCheck;
import com.gamerforea.eventhelper.util.ConvertUtils;
import com.gamerforea.eventhelper.util.FastUtils;
import com.google.common.collect.Lists;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.Mod.EventHandler;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.network.NetworkCheckHandler;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import net.minecraftforge.common.config.Configuration;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.message.FormattedMessage;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredListener;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

@SideOnly(Side.SERVER)
@Mod(modid = "EventHelper", name = "EventHelper", version = "@VERSION@", acceptableRemoteVersions = "*")
@Config(name = "EventHelper")
public final class EventHelper
{
	public static final Logger LOGGER = LogManager.getLogger("EventHelper");
	public static final File cfgDir = new File(Loader.instance().getConfigDir(), "Events");

	/**
	 * @deprecated Оставьте поле для совместимости; диспетчеризация больше не использует
	 *             этот снимок (см. {@link #callEvent(Event)}).
	 */
	@Deprecated
	public static final List<RegisteredListener> listeners = Lists.newArrayList();

	@ConfigString(name = "craftPackage", comment = "CraftBukkit package (for reflection)", commentRu = "Пакет CraftBukkit для рефлексии. Обычно изменять не требуется; используется для доступа к классам CraftBukkit.")
	public static String craftPackage = "org.bukkit.craftbukkit.v1_7_R4";

	@ConfigBoolean(name = "explosions", comment = "Explosions enabled", commentRu = "Включить обработку взрывов модов через EventHelper.")
	public static boolean explosions = true;

	@ConfigBoolean(name = "debug", comment = "Debugging enabled", commentRu = "Включить подробные сообщения об ошибках EventHelper в логе сервера.")
	public static boolean debug = true;

	@ConfigBoolean(name = "pluginHooking", comment = "Hooking plugins (allow checking regions)", commentRu = "Включить прямые хуки плагинов приватов для проверки регионов (WorldGuard / GriefPreventionPlus).")
	public static boolean pluginHooking = true;

	@ConfigStringCollection(name = "plugins", comment = "Plugins for sending events", commentRu = "Плагины, которым EventHelper отправляет синтетические Bukkit-события для проверки действий. По умолчанию: WorldGuard и LWC.")
	public static Set<String> plugins = new LinkedHashSet<>(Arrays.asList(PluginDefaults.DEFAULT));

	// EH-05: кэш слушателей конкретного события вместо общего снимка всех слушателей плагина
	private static final Map<Class<?>, CachedListeners> LISTENER_CACHE = new ConcurrentHashMap<>();
	private static final RegisteredListener[] EMPTY_LISTENERS = new RegisteredListener[0];
	private static volatile Set<String> allowedPlugins = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

	private static final class CachedListeners
	{
		final RegisteredListener[] source;
		final RegisteredListener[] filtered;

		CachedListeners(RegisteredListener[] source, RegisteredListener[] filtered)
		{
			this.source = source;
			this.filtered = filtered;
		}
	}

	/**
	 * EventHelper — серверный мод-библиотека. Клиенту он не нужен и не должен
	 * требоваться при входе на сервер.
	 *
	 * <p>FML 1.7.10 в норме и так пропускает отсутствие мода на клиенте при
	 * {@code acceptableRemoteVersions = "*"}, но гибридные ядра и обёртки
	 * иногда проверяют список модов строже. Явный {@link NetworkCheckHandler}
	 * гарантирует: EventHelper никогда не отклоняет подключение из-за того,
	 * что на клиенте его нет или версия отличается.</p>
	 */
	@NetworkCheckHandler
	public static boolean checkModLists(Map<String, String> remoteVersions, Side side)
	{
		return ServerOnlyNetworkCheck.accept(remoteVersions, side);
	}

	@EventHandler
	public void onServerStart(FMLServerStartingEvent event)
	{
		event.registerServerCommand(new CommandReloadAllConfigs());
	}

	@EventHandler
	public final void serverStarted(FMLServerStartedEvent event)
	{
		// Обновляем только старый стандартный список; пользовательские настройки сохраняются.
		Configuration cfg = ConfigUtils.getConfig("EventHelper");
		PluginDefaults.migrate(cfg);

		// EH-20: главный конфиг читается через ConfigUtils и попадает в /reloadallconfigs
		ConfigUtils.readConfig(EventHelper.class);
		ConfigUtils.registerReloadHook(EventHelper.class, EventHelper::reload);
		applyConfig();
		FastUtils.registerWorldListener();
	}

	public static void reload()
	{
		applyConfig();
		LOGGER.info("EventHelper configuration reloaded");
	}

	private static void applyConfig()
	{
		Set<String> allowed = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		allowed.addAll(plugins);
		allowedPlugins = allowed;

		LISTENER_CACHE.clear();
		ConvertUtils.resetCache();
		HaswellCoreCompat.resetCache();

		synchronized (listeners)
		{
			listeners.clear();
			PluginManager plManager = Bukkit.getPluginManager();
			for (String plName : allowed)
			{
				Plugin plugin = plManager.getPlugin(plName);
				if (plugin == null)
					LOGGER.warn("Plugin {} not found!", plName);
				else
					listeners.addAll(HandlerList.getRegisteredListeners(plugin));
			}
		}

		InjectionManager.init(pluginHooking);
	}

	public static void callEvent(Event event)
	{
		// HC-08: если ядро поддерживает synthetic-пометку, зонд не попадает в Timings приватов.
		HaswellCoreCompat.markSynthetic(event);

		HandlerList handlers = event.getHandlers();
		if (handlers == null)
			return;

		// Массив пересоздаётся Bukkit только при регистрации/снятии слушателей,
		// поэтому сравнение ссылок - точный и дешёвый признак устаревания кэша.
		RegisteredListener[] all = handlers.getRegisteredListeners();
		Class<?> eventClass = event.getClass();
		CachedListeners cached = LISTENER_CACHE.get(eventClass);
		if (cached == null || cached.source != all)
		{
			Set<String> allowed = allowedPlugins;
			List<RegisteredListener> filtered = new ArrayList<>(4);
			for (RegisteredListener listener : all)
			{
				if (allowed.contains(listener.getPlugin().getName()) && HaswellCoreCompat.accepts(listener, event))
					filtered.add(listener);
			}
			cached = new CachedListeners(all, filtered.toArray(EMPTY_LISTENERS));
			LISTENER_CACHE.put(eventClass, cached);
		}

		for (RegisteredListener listener : cached.filtered)
		{
			if (!listener.getPlugin().isEnabled())
				continue;
			try
			{
				listener.callEvent(event);
			}
			catch (Throwable throwable)
			{
				if (debug)
					LOGGER.error("Failed event call", throwable);
			}
		}
	}

	public static void error(Throwable throwable, String message, Object... args)
	{
		if (debug)
			LOGGER.error(new FormattedMessage(message, args), throwable);
		else
			LOGGER.error(message, args);
	}
}
