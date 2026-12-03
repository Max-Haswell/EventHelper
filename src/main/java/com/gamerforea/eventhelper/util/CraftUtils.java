package com.gamerforea.eventhelper.util;

import com.gamerforea.eventhelper.EventHelper;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class CraftUtils
{
	// EH-16: поиск класса через Class.forName дорогой, кэшируем результат
	private static final Map<String, Class<?>> CLASS_CACHE = new ConcurrentHashMap<>();

	public static Class<?> getCraftClass(String name) throws ClassNotFoundException
	{
		String key = EventHelper.craftPackage + '.' + name;
		Class<?> cached = CLASS_CACHE.get(key);
		if (cached != null)
			return cached;

		Class<?> clazz = Class.forName(key.replace("//", ".").replace('/', '.'));
		CLASS_CACHE.put(key, clazz);
		return clazz;
	}

	public static void clearCache()
	{
		CLASS_CACHE.clear();
	}
}
