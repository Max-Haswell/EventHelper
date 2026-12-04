package com.gamerforea.eventhelper.compat;

import org.bukkit.event.Event;
import org.bukkit.plugin.RegisteredListener;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;

/**
 * Мягкая совместимость с HaswellCore (HC-08 / HC-09).
 *
 * <p>EventHelper компилируется против обычного Bukkit 1.7.10, где нет
 * {@code Event.setSynthetic(boolean)} и {@code RegisteredListener.accepts(Event)}.
 * Поэтому методы ищутся один раз через reflection на рантайме:</p>
 *
 * <ul>
 *   <li>если ядро поддерживает synthetic-пометку — зонды EventHelper помечаются
 *       как синтетические и не засоряют Timings приватов;</li>
 *   <li>если ядро поддерживает дешёвую фильтрацию слушателей — EventHelper
 *       использует её перед вызовом executor;</li>
 *   <li>если ядро обычное (Cauldron/Thermos/Crucible без этих патчей или чистый
 *       Bukkit) — поведение остаётся прежним.</li>
 * </ul>
 *
 * <p>Важно: EventHelper не вызывает {@code HaswellCoreAPI.callSyntheticEvent},
 * потому что тот диспатчит событие через общий {@code PluginManager.callEvent}.
 * EventHelper намеренно отправляет зонды только выбранным плагинам из
 * {@code plugins}, поэтому здесь только ставится пометка, а диспетчеризация
 * остаётся фильтрованной.</p>
 */
public final class HaswellCoreCompat
{
	private static volatile boolean initialized;
	private static volatile MethodHandle setSynthetic;
	private static volatile MethodHandle accepts;

	private HaswellCoreCompat()
	{
	}

	private static void init()
	{
		if (initialized)
			return;

		synchronized (HaswellCoreCompat.class)
		{
			if (initialized)
				return;

			MethodHandles.Lookup lookup = MethodHandles.lookup();
			try
			{
				Method method = Event.class.getMethod("setSynthetic", boolean.class);
				setSynthetic = lookup.unreflect(method);
			}
			catch (Throwable ignored)
			{
				setSynthetic = null;
			}

			try
			{
				Method method = RegisteredListener.class.getMethod("accepts", Event.class);
				accepts = lookup.unreflect(method);
			}
			catch (Throwable ignored)
			{
				accepts = null;
			}

			initialized = true;
		}
	}

	public static boolean isSyntheticSupported()
	{
		init();
		return setSynthetic != null;
	}

	public static boolean isAcceptsSupported()
	{
		init();
		return accepts != null;
	}

	/**
	 * Помечает событие как синтетический зонд, если ядро это поддерживает.
	 * Никогда не бросает исключение и не меняет поведение на старых ядрах.
	 */
	public static void markSynthetic(Event event)
	{
		if (event == null)
			return;

		init();
		MethodHandle handle = setSynthetic;
		if (handle == null)
			return;

		try
		{
			handle.invokeExact(event, true);
		}
		catch (Throwable ignored)
		{
			// Совместимость важнее пометки: если ядро изменило сигнатуру,
			// EventHelper продолжает работать как раньше.
		}
	}

	/**
	 * Дешёвая фильтрация слушателя по типу события, если ядро это поддерживает.
	 * На старых ядрах всегда возвращает true, чтобы не потерять обработчики.
	 */
	public static boolean accepts(RegisteredListener listener, Event event)
	{
		if (listener == null || event == null)
			return true;

		init();
		MethodHandle handle = accepts;
		if (handle == null)
			return true;

		try
		{
			return (boolean) handle.invokeExact(listener, event);
		}
		catch (Throwable ignored)
		{
			return true;
		}
	}

	public static void resetCache()
	{
		synchronized (HaswellCoreCompat.class)
		{
			initialized = false;
			setSynthetic = null;
			accepts = null;
		}
	}
}
