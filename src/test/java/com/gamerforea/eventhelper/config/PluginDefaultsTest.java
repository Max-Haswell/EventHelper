package com.gamerforea.eventhelper.config;

import org.junit.Test;

import static org.junit.Assert.*;

public class PluginDefaultsTest
{
	@Test
	public void defaultContainsWorldGuardAndLwcWithoutGpp()
	{
		assertArrayEquals(new String[] { "WorldGuard", "LWC" }, PluginDefaults.DEFAULT);
	}

	@Test
	public void migratesLegacyDefaultsRegardlessOfOrderAndCase()
	{
		assertArrayEquals(PluginDefaults.DEFAULT, PluginDefaults.migrate(new String[] { "WorldGuard", "GriefPreventionPlus" }));
		assertArrayEquals(PluginDefaults.DEFAULT, PluginDefaults.migrate(new String[] { "griefpreventionplus", "worldguard" }));
		assertArrayEquals(PluginDefaults.DEFAULT, PluginDefaults.migrate(new String[] { "WorldGuard" }));
	}

	@Test
	public void preservesCustomListsIncludingEmptyAndGppIfExplicitlyConfiguredWithOthers()
	{
		String[] custom = { "WorldGuard", "LWC", "GriefPreventionPlus" };
		assertSame(custom, PluginDefaults.migrate(custom));
		String[] onlyGpp = { "GriefPreventionPlus" };
		assertSame(onlyGpp, PluginDefaults.migrate(onlyGpp));
		String[] empty = {};
		assertSame(empty, PluginDefaults.migrate(empty));
		String[] customOther = { "WorldGuard", "MyProtection" };
		assertSame(customOther, PluginDefaults.migrate(customOther));
	}

}
