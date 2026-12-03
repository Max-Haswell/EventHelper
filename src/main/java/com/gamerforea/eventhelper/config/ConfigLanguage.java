package com.gamerforea.eventhelper.config;

import java.util.Locale;

/**
 * Выбор языка комментариев конфигурации по правилам HaswellCore:
 * -Dhaswellcore.language=ru|en (запасной старый ключ -Dhaswell.language).
 * Системная локаль JVM намеренно не используется: русский только по явному запросу.
 */
public final class ConfigLanguage
{
	public static final String LANGUAGE_PROPERTY = "haswellcore.language";
	public static final String LEGACY_LANGUAGE_PROPERTY = "haswell.language";

	private ConfigLanguage()
	{
	}

	public static String language()
	{
		String configured = System.getProperty(LANGUAGE_PROPERTY);
		if (configured == null || configured.trim().isEmpty())
			configured = System.getProperty(LEGACY_LANGUAGE_PROPERTY);

		if (configured != null && !configured.trim().isEmpty())
		{
			String normalized = configured.trim().toLowerCase(Locale.ROOT);
			return normalized.startsWith("ru") ? "ru" : "en";
		}
		return "en";
	}

	public static boolean isRussian()
	{
		return "ru".equals(language());
	}

	public static String comment(String english, String russian)
	{
		if (isRussian() && russian != null && !russian.trim().isEmpty())
			return russian;
		return english;
	}
}
