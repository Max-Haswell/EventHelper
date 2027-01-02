package com.gamerforea.eventhelper;

import com.gamerforea.eventhelper.command.CommandReloadAllConfigs;
import com.gamerforea.eventhelper.config.ConfigUtils;
import com.gamerforea.eventhelper.inject.InjectionManager;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.Mod.EventHandler;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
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
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nullable;

import static net.minecraftforge.common.config.Configuration.CATEGORY_GENERAL;

@Mod(modid = "EventHelper", name = "EventHelper", version = "@VERSION@", acceptableRemoteVersions = "*")
public final class EventHelper
{
	public static final Logger LOGGER = LogManager.getLogger("EventHelper");
	public static final String CORE_CONFIG_NAME = "EventHelper";
	public static final File cfgDir = new File(Loader.instance().getConfigDir(), "Events");

	/**
	 * Публичный список обработчиков, по которому рассылались события в 1.7.10-1.13.1.
	 *
	 * <p>Сейчас события уходят по живым спискам обработчиков самого события (см.
	 * {@link #callEvent(Event)}), а этот набор оставлен ради двоичной совместимости: моды
	 * могли читать его и добавлять в него свои {@link RegisteredListener}. Всё, что здесь
	 * оказалось не из нашей выборки, по-прежнему вызывается.</p>
	 *
	 * @deprecated регистрируйте обработчики средствами Bukkit
	 */
	@Deprecated
	public static final List<RegisteredListener> listeners = new CopyOnWriteArrayList<>();

	// Обработчики, которые в listeners положили мы сами (снимок для старых читателей):
	// их вызывает обычная рассылка, поэтому в callEvent они пропускаются.
	private static final Set<RegisteredListener> SNAPSHOT_LISTENERS = Collections.newSetFromMap(new ConcurrentHashMap<RegisteredListener, Boolean>());

	private static final String[] DEFAULT_PLUGINS = { "WorldGuard", "GriefPreventionPlus" };
	// Публикуется целиком (новый набор вместо очистки старого), читается в горячем пути
	// на каждое событие - поэтому volatile-ссылка, а не синхронизированная коллекция.
	private static volatile Set<String> hookPlugins = Collections.emptySet();
	private static final Map<String, ErrorLogState> ERROR_LOG_STATES = new ConcurrentHashMap<>();
	private static final long ERROR_LOG_INTERVAL_MS = 5000L;
	// Потолок карты троттлинга: ключи - шаблоны сообщений, у библиотеки их несколько
	// десятков, но error() публичный, и вызовы с уникальными сообщениями (координаты
	// в самой строке) иначе росли бы в карте до конца жизни сервера.
	private static final int MAX_ERROR_LOG_STATES = 1024;

	public static volatile String craftPackage = "org.bukkit.craftbukkit.v1_7_R4";
	public static volatile boolean explosions = true;
	public static volatile boolean debug = true;

	@EventHandler
	public void preInit(FMLPreInitializationEvent event)
	{
		// craftPackage нужен как можно раньше: ConvertUtils инициализируется при первом обращении.
		reloadCoreConfig();
	}

	@EventHandler
	public void onServerStart(FMLServerStartingEvent event)
	{
		event.registerServerCommand(new CommandReloadAllConfigs());
	}

	@EventHandler
	public final void serverStarted(FMLServerStartedEvent event)
	{
		applyPluginHooks();
	}

	/**
	 * Применяет настройки plugins/pluginHooking и поднимает инъекции плагинов защиты.
	 *
	 * <p>Вынесено из {@link FMLServerStartedEvent}: раньше эти настройки читались только при
	 * старте сервера, поэтому {@code /reloadallconfigs} рапортовал об успехе, а список плагинов
	 * и хук регионов оставались прежними вплоть до перезапуска.</p>
	 */
	public static void applyPluginHooks()
	{
		Configuration cfg = ConfigUtils.getConfig(CORE_CONFIG_NAME);
		String c = CATEGORY_GENERAL;
		String[] plugins = cfg.getStringList("plugins", c, DEFAULT_PLUGINS, "Plugins for sending events");
		boolean pluginHooking = cfg.getBoolean("pluginHooking", c, true, "Hooking plugins (allow checking regions)");
		applyCoreConfig(cfg);
		cfg.save();

		// Инъекции применяются до работы с менеджером плагинов: раньше здесь был ранний
		// return, и при недоступном Bukkit настройка pluginHooking не применялась вовсе.
		// Инъекции при этом оставались прежними (или отсутствовали), а isInPrivate/isPrivateAllow
		// разрешали всё - то есть защита регионов молча выключалась до перезапуска сервера.
		if (pluginHooking)
			InjectionManager.init();
		else
			InjectionManager.reset();

		PluginManager plManager = Bukkit.getPluginManager();
		if (plManager == null)
		{
			// Прежний набор не трогаем: стирать его нельзя, иначе события перестанут
			// уходить плагинам защиты и действия в приватах начнут проходить.
			LOGGER.warn("Bukkit plugin manager is not available: the previous plugin list is kept");
			return;
		}

		// Снимок прошлого прогона снимается: плагины, перезагруженные между вызовами
		// /reloadallconfigs, оставляли в публичном списке обработчики уже выброшенных
		// объектов, и список рос с каждым вызовом. Записи, добавленные модами, остаются.
		resetLegacyListeners();

		// Набор собирается отдельно и подменяется одной ссылкой. Раньше он чистился и
		// заполнялся заново, и действие, попавшее в это окно (например, во время
		// /reloadallconfigs), не уходило ни одному плагину - то есть защита региона
		// вообще не видела BlockBreakEvent.
		Set<String> hooks = new HashSet<>(plugins.length);
		for (String plName : plugins)
		{
			Plugin plugin = plManager.getPlugin(plName);
			if (plugin == null)
				LOGGER.warn("Plugin {} not found!", plName);
			else
			{
				hooks.add(plugin.getName());
				fillLegacyListeners(plugin);
			}
		}
		hookPlugins = hooks;
	}

	/**
	 * Перечитывает настройки самого EventHelper (craftPackage/explosions/debug).
	 * Настройки плагинов (plugins/pluginHooking) применяются только при старте сервера.
	 */
	public static void reloadCoreConfig()
	{
		Configuration cfg = ConfigUtils.getConfig(CORE_CONFIG_NAME, true);
		applyCoreConfig(cfg);
		cfg.save();
	}

	private static void applyCoreConfig(Configuration cfg)
	{
		String c = CATEGORY_GENERAL;
		craftPackage = cfg.getString("craftPackage", c, craftPackage, "CraftBukkit package (for reflection)");
		explosions = cfg.getBoolean("explosions", c, explosions, "Explosions enabled");
		debug = cfg.getBoolean("debug", c, debug, "Debugging enabled");
	}

	/**
	 * Отправляет событие только плагинам, перечисленным в конфиге, в порядке приоритетов.
	 *
	 * <p>В отличие от прежней реализации, список листенеров берётся из самого события
	 * ({@link Event#getHandlers()}), поэтому учитываются плагины, зарегистрировавшие
	 * обработчики после старта сервера, а также проверяется, что плагин включён.</p>
	 */
	public static void callEvent(Event event)
	{
		if (event == null)
			return;

		// Кастомное событие мода может вернуть null из getHandlers() (и из
		// getRegisteredListeners()): раньше это был NPE на каждый вызов, и обёртки
		// превращали его в общий fail-closed без возможности понять причину.
		HandlerList handlerList = event.getHandlers();
		RegisteredListener[] handlers = handlerList == null ? null : handlerList.getRegisteredListeners();
		for (RegisteredListener listener : handlers == null ? new RegisteredListener[0] : handlers)
		{
			if (listener == null)
				continue;

			Plugin plugin = listener.getPlugin();
			if (plugin == null || !plugin.isEnabled() || !isHookPlugin(plugin))
				continue;

			try
			{
				listener.callEvent(event);
			}
			catch (Throwable throwable)
			{
				error(throwable, "Failed event call: [Event: {}, Plugin: {}]", event.getEventName(), plugin.getName());
			}
		}

		callLegacyListeners(event);
	}

	/**
	 * Убирает из {@link #listeners} обработчики, добавленные нами в прошлый раз.
	 *
	 * <p>Список публичный, поэтому чистить его целиком нельзя - в нём могут быть записи
	 * мода. Снимаются только те, что мы сами положили в {@link #SNAPSHOT_LISTENERS}.</p>
	 */
	private static void resetLegacyListeners()
	{
		if (SNAPSHOT_LISTENERS.isEmpty())
			return;

		try
		{
			listeners.removeAll(SNAPSHOT_LISTENERS);
			SNAPSHOT_LISTENERS.clear();
		}
		catch (Throwable throwable)
		{
			// Снять снимок не удалось - множество не трогаем: иначе эти обработчики
			// вызывались бы дважды (как обработчики события и как "добавленные модом").
			error(throwable, "Failed resetting the legacy listener snapshot, keeping it as is");
		}
	}

	/**
	 * Пополняет {@link #listeners} так, как это делала версия 1.7.10-1.13.1: снимок
	 * зарегистрированных обработчиков плагинов из конфига. Список не очищается, чтобы не
	 * потерять обработчики, которые мод добавил туда сам.
	 */
	private static void fillLegacyListeners(Plugin plugin)
	{
		try
		{
			for (RegisteredListener listener : HandlerList.getRegisteredListeners(plugin))
			{
				if (SNAPSHOT_LISTENERS.add(listener))
					listeners.add(listener);
			}
		}
		catch (Throwable throwable)
		{
			error(throwable, "Failed collecting listeners: [Plugin: {}]", plugin.getName());
		}
	}

	/**
	 * Вызывает обработчики, которые мод положил в {@link #listeners} сам: их нет в списках
	 * события, поэтому обычная рассылка их не видит.
	 */
	private static void callLegacyListeners(Event event)
	{
		// Быстрый выход для горячего пути: в списке нет ничего, кроме нашего же снимка.
		if (listeners.size() <= SNAPSHOT_LISTENERS.size())
			return;

		for (RegisteredListener listener : listeners)
		{
			// Публичный список мог получить null от мода: contains(null) по
			// ConcurrentHashMap бросает NPE ещё до try, то есть на каждое событие.
			if (listener == null || SNAPSHOT_LISTENERS.contains(listener))
				continue;

			try
			{
				listener.callEvent(event);
			}
			catch (Throwable throwable)
			{
				Plugin plugin = listener.getPlugin();
				error(throwable, "Failed legacy event call: [Event: {}, Plugin: {}]", event.getEventName(), plugin == null ? "null" : plugin.getName());
			}
		}
	}

	private static boolean isHookPlugin(Plugin plugin)
	{
		// Имя берётся каноническое (как его вернул PluginManager), поэтому сравнение точное
		// и не требует создания новых строк на каждый вызов события.
		return hookPlugins.contains(plugin.getName());
	}

	public static void error(@Nullable Throwable throwable, @Nullable String message, Object... args)
	{
		String safeMessage = message == null ? "null" : message;
		if (!shouldLogError(safeMessage))
			return;

		if (debug)
			LOGGER.error(new FormattedMessage(safeMessage, args == null ? new Object[0] : args), throwable);
		else
			// Без debug стектрейс не печатается, но тип и текст исключения терять нельзя:
			// иначе в логе остаётся сообщение без причины.
			LOGGER.error("{} ({}: {})", new FormattedMessage(safeMessage, args == null ? new Object[0] : args), throwable == null ? "null" : throwable.getClass().getName(), throwable == null ? "null" : String.valueOf(throwable.getMessage()));
	}

	/**
	 * Ограничивает частоту одинаковых ошибок: раньше неудачный вызов события в горячем пути
	 * (например, для каждого блока взрыва) заливал лог стектрейсами.
	 */
	private static boolean shouldLogError(String message)
	{
		long now = System.currentTimeMillis();
		ErrorLogState state = ERROR_LOG_STATES.get(message);
		if (state == null)
		{
			if (ERROR_LOG_STATES.size() >= MAX_ERROR_LOG_STATES)
				return false;

			ErrorLogState created = new ErrorLogState();
			ErrorLogState prev = ERROR_LOG_STATES.putIfAbsent(message, created);
			state = prev == null ? created : prev;
		}

		synchronized (state)
		{
			if (now - state.lastLogTime < ERROR_LOG_INTERVAL_MS)
			{
				state.suppressed++;
				return false;
			}

			if (state.suppressed > 0)
			{
				LOGGER.warn("Suppressed {} similar error(s): {}", state.suppressed, message);
				state.suppressed = 0;
			}

			state.lastLogTime = now;
			return true;
		}
	}

	private static final class ErrorLogState
	{
		private long lastLogTime;
		private long suppressed;
	}
}
