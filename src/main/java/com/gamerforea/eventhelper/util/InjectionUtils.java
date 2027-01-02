package com.gamerforea.eventhelper.util;

import com.gamerforea.eventhelper.EventHelper;
import com.google.common.io.ByteStreams;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

public final class InjectionUtils
{
	private static volatile Method defineClass;
	private static volatile Throwable defineClassFailure;
	private static volatile boolean defineClassResolved;

	// Need Inj subclass
	public static Class<?> injectClass(String pluginName, Class<?> clazz)
	{
		if (pluginName == null || clazz == null)
			return null;

		PluginManager manager = Bukkit.getPluginManager();
		if (manager == null)
			return null;

		Plugin plugin = manager.getPlugin(pluginName);
		if (plugin == null)
			return null;

		String injName = clazz.getName() + "$Inj";
		ClassLoader pluginLoader = plugin.getClass().getClassLoader();

		// Повторная инъекция (например, после /reloadallconfigs) не должна определять класс
		// заново: defineClass с тем же именем даёт LinkageError (duplicate class definition),
		// и проверки регионов уходили в fail-closed, запрещая модам всё.
		Class<?> existing = findLoadedClass(injName, pluginLoader);
		if (existing != null)
			return existing;

		String resourceName = injName.replace('.', '/') + ".class";
		try (InputStream in = clazz.getClassLoader().getResourceAsStream(resourceName))
		{
			if (in == null)
			{
				EventHelper.LOGGER.error("Resource {} not found in {} classloader", resourceName, pluginName);
				return null;
			}
			byte[] bytes = ByteStreams.toByteArray(in);
			try
			{
				return (Class<?>) requireDefineClass().invoke(pluginLoader, null, bytes, 0, bytes.length);
			}
			catch (InvocationTargetException e)
			{
				// Гонка двух инициализаций: класс успели определить между проверкой и defineClass.
				Class<?> raced = findLoadedClass(injName, pluginLoader);
				if (raced != null)
					return raced;
				throw e;
			}
		}
		catch (Throwable throwable)
		{
			EventHelper.LOGGER.error("Failed injecting {} into {} classloader", clazz.getName(), pluginName, throwable);
			return null;
		}
	}

	/**
	 * Возвращает уже загруженный в этот classloader класс инъекции (или {@code null}).
	 * Класс, видимый через родительские загрузчики, не подходит: он не увидит классы плагина.
	 */
	@Nullable
	private static Class<?> findLoadedClass(String className, ClassLoader classLoader)
	{
		try
		{
			Class<?> loaded = Class.forName(className, false, classLoader);
			return loaded.getClassLoader() == classLoader ? loaded : null;
		}
		catch (Throwable ignored)
		{
			return null;
		}
	}

	/**
	 * Ленивое получение {@code ClassLoader#defineClass} вместо статического инициализатора:
	 * раньше любая ошибка (например, {@code setAccessible} под запретом) превращала класс
	 * в {@code NoClassDefFoundError} навсегда, и инъекции отключались без внятной причины.
	 */
	private static Method requireDefineClass() throws Throwable
	{
		if (defineClassResolved)
		{
			if (defineClass == null)
				throw new IllegalStateException("ClassLoader#defineClass is not accessible", defineClassFailure);
			return defineClass;
		}

		synchronized (InjectionUtils.class)
		{
			if (!defineClassResolved)
			{
				try
				{
					Method method = ClassLoader.class.getDeclaredMethod("defineClass", String.class, byte[].class, int.class, int.class);
					method.setAccessible(true);
					defineClass = method;
				}
				catch (Throwable throwable)
				{
					defineClassFailure = throwable;
				}
				finally
				{
					defineClassResolved = true;
				}
			}
		}

		if (defineClass == null)
			throw new IllegalStateException("ClassLoader#defineClass is not accessible", defineClassFailure);
		return defineClass;
	}
}
