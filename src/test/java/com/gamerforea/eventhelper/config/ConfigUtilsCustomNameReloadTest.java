package com.gamerforea.eventhelper.config;

import cpw.mods.fml.relauncher.FMLInjectionData;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Field;
import java.util.Set;
import java.util.UUID;

import static org.junit.Assert.assertTrue;

public class ConfigUtilsCustomNameReloadTest
{
	private static final class ExplicitlyNamedConfig
	{
	}

	@BeforeClass
	public static void configureTemporaryMinecraftHome() throws Exception
	{
		Field field = FMLInjectionData.class.getDeclaredField("minecraftHome");
		field.setAccessible(true);
		field.set(null, new File(System.getProperty("java.io.tmpdir")));
	}

	@Test
	public void reloadUsesTheExplicitNameEvenWithoutConfigAnnotation()
	{
		String configName = "eventhelper-custom-reload-" + UUID.randomUUID();
		ConfigUtils.readConfig(ExplicitlyNamedConfig.class, configName);

		Set<String> reloaded = ConfigUtils.reloadAllConfigs();
		assertTrue(reloaded.contains(configName));
	}
}
