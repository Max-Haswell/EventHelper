package com.gamerforea.eventhelper.config;

import com.gamerforea.eventhelper.EventHelper;
import com.google.common.base.Preconditions;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Iterator;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.stream.Collectors;

public final class ClassSet<T> implements Iterable<Class<? extends T>>
{
	// CopyOnWriteArraySet: набор переписывается при /reloadallconfigs, а contains/iterator
	// вызываются из обработчиков мода - обычный HashSet дал бы ConcurrentModificationException
	// в итераторе и "рваный" ответ в contains.
	private volatile Set<Class<? extends T>> classes = new CopyOnWriteArraySet<>();
	private final Class<T> baseClass;

	public ClassSet(@Nonnull Class<T> baseClass)
	{
		Preconditions.checkNotNull(baseClass, "baseClass must not be null");
		this.baseClass = baseClass;
		Preconditions.checkArgument(baseClass != Class.class, "baseClass must not be java.lang.Class");
	}

	public boolean isEmpty()
	{
		return this.classes.isEmpty();
	}

	public boolean contains(@Nullable T instance)
	{
		return instance != null && this.contains((Class<? extends T>) instance.getClass());
	}

	public boolean contains(@Nullable Class<? extends T> clazz)
	{
		return this.contains(clazz, true);
	}

	public boolean contains(@Nullable T instance, boolean checkHierarchy)
	{
		return instance != null && this.contains((Class<? extends T>) instance.getClass(), checkHierarchy);
	}

	public boolean contains(@Nullable Class<? extends T> clazz, boolean checkHierarchy)
	{
		if (clazz == null)
			return false;

		if (this.baseClass.isAssignableFrom(clazz))
		{
			if (this.classes.contains(clazz))
				return true;

			if (checkHierarchy)
				for (Class<? extends T> aClass : this.classes)
				{
					if (aClass.isAssignableFrom(clazz))
						return true;
				}
		}

		return false;
	}

	@Override
	public Iterator<Class<? extends T>> iterator()
	{
		return this.classes.iterator();
	}

	public void clear()
	{
		this.classes = new CopyOnWriteArraySet<>();
	}

	/**
	 * Заменяет набор классов одной операцией (так его обновляет {@link ConfigUtils}).
	 *
	 * <p>Через {@code clear()} + {@code addRaw()} этого делать нельзя: между вызовами набор
	 * пуст, и проверка в этом окне (например, во время {@code /reloadallconfigs}) ответит
	 * "класс не запрещён", хотя правило из конфига осталось.</p>
	 */
	public void setRaw(@Nonnull Collection<String> classNames)
	{
		Set<Class<? extends T>> classes = new CopyOnWriteArraySet<>();
		this.parseInto(classes, classNames);
		this.classes = classes;
	}

	public boolean add(@Nonnull Class<? extends T> clazz)
	{
		return this.baseClass.isAssignableFrom(clazz) && this.classes.add(clazz);
	}

	public void addRaw(@Nonnull Collection<String> classNames)
	{
		this.parseInto(this.classes, classNames);
	}

	private void parseInto(@Nonnull Set<Class<? extends T>> target, @Nonnull Collection<String> classNames)
	{
		for (String className : classNames)
		{
			try
			{
				// initialize = false: чтение конфига (preInit) не должно запускать
				// статические инициализаторы перечисленных классов раньше времени -
				// у класса, чей <clinit> зависит от реестров/мира, инициализация падала,
				// и класс выпадал из списка даже при существовании. Для проверки
				// assignability инициализация не нужна, она произойдёт при реальном использовании.
				Class<?> clazz = Class.forName(className, false, ClassSet.class.getClassLoader());
				if (this.baseClass.isAssignableFrom(clazz))
					target.add((Class<? extends T>) clazz);
				else if (EventHelper.debug)
					EventHelper.LOGGER.warn("Class {} is not assignable from {}", className, this.baseClass.getName());
			}
			catch (Throwable throwable)
			{
				// Не только ClassNotFoundException: у класса может отсутствовать зависимость
				// (NoClassDefFoundError/LinkageError), и тогда рушилось чтение всего конфига.
				if (EventHelper.debug || !(throwable instanceof ClassNotFoundException))
					EventHelper.LOGGER.warn("Failed loading class {}: {}", className, throwable.toString());
			}
		}
	}

	public Set<String> getRaw()
	{
		return this.classes.stream().map(Class::getName).collect(Collectors.toSet());
	}
}
