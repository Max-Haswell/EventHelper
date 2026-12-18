package com.gamerforea.eventhelper.config;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class ConfigFloatDefaultTest
{
	private static final class ExampleConfig
	{
		@ConfigFloat
		static float value;
	}

	@Test
	public void defaultMinimumAllowsNegativeFloatValues()
	{
		ConfigFloat annotation = ExampleConfig.class.getDeclaredFields()[0].getAnnotation(ConfigFloat.class);
		assertEquals(-Float.MAX_VALUE, annotation.min(), 0.0F);
	}
}
