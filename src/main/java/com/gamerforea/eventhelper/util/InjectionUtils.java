package com.gamerforea.eventhelper.util;

import com.gamerforea.eventhelper.EventHelper;
import com.google.common.io.ByteStreams;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import javax.annotation.Nullable;
import java.io.InputStream;

public final class InjectionUtils
{
	/**
	 * EH-03: вместо рефлексии к protected ClassLoader.defineClass (закрыто на Java 9+)
	 * используется собственный загрузчик-наследник. Работает и на Java 8, и на новых JVM.
	 */
	private static final class InjectClassLoader extends ClassLoader
	{
		private final ClassLoader modClassLoader;

		InjectClassLoader(ClassLoader pluginClassLoader)
		{
			super(pluginClassLoader);
			this.modClassLoader = InjectionUtils.class.getClassLoader();
		}

		Class<?> define(byte[] bytes)
		{
			return this.defineClass(null, bytes, 0, bytes.length);
		}

		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException
		{
			synchronized (this.getClassLoadingLock(name))
			{
				Class<?> loaded = this.findLoadedClass(name);
				if (loaded == null)
				{
					try
					{
						// Классы плагина (WorldGuard / GriefPreventionPlus) и Bukkit
						loaded = super.loadClass(name, false);
					}
					catch (ClassNotFoundException | NoClassDefFoundError e)
					{
						// Классы самого EventHelper (PluginInjection) видны через загрузчик мода
						loaded = this.modClassLoader.loadClass(name);
					}
				}
				if (resolve)
					this.resolveClass(loaded);
				return loaded;
			}
		}
	}

	// Need Inj subclass
	@Nullable
	public static Class<?> injectClass(String pluginName, Class<?> clazz)
	{
		Plugin plugin = Bukkit.getPluginManager().getPlugin(pluginName);
		if (plugin == null)
			return null;

		String resource = clazz.getName().replace('.', '/') + "$Inj.class";
		try (InputStream in = clazz.getClassLoader().getResourceAsStream(resource))
		{
			if (in == null)
			{
				EventHelper.error(null, "Injection resource not found: {}", resource);
				return null;
			}

			byte[] bytes = ByteStreams.toByteArray(in);
			return new InjectClassLoader(plugin.getClass().getClassLoader()).define(bytes);
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed injecting {} into plugin {}", resource, pluginName);
			return null;
		}
	}
}
