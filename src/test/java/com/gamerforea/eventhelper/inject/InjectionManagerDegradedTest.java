package com.gamerforea.eventhelper.inject;

import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class InjectionManagerDegradedTest
{
	private List<PluginInjection> injections;
	private boolean wasDegraded;

	@SuppressWarnings("unchecked")
	@Before
	public void saveState() throws Exception
	{
		Field injectionsField = InjectionManager.class.getDeclaredField("injections");
		injectionsField.setAccessible(true);
		List<PluginInjection> current = (List<PluginInjection>) injectionsField.get(null);
		this.injections = new ArrayList<>(current);

		Field degradedField = InjectionManager.class.getDeclaredField("degraded");
		degradedField.setAccessible(true);
		this.wasDegraded = degradedField.getBoolean(null);

		current.clear();
		current.add(ALLOW_ALL);
		degradedField.setBoolean(null, true);
	}

	@SuppressWarnings("unchecked")
	@After
	public void restoreState() throws Exception
	{
		Field injectionsField = InjectionManager.class.getDeclaredField("injections");
		injectionsField.setAccessible(true);
		List<PluginInjection> current = (List<PluginInjection>) injectionsField.get(null);
		current.clear();
		current.addAll(this.injections);

		Field degradedField = InjectionManager.class.getDeclaredField("degraded");
		degradedField.setAccessible(true);
		degradedField.setBoolean(null, this.wasDegraded);
	}

	private static final PluginInjection ALLOW_ALL = new PluginInjection()
	{
		@Override
		public boolean isInPrivate(World world, int x, int y, int z)
		{
			return false;
		}

		@Override
		public boolean isPrivateMember(Player player, int x, int y, int z)
		{
			return true;
		}

		@Override
		public boolean isPrivateOwner(Player player, int x, int y, int z)
		{
			return true;
		}
	};

	private static <T> T proxy(Class<T> type)
	{
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (instance, method, args) -> null));
	}

	@Test
	public void partialHookFailureDeniesAuthorizationAndTreatsRegionAsProtected()
	{
		Player player = proxy(Player.class);
		World world = proxy(World.class);

		assertFalse(InjectionManager.isPrivateMember(player, world, 0, 64, 0));
		assertFalse(InjectionManager.isPrivateOwner(player, world, 0, 64, 0));
		assertTrue(InjectionManager.isInPrivate(world, 0, 64, 0));
	}
}
