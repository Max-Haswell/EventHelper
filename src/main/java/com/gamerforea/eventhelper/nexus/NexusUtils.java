package com.gamerforea.eventhelper.nexus;

import com.gamerforea.eventhelper.util.ReflectionUtils;
import com.google.common.base.Preconditions;
import com.google.common.hash.Hashing;
import com.mojang.authlib.GameProfile;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public final class NexusUtils
{
	@Nonnull
	public static ModNexusFactory getFactory()
	{
		return getFactory(getGameProfile());
	}

	@Nonnull
	public static ModNexusFactory getFactory(@Nonnull Class<?> modNexusClass)
	{
		return getFactory(getGameProfile(modNexusClass));
	}

	@Nonnull
	public static ModNexusFactory getFactory(@Nonnull GameProfile profile)
	{
		return new ModNexusFactory(profile);
	}

	@Nonnull
	public static GameProfile getGameProfile()
	{
		Class[] callingClasses = ReflectionUtils.getCallingClasses();
		Set<Class<?>> visitedClasses = new HashSet<>(callingClasses.length);
		for (Class<?> callerClass : callingClasses)
		{
			if (visitedClasses.add(callerClass) && findModNexus(callerClass) != null)
				return getGameProfile(callerClass);
		}
		throw new IllegalStateException("Class with ModNexus annotation not found in StackTrace: annotate the calling class (or its superclass) with @ModNexus, or pass the class explicitly via getGameProfile(Class)");
	}

	@Nonnull
	public static GameProfile getGameProfile(@Nonnull Class<?> modNexusClass)
	{
		ModNexus annotation = getModNexusAnnotation(modNexusClass);
		if (annotation.uuid().isEmpty())
			return getGameProfile(annotation.name());

		try
		{
			return getGameProfile(annotation.name(), UUID.fromString(annotation.uuid()));
		}
		catch (IllegalArgumentException e)
		{
			// Опечатка в UUID раньше вылетала голым IllegalArgumentException без указания,
			// чья это аннотация и что именно не так.
			throw new IllegalArgumentException("Invalid uuid '" + annotation.uuid() + "' in @ModNexus annotation of class " + modNexusClass.getName(), e);
		}
	}

	@Nonnull
	public static GameProfile getGameProfile(@Nonnull String fakeName)
	{
		Preconditions.checkArgument(!fakeName.isEmpty(), "fakeName must not be empty");
		if (fakeName.charAt(0) != '[')
			fakeName = '[' + fakeName + ']';
		return getGameProfile(fakeName, stringToId(fakeName));
	}

	@Nonnull
	public static GameProfile getGameProfile(@Nonnull String fakeName, @Nonnull UUID fakeId)
	{
		Preconditions.checkArgument(!fakeName.isEmpty(), "fakeName must not be empty");
		if (fakeName.charAt(0) != '[')
			fakeName = '[' + fakeName + ']';
		return new GameProfile(fakeId, fakeName);
	}

	@Nonnull
	private static UUID stringToId(@Nonnull String fakeName)
	{
		return new UUID(Hashing.md5().hashBytes(fakeName.getBytes(StandardCharsets.UTF_8)).asLong(), Hashing.sha1().hashBytes(fakeName.getBytes(StandardCharsets.UTF_8)).asLong());
	}

	/**
	 * Аннотацию ищет и по цепочке суперклассов: мод мог аннотировать базовый класс, а в
	 * стеке вызовов оказаться подкласс без собственной аннотации. Раньше в этом случае
	 * поиск по стеку завершался исключением, хотя аннотация у владельца мода была.
	 */
	@Nullable
	private static ModNexus findModNexus(@Nonnull Class<?> clazz)
	{
		for (Class<?> current = clazz; current != null; current = current.getSuperclass())
		{
			ModNexus annotation = current.getDeclaredAnnotation(ModNexus.class);
			if (annotation != null)
				return annotation;
		}
		return null;
	}

	@Nonnull
	private static ModNexus getModNexusAnnotation(@Nonnull Class<?> modNexusClass)
	{
		ModNexus annotation = findModNexus(modNexusClass);
		Preconditions.checkNotNull(annotation, "ModNexus annotation not found in class " + modNexusClass.getName() + " or its superclasses");
		Preconditions.checkArgument(!annotation.name().isEmpty(), "ModNexus.name() must not be empty");
		return annotation;
	}
}
