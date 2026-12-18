package com.gamerforea.eventhelper;

import com.gamerforea.eventhelper.network.ServerOnlyNetworkCheck;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.network.NetworkCheckHandler;
import cpw.mods.fml.relauncher.Side;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class NetworkCompatibilityTest
{
	@Test
	public void modDeclaresServerOnlyAndAcceptsAnyRemoteVersion()
	{
		Mod mod = EventHelper.class.getAnnotation(Mod.class);
		assertNotNull(mod);
		assertTrue("Mod version must remain numeric for Forge dependency ranges: " + mod.version(), mod.version().matches("[0-9]+(\\.[0-9]+){1,2}"));
		assertEquals("*", mod.acceptableRemoteVersions());
	}

	@Test
	public void explicitNetworkCheckHandlerNeverRejectsMissingClientMod() throws Exception
	{
		Method method = EventHelper.class.getMethod("checkModLists", Map.class, Side.class);
		assertNotNull(method.getAnnotation(NetworkCheckHandler.class));

		Map<String, String> empty = Collections.emptyMap();
		Map<String, String> otherVersion = new HashMap<>();
		otherVersion.put("EventHelper", "0.0.0");

		assertTrue(ServerOnlyNetworkCheck.accept(empty, Side.CLIENT));
		assertTrue(ServerOnlyNetworkCheck.accept(empty, Side.SERVER));
		assertTrue(ServerOnlyNetworkCheck.accept(otherVersion, Side.CLIENT));
		assertTrue(ServerOnlyNetworkCheck.accept(otherVersion, Side.SERVER));
	}
}
