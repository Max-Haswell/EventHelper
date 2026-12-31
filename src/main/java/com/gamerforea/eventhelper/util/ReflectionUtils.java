package com.gamerforea.eventhelper.util;

import com.gamerforea.eventhelper.EventHelper;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public final class ReflectionUtils extends SecurityManager
{
	@Nullable
	private static final ReflectionUtils INSTANCE = createInstance();

	private static ReflectionUtils createInstance()
	{
		try
		{
			return new ReflectionUtils();
		}
		catch (Throwable throwable)
		{
			// Если на сервере уже стоит SecurityManager, создание своего может быть запрещено.
			// Раньше это ломало класс целиком (ExceptionInInitializerError), теперь есть фолбэк.
			EventHelper.LOGGER.warn("Context class lookup is not available, using stack traces: {}", String.valueOf(throwable));
			return null;
		}
	}

	@Nonnull
	public static Class[] getCallingClasses()
	{
		ReflectionUtils instance = INSTANCE;
		if (instance != null)
		{
			try
			{
				return instance.getClassContext();
			}
			catch (Throwable throwable)
			{
				EventHelper.LOGGER.warn("Failed getting calling classes, using stack traces: {}", String.valueOf(throwable));
			}
		}

		return getCallingClassesFromStackTrace();
	}

	@Nonnull
	private static Class[] getCallingClassesFromStackTrace()
	{
		StackTraceElement[] trace = Thread.currentThread().getStackTrace();
		List<Class<?>> classes = new ArrayList<>(trace.length);
		ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
		ClassLoader ownLoader = ReflectionUtils.class.getClassLoader();
		for (StackTraceElement element : trace)
		{
			Class<?> clazz = contextLoader == null ? null : loadClass(element.getClassName(), contextLoader);
			if (clazz == null)
				clazz = loadClass(element.getClassName(), ownLoader);
			if (clazz != null)
				classes.add(clazz);
		}
		Class[] result = new Class[classes.size()];
		for (int i = 0; i < result.length; i++)
			result[i] = classes.get(i);
		return result;
	}

	@Nullable
	private static Class<?> loadClass(String className, @Nullable ClassLoader classLoader)
	{
		try
		{
			return Class.forName(className, false, classLoader);
		}
		catch (Throwable ignored)
		{
			return null;
		}
	}
}
