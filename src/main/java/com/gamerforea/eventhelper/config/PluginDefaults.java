package com.gamerforea.eventhelper.config;

import net.minecraftforge.common.config.ConfigCategory;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import javax.annotation.Nonnull;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Значения по умолчанию для списка плагинов и мягкая миграция старых стандартных списков.
 * Пользовательские списки не изменяются.
 */
public final class PluginDefaults
{
	public static final String[] DEFAULT = { "WorldGuard", "LWC" };
	private static final Set<String> LEGACY_DEFAULT = setOf("WorldGuard", "GriefPreventionPlus");
	private static final Set<String> WORLDGUARD_ONLY = setOf("WorldGuard");

	private PluginDefaults()
	{
	}

	public static void migrate(@Nonnull Configuration cfg)
	{
		if (!cfg.hasKey(Configuration.CATEGORY_GENERAL, "plugins"))
			return;

		ConfigCategory category = cfg.getCategory(Configuration.CATEGORY_GENERAL);
		Property property = category.get("plugins");
		if (property == null)
			return;

		String[] current = property.getStringList();
		String[] migrated = migrate(current);
		if (migrated != current)
		{
			property.set(migrated);
			cfg.save();
		}
	}

	@Nonnull
	static String[] migrate(@Nonnull String[] current)
	{
		Set<String> values = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		for (String value : current)
		{
			if (value != null && !value.trim().isEmpty())
				values.add(value.trim());
		}

		// Старый полный default и вариант, где пользователь уже убрал неиспользуемый GPP.
		if (values.equals(LEGACY_DEFAULT) || values.equals(WORLDGUARD_ONLY))
			return DEFAULT.clone();

		return current;
	}

	private static Set<String> setOf(String... values)
	{
		Set<String> set = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		set.addAll(Arrays.asList(values));
		return set;
	}
}
