package com.gamerforea.eventhelper.util;

import org.junit.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;

public class CooldownManagerTest
{
	@Test
	public void convertsDurationsToTicksWithoutTruncatingSubsecondValues()
	{
		assertEquals(1, CooldownManager.toTicks(50, TimeUnit.MILLISECONDS));
		assertEquals(1, CooldownManager.toTicks(1, TimeUnit.MILLISECONDS));
		assertEquals(2, CooldownManager.toTicks(51, TimeUnit.MILLISECONDS));
		assertEquals(20, CooldownManager.toTicks(1, TimeUnit.SECONDS));
	}

	@Test
	public void nonPositiveCooldownIsDisabledAndLargeDurationsDoNotOverflow()
	{
		assertEquals(0, CooldownManager.toTicks(0, TimeUnit.SECONDS));
		assertEquals(0, CooldownManager.toTicks(-1, TimeUnit.SECONDS));
		assertEquals(Long.MAX_VALUE / (TimeUnit.SECONDS.toNanos(1) / 20) + 1,
				CooldownManager.toTicks(Long.MAX_VALUE, TimeUnit.NANOSECONDS));
	}
}
