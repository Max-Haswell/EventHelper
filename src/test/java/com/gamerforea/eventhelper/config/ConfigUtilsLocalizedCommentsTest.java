package com.gamerforea.eventhelper.config;

import cpw.mods.fml.relauncher.FMLInjectionData;
import net.minecraftforge.common.config.Configuration;
import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class ConfigUtilsLocalizedCommentsTest
{
	@BeforeClass
	public static void initForgeConfigDir()
	{
		try
		{
			java.lang.reflect.Field field = FMLInjectionData.class.getDeclaredField("minecraftHome");
			field.setAccessible(true);
			field.set(null, new File(System.getProperty("java.io.tmpdir")));
		}
		catch (ReflectiveOperationException e)
		{
			throw new AssertionError(e);
		}
	}

	@After
	public void clearProperty()
	{
		System.clearProperty(ConfigLanguage.LANGUAGE_PROPERTY);
	}

	@Test
	public void stringCollectionCommentIsLocalizedAndExistingValuesArePreserved() throws Exception
	{
		File file = File.createTempFile("eventhelper-lang", ".cfg");
		file.deleteOnExit();
		Configuration cfg = new Configuration(file);
		cfg.load();
		cfg.getStringList("items", Configuration.CATEGORY_GENERAL, new String[] { "A", "B" }, "English items");
		cfg.save();

		System.setProperty(ConfigLanguage.LANGUAGE_PROPERTY, "ru");
		Set<String> values = new LinkedHashSet<>();
		ConfigUtils.readStringCollection(cfg, "items", Configuration.CATEGORY_GENERAL, ConfigLanguage.comment("English items", "Русские элементы"), values);
		cfg.save();

		assertEquals(new LinkedHashSet<>(java.util.Arrays.asList("A", "B")), values);
		String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
		assertTrue(text.contains("Русские элементы"));
		assertFalse(text.contains("English items"));
		assertTrue(text.contains("A"));
		assertTrue(text.contains("B"));
	}

	@Test
	public void englishCommentIsUsedWithoutRussianFlag() throws Exception
	{
		File file = File.createTempFile("eventhelper-lang-en", ".cfg");
		file.deleteOnExit();
		Configuration cfg = new Configuration(file);
		cfg.load();
		Set<String> values = new LinkedHashSet<>();
		ConfigUtils.readStringCollection(cfg, "items", Configuration.CATEGORY_GENERAL, ConfigLanguage.comment("English items", "Русские элементы"), values);
		cfg.save();
		String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
		assertTrue(text.contains("English items"));
		assertFalse(text.contains("Русские элементы"));
	}
}
