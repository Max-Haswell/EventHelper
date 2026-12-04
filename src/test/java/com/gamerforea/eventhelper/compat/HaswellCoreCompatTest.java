package com.gamerforea.eventhelper.compat;

import org.bukkit.event.Event;
import org.bukkit.event.EventException;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.RegisteredListener;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.*;

public class HaswellCoreCompatTest
{
	public static final class ProbeEvent extends Event
	{
		private static final HandlerList HANDLERS = new HandlerList();

		@Override
		public HandlerList getHandlers()
		{
			return HANDLERS;
		}

		public static HandlerList getHandlerList()
		{
			return HANDLERS;
		}
	}

	@After
	public void reset()
	{
		HaswellCoreCompat.resetCache();
	}

	private static RegisteredListener listener()
	{
		// Плагин не нужен для проверки фильтрации; так тест не требует Ebean на classpath.
		return new RegisteredListener(new Listener() {}, new EventExecutor()
		{
			@Override
			public void execute(Listener listener, Event event) throws EventException
			{
			}
		}, EventPriority.NORMAL, null, false);
	}

	@Test
	public void plainBukkitFallbackDoesNotThrowAndAcceptsAllListeners()
	{
		HaswellCoreCompat.resetCache();
		assertFalse(HaswellCoreCompat.isSyntheticSupported());
		assertFalse(HaswellCoreCompat.isAcceptsSupported());

		ProbeEvent event = new ProbeEvent();
		HaswellCoreCompat.markSynthetic(event);
		HaswellCoreCompat.markSynthetic(null);

		RegisteredListener listener = listener();
		assertTrue(HaswellCoreCompat.accepts(listener, event));
		assertTrue(HaswellCoreCompat.accepts(listener, null));
		assertTrue(HaswellCoreCompat.accepts(null, event));
	}

	@Test
	public void supportFlagsAreStableAfterReset()
	{
		boolean synthetic = HaswellCoreCompat.isSyntheticSupported();
		boolean accepts = HaswellCoreCompat.isAcceptsSupported();
		HaswellCoreCompat.resetCache();
		assertEquals(synthetic, HaswellCoreCompat.isSyntheticSupported());
		assertEquals(accepts, HaswellCoreCompat.isAcceptsSupported());
	}
}
