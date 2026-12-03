package com.gamerforea.eventhelper.util;

/**
 * EH-17: сервер работает на Java 8, где StackWalker недоступен.
 * SecurityManager.getClassContext() - самый дешёвый способ получить стек вызовов на Java 8
 * (он не создаёт StackTraceElement[]), поэтому механизм сохранён,
 * а повторные обходы стека убраны кэшем в {@link com.gamerforea.eventhelper.nexus.NexusUtils}.
 */
public final class ReflectionUtils extends SecurityManager
{
	private static final ReflectionUtils INSTANCE = new ReflectionUtils();

	public static Class[] getCallingClasses()
	{
		return INSTANCE.getClassContext();
	}
}
