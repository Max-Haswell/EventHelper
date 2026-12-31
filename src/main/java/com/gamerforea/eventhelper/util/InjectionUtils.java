package com.gamerforea.eventhelper.util;

import com.gamerforea.eventhelper.EventHelper;
import com.google.common.io.ByteStreams;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.io.InputStream;
import java.lang.reflect.Method;

public final class InjectionUtils
{
	private static final Method defineClass;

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
			return (Class<?>) defineClass.invoke(plugin.getClass().getClassLoader(), null, bytes, 0, bytes.length);
		}
		catch (Throwable throwable)
		{
			EventHelper.LOGGER.error("Failed injecting {} into {} classloader", clazz.getName(), pluginName, throwable);
			return null;
		}
	}

	static
	{
		try
		{
			defineClass = ClassLoader.class.getDeclaredMethod("defineClass", String.class, byte[].class, int.class, int.class);
			defineClass.setAccessible(true);
		}
		catch (Throwable throwable)
		{
			throw new ExceptionInInitializerError("Failed hooking ClassLoader.defineClass(String, byte[], int, int) method! " + throwable);
		}
	}
}
