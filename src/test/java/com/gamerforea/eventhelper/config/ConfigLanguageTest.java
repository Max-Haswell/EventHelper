package com.gamerforea.eventhelper.config;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.*;

public class ConfigLanguageTest
{
	@After
	public void clearProperties()
	{
		System.clearProperty(ConfigLanguage.LANGUAGE_PROPERTY);
		System.clearProperty(ConfigLanguage.LEGACY_LANGUAGE_PROPERTY);
	}

	@Test
	public void defaultsToEnglishWithoutExplicitProperty()
	{
		assertEquals("en", ConfigLanguage.language());
		assertEquals("English", ConfigLanguage.comment("English", "Русский"));
	}

	@Test
	public void russianIsExplicitOptInAndAcceptsRuVariants()
	{
		System.setProperty(ConfigLanguage.LANGUAGE_PROPERTY, "ru");
		assertEquals("ru", ConfigLanguage.language());
		assertEquals("Русский", ConfigLanguage.comment("English", "Русский"));

		System.setProperty(ConfigLanguage.LANGUAGE_PROPERTY, "ru_RU");
		assertEquals("ru", ConfigLanguage.language());
	}

	@Test
	public void englishAndUnknownValuesStayEnglish()
	{
		System.setProperty(ConfigLanguage.LANGUAGE_PROPERTY, "en");
		assertEquals("en", ConfigLanguage.language());
		assertEquals("English", ConfigLanguage.comment("English", "Русский"));

		System.setProperty(ConfigLanguage.LANGUAGE_PROPERTY, "de");
		assertEquals("en", ConfigLanguage.language());
	}

	@Test
	public void legacyKeyIsFallbackOnly()
	{
		System.setProperty(ConfigLanguage.LEGACY_LANGUAGE_PROPERTY, "ru");
		assertEquals("ru", ConfigLanguage.language());

		System.setProperty(ConfigLanguage.LANGUAGE_PROPERTY, "en");
		assertEquals("en", ConfigLanguage.language());
	}

	@Test
	public void emptyRussianTranslationFallsBackToEnglish()
	{
		System.setProperty(ConfigLanguage.LANGUAGE_PROPERTY, "ru");
		assertEquals("English", ConfigLanguage.comment("English", ""));
		assertEquals("English", ConfigLanguage.comment("English", null));
	}
}
