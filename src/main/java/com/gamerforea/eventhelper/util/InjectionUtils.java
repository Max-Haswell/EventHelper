package com.gamerforea.eventhelper.util;

import com.gamerforea.eventhelper.EventHelper;
import com.google.common.io.ByteStreams;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.io.InputStream;
import java.lang.reflect.Method;

public final class InjectionUtils
{
	private static volatile Method defineClass;
	private static volatile Throwable defineClassFailure;
	private static volatile boolean defineClassResolved;

	// Need Inj subclass
	public static Class<?> injectClass(String pluginName, Class<?> clazz)
	{
		Plugin plugin = Bukkit.getPluginManager().getPlugin(pluginName);
		if (plugin == null)
			return null;

		String resourceName = clazz.getName().replace('.', '/') + "$Inj.class";
		try (InputStream in = clazz.getClassLoader().getResourceAsStream(resourceName))
		{
			if (in == null)
			{
				EventHelper.LOGGER.error("Resource {} not found in {} classloader", resourceName, pluginName);
				return null;
			}
			byte[] bytes = ByteStreams.toByteArray(in);
			return (Class<?>) requireDefineClass().invoke(plugin.getClass().getClassLoader(), null, bytes, 0, bytes.length);
		}
		catch (Throwable throwable)
		{
			EventHelper.LOGGER.error("Failed injecting {} into {} classloader", clazz.getName(), pluginName, throwable);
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
