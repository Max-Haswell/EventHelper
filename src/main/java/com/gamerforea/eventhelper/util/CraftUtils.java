package com.gamerforea.eventhelper.util;

import com.gamerforea.eventhelper.EventHelper;

public final class CraftUtils
{
	public static Class<?> getCraftClass(String name) throws ClassNotFoundException
	{
		String craftPackage = getCraftPackage();
		if (craftPackage.isEmpty())
			throw new ClassNotFoundException("craftPackage is empty in config/Events/EventHelper.cfg, CraftBukkit classes cannot be resolved");

		return Class.forName(craftPackage + '.' + name.replace('/', '.'));
	}

	/**
	 * Пакет CraftBukkit из конфига в виде, пригодном для {@link Class#forName}.
	 *
	 * <p>Значение раньше подставлялось как есть, поэтому {@code craftPackage} с завершающей
	 * точкой, косой чертой или пробелом (обычная опечатка в конфиге) давал имя класса вида
	 * {@code org.bukkit.craftbukkit.v1_7_R4..inventory.CraftItemStack}, {@code ClassNotFoundException}
	 * на первой же проверке и - через кэш ошибки в {@code ConvertUtils} - запрет всех действий
	 * мода до перезапуска сервера.</p>
	 */
	static String getCraftPackage()
	{
		String craftPackage = EventHelper.craftPackage;
		if (craftPackage == null)
			return "";

		craftPackage = craftPackage.trim().replace('/', '.');
		while (craftPackage.startsWith("."))
			craftPackage = craftPackage.substring(1);
		while (craftPackage.endsWith("."))
			craftPackage = craftPackage.substring(0, craftPackage.length() - 1);
		while (craftPackage.contains(".."))
			craftPackage = craftPackage.replace("..", ".");

		return craftPackage;
	}
}
