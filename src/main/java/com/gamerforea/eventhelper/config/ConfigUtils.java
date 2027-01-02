package com.gamerforea.eventhelper.config;

import com.gamerforea.eventhelper.EventHelper;
import com.google.common.base.Preconditions;
import com.google.common.base.Strings;
import net.minecraftforge.common.config.ConfigCategory;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.File;
import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class ConfigUtils
{
	private static final String PACKAGE_DEFAULT = "default";
	private static final Set<Class<?>> LOADED_CONFIG_CLASSES = Collections.synchronizedSet(new HashSet<>());
	private static final Map<String, Configuration> CONFIGS = new ConcurrentHashMap<>();

	public static Set<String> reloadAllConfigs()
	{
		Set<String> configNames = new TreeSet<>();
		Set<String> reloadedFiles = new HashSet<>();
		Set<Class<?>> configClasses;
		synchronized (LOADED_CONFIG_CLASSES)
		{
			configClasses = new HashSet<>(LOADED_CONFIG_CLASSES);
		}

		for (Class<?> configClass : configClasses)
		{
			try
			{
				String configName = getConfigName(configClass);
				// Файл перечитывается один раз, даже если из него читаются несколько классов,
				// а поля каждого класса перечитываются всегда.
				LOADED_CONFIG_CLASSES.add(configClass);
				readConfigProperties(getConfig(configName, reloadedFiles.add(configName)), configClass);
				configNames.add(configName);
			}
			catch (Throwable throwable)
			{
				// Раньше ошибка молча глоталась, и админ видел "config has been reloaded"
				// даже если конфиг не прочитался.
				EventHelper.LOGGER.error("Failed reloading config of class {}", configClass.getName(), throwable);
			}
		}
		return configNames;
	}

	@Nonnull
	public static <T extends Collection<String>> T readStringCollection(
			@Nonnull Configuration cfg,
			@Nonnull String name, @Nonnull String category, @Nonnull String comment, @Nonnull T def)
	{
		String[] temp = cfg.getStringList(name, category, def.toArray(new String[0]), comment);
		List<String> previous = new ArrayList<>(def);
		try
		{
			def.clear();
			Collections.addAll(def, temp);
		}
		catch (RuntimeException e)
		{
			try
			{
				def.clear();
				def.addAll(previous);
			}
			catch (RuntimeException ignored)
			{
				// Восстановить не удалось (например, коллекция неизменяема) - пробрасываем исходную ошибку.
			}
			throw e;
		}
		return def;
	}

	@Nonnull
	public static Configuration getConfig(@Nonnull Class<?> configClass)
	{
		return getConfig(getConfigName(configClass));
	}

	@Nonnull
	public static Configuration getConfig(@Nonnull String cfgName)
	{
		return getConfig(cfgName, false);
	}

	/**
	 * Возвращает кэшированный конфиг - один экземпляр {@link Configuration} на файл.
	 *
	 * <p>При {@code reload = true} файл перечитывается тем же экземпляром через
	 * {@link Configuration#load()}: Forge заново разбирает файл целиком. Подменять экземпляр
	 * нельзя - моды держат ссылку, полученную из {@link #getConfig(String)}, и после подмены
	 * продолжали бы читать старые значения и затирать файл своим {@code save()}.</p>
	 */
	@Nonnull
	public static synchronized Configuration getConfig(@Nonnull String cfgName, boolean reload)
	{
		Configuration cfg = CONFIGS.get(cfgName);
		if (cfg == null)
		{
			File file = new File(EventHelper.cfgDir, cfgName + ".cfg");
			// Каталог Events/ может отсутствовать (свежая установка): Configuration сам его
			// не создаёт, и настройки молча не сохранялись.
			File dir = file.getParentFile();
			if (dir != null && !dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory())
				EventHelper.LOGGER.warn("Failed creating config directory {}", dir);

			cfg = new Configuration(file);
			cfg.load();
			CONFIGS.put(cfgName, cfg);
		}
		else if (reload)
		{
			cfg.load();
		}

		return cfg;
	}

	public static void readConfig(@Nonnull Class<?> configClass)
	{
		readConfig(configClass, false);
	}

	public static void readConfig(@Nonnull Class<?> configClass, @Nonnull String configName)
	{
		readConfig(configClass, configName, false);
	}

	public static void readConfig(@Nonnull Class<?> configClass, boolean reload)
	{
		readConfig(configClass, getConfigName(configClass), reload);
	}

	public static void readConfig(@Nonnull Class<?> configClass, @Nonnull String configName, boolean reload)
	{
		if (!LOADED_CONFIG_CLASSES.add(configClass) && !reload)
			return;

		// Раньше флаг reload здесь терялся (getConfig без аргумента), и /reloadallconfigs
		// перечитывал значения из уже загруженного в память Configuration, а не с диска.
		readConfigProperties(getConfig(configName, reload), configClass);
	}

	/**
	 * Перечитывает значения полей класса из уже загруженного {@link Configuration}.
	 */
	public static void readConfigProperties(@Nonnull Configuration cfg, @Nonnull Class<?> configClass)
	{
		try
		{
			// Поля читаются по всей цепочке суперклассов: раньше смотрелись только
			// объявленные в самом классе, и аннотированные поля базового класса молча
			// игнорировались (а имя конфига для подкласса без собственного @Config
			// вообще не находилось - теперь @Config помечен @Inherited).
			for (Class<?> current = configClass; current != null && current != Object.class; current = current.getSuperclass())
			{
				for (Field field : current.getDeclaredFields())
				{
					try
					{
						readConfigProperty(cfg, field);
					}
					catch (Throwable throwable)
					{
						EventHelper.LOGGER.error("Failed reading property {} in config {}", field, cfg.getConfigFile().getName(), throwable);
					}
				}
			}
		}
		catch (Throwable throwable)
		{
			EventHelper.LOGGER.error("Failed reading config {}", cfg.getConfigFile().getName(), throwable);
		}
		cfg.save();
	}

	private static void readConfigProperty(@Nonnull Configuration cfg, @Nonnull Field field)
			throws IllegalAccessException
	{
		if (!Modifier.isStatic(field.getModifiers()))
		{
			for (Annotation declaredAnnotation : field.getDeclaredAnnotations())
				Preconditions.checkArgument(!isConfigAnnotation(declaredAnnotation.annotationType()), field + " must be static to be read from config");

			return;
		}

		if (Modifier.isStatic(field.getModifiers()))
		{
			field.setAccessible(true);

			// Раньше этот случай обещали запретить, но не запрещали: все аннотации
			// применялись по очереди, и поле успевало измениться одной из них до того,
			// как вторая падала на проверке типа. Теперь отказ происходит до применения.
			int configAnnotations = 0;
			for (Annotation declaredAnnotation : field.getDeclaredAnnotations())
			{
				if (isConfigAnnotation(declaredAnnotation.annotationType()))
					configAnnotations++;
			}
			Preconditions.checkArgument(configAnnotations <= 1, field + " must have at most one config annotation");

			for (Annotation declaredAnnotation : field.getDeclaredAnnotations())
			{

				Class<? extends Annotation> annotationType = declaredAnnotation.annotationType();
				if (annotationType == ConfigBoolean.class)
				{
					checkType(field, boolean.class);
					checkNotFinal(field);

					ConfigBoolean annotation = (ConfigBoolean) declaredAnnotation;
					String name = annotation.name().isEmpty() ? field.getName() : annotation.name();
					tryMoveProperty(cfg, name, annotation.category(), annotation.oldName(), annotation.oldCategory());

					boolean defaultValue = field.getBoolean(null);
					boolean value = cfg.getBoolean(name, annotation.category(), defaultValue, annotation.comment());
					field.setBoolean(null, value);
				}
				else if (annotationType == ConfigFloat.class)
				{
					checkType(field, float.class);
					checkNotFinal(field);

					ConfigFloat annotation = (ConfigFloat) declaredAnnotation;
					checkFloatRange(field, annotation.min(), annotation.max());
					String name = annotation.name().isEmpty() ? field.getName() : annotation.name();
					tryMoveProperty(cfg, name, annotation.category(), annotation.oldName(), annotation.oldCategory());

					float defaultValue = field.getFloat(null);
					float value = cfg.getFloat(name, annotation.category(), defaultValue, annotation.min(), annotation.max(), annotation.comment());
					field.setFloat(null, value);
				}
				else if (annotationType == ConfigInt.class)
				{
					checkType(field, int.class);
					checkNotFinal(field);

					ConfigInt annotation = (ConfigInt) declaredAnnotation;
					checkIntRange(field, annotation.min(), annotation.max());
					String name = annotation.name().isEmpty() ? field.getName() : annotation.name();
					tryMoveProperty(cfg, name, annotation.category(), annotation.oldName(), annotation.oldCategory());

					int defaultValue = field.getInt(null);
					int value = cfg.getInt(name, annotation.category(), defaultValue, annotation.min(), annotation.max(), annotation.comment());
					field.setInt(null, value);
				}
				else if (annotationType == ConfigString.class)
				{
					checkType(field, String.class);
					checkNotFinal(field);

					ConfigString annotation = (ConfigString) declaredAnnotation;
					String name = annotation.name().isEmpty() ? field.getName() : annotation.name();
					tryMoveProperty(cfg, name, annotation.category(), annotation.oldName(), annotation.oldCategory());

					String defaultValue = (String) field.get(null);
					String value = cfg.getString(name, annotation.category(), defaultValue, annotation.comment());
					field.set(null, value);
				}
				else if (annotationType == ConfigItemBlockList.class)
				{
					checkType(field, ItemBlockList.class);

					ConfigItemBlockList annotation = (ConfigItemBlockList) declaredAnnotation;
					String name = annotation.name().isEmpty() ? field.getName() : annotation.name();
					tryMoveProperty(cfg, name, annotation.category(), annotation.oldName(), annotation.oldCategory());

					ItemBlockList list = (ItemBlockList) field.get(null);
					Objects.requireNonNull(list, field + " value must not be null");
					Set<String> values = readStringCollection(cfg, name, annotation.category(), annotation.comment(), new HashSet<>(list.getRaw()));
					// Один вызов вместо clear() + addRaw(): между ними список выглядел пустым,
					// и проверка в этом окне считала, что запрещённых блоков нет.
					list.setRaw(values);
				}
				else if (annotationType == ConfigClassSet.class)
				{
					checkType(field, ClassSet.class);

					ConfigClassSet annotation = (ConfigClassSet) declaredAnnotation;
					String name = annotation.name().isEmpty() ? field.getName() : annotation.name();
					tryMoveProperty(cfg, name, annotation.category(), annotation.oldName(), annotation.oldCategory());

					ClassSet<?> classSet = (ClassSet<?>) field.get(null);
					Objects.requireNonNull(classSet, field + " value must not be null");
					Set<String> values = readStringCollection(cfg, name, annotation.category(), annotation.comment(), new HashSet<>(classSet.getRaw()));
					// См. ItemBlockList#setRaw: пустой набор в окне перезагрузки означал бы
					// "запрещённых классов нет".
					classSet.setRaw(values);
				}
				else if (annotationType == ConfigEnum.class)
				{
					checkType(field, Enum.class);
					checkNotFinal(field);

					ConfigEnum annotation = (ConfigEnum) declaredAnnotation;
					String name = annotation.name().isEmpty() ? field.getName() : annotation.name();
					tryMoveProperty(cfg, name, annotation.category(), annotation.oldName(), annotation.oldCategory());

					Enum<?> defaultValue = (Enum<?>) field.get(null);
					Objects.requireNonNull(defaultValue, field + " value must not be null");
					String valueName = cfg.getString(name, annotation.category(), defaultValue.name(), annotation.comment());
					try
					{
						Enum<?> value = Enum.valueOf(defaultValue.getDeclaringClass(), valueName);
						field.set(null, value);
					}
					catch (IllegalArgumentException e)
					{
						// Опечатка в значении не должна печатать стектрейс и оставлять поле
						// с неопределённым значением молча.
						EventHelper.LOGGER.warn(
							"Invalid value '{}' for enum property '{}' in config {}, keeping '{}'",
							valueName, name, cfg.getConfigFile().getName(), defaultValue.name()
						);
					}
				}
				else if (annotationType == ConfigStringCollection.class)
				{
					checkType(field, Collection.class);
					checkStringCollectionType(field);

					ConfigStringCollection annotation = (ConfigStringCollection) declaredAnnotation;
					String name = annotation.name().isEmpty() ? field.getName() : annotation.name();
					tryMoveProperty(cfg, name, annotation.category(), annotation.oldName(), annotation.oldCategory());

					Collection<String> collection = (Collection<String>) field.get(null);
					Objects.requireNonNull(collection, field + " value must not be null");
					readStringCollection(cfg, name, annotation.category(), annotation.comment(), collection);
				}
			}
		}
	}

	/**
	 * Конкретный неверный тип параметра коллекции отклоняется до чтения: раньше
	 * {@code Collection<Integer>} молча заполнялся строками (erasure), а при непустой
	 * коллекции чтение падало ArrayStoreException уже без понятной причины. Сырые типы,
	 * подклассы и wildcard'ы не проверяются - для них тип из объявления поля не получить.
	 */
	private static void checkStringCollectionType(@Nonnull Field field)
	{
		Type genericType = field.getGenericType();
		if (!(genericType instanceof ParameterizedType))
			return;

		Type[] arguments = ((ParameterizedType) genericType).getActualTypeArguments();
		if (arguments.length == 1 && arguments[0] instanceof Class && arguments[0] != String.class)
			throw new IllegalArgumentException(field + " @ConfigStringCollection requires a Collection<String> (real type argument is " + arguments[0] + ')');
	}

	private static boolean isConfigAnnotation(@Nonnull Class<? extends Annotation> annotationType)
	{
		return annotationType == ConfigBoolean.class
			|| annotationType == ConfigFloat.class
			|| annotationType == ConfigInt.class
			|| annotationType == ConfigString.class
			|| annotationType == ConfigItemBlockList.class
			|| annotationType == ConfigClassSet.class
			|| annotationType == ConfigEnum.class
			|| annotationType == ConfigStringCollection.class;
	}

	private static void checkType(@Nonnull Field field, @Nonnull Class<?> expectedType)
	{
		Class<?> type = field.getType();
		Preconditions.checkArgument(expectedType == type || expectedType.isAssignableFrom(type), field + " type must be " + expectedType + " ( real type is " + type + ')');
	}

	private static void checkIntRange(@Nonnull Field field, int min, int max)
	{
		Preconditions.checkArgument(min <= max, field + " @ConfigInt requires min <= max (min = " + min + ", max = " + max + ')');
	}

	private static void checkFloatRange(@Nonnull Field field, float min, float max)
	{
		Preconditions.checkArgument(min <= max, field + " @ConfigFloat requires min <= max (min = " + min + ", max = " + max + ')');
	}

	private static void checkNotFinal(@Nonnull Field field)
	{
		int modifiers = field.getModifiers();
		Preconditions.checkArgument(!Modifier.isFinal(modifiers), field + " must not be final");
	}

	private static boolean tryMoveProperty(
			@Nonnull Configuration cfg,
			@Nonnull String newName,
			@Nonnull String newCategory, @Nullable String oldName, @Nullable String oldCategory)
	{
		if (newName.isEmpty() || newCategory.isEmpty())
			return false;

		if (Strings.isNullOrEmpty(oldCategory))
			oldCategory = newCategory;
		if (Strings.isNullOrEmpty(oldName))
			oldName = newName;

		if (newName.equalsIgnoreCase(oldName) && newCategory.equalsIgnoreCase(oldCategory))
			return false;

		if (cfg.hasKey(newCategory, newName) || !cfg.hasKey(oldCategory, oldName))
			return false;

		ConfigCategory prevCategory = cfg.getCategory(oldCategory);
		if (prevCategory.containsKey(oldName))
		{
			Property property = prevCategory.remove(oldName);
			property.setName(newName);

			ConfigCategory category;
			if (newCategory.equalsIgnoreCase(oldCategory))
				category = prevCategory;
			else
			{
				category = cfg.getCategory(newCategory);
				if (prevCategory.isEmpty())
					cfg.removeCategory(prevCategory);
			}

			category.put(newName, property);

			return true;
		}

		return false;
	}

	@Nonnull
	private static String getConfigName(@Nonnull Class<?> configClass)
	{
		Config annotation = configClass.getAnnotation(Config.class);
		Objects.requireNonNull(annotation, "Annotation " + Config.class.getName() + " not found for class " + configClass.getName());
		String cfgName = annotation.name();
		if (Strings.isNullOrEmpty(cfgName))
			cfgName = getPackageName(configClass.getName());
		Preconditions.checkArgument(!Strings.isNullOrEmpty(cfgName), "Config name for class " + configClass.getName() + " is not determined");
		return cfgName;
	}

	@Nonnull
	private static String getPackageName(@Nullable String className)
	{
		if (Strings.isNullOrEmpty(className))
			return PACKAGE_DEFAULT;
		int classDelimeterIndex = className.lastIndexOf('.');
		if (classDelimeterIndex == -1)
			return PACKAGE_DEFAULT;
		String packageName = className.substring(0, classDelimeterIndex);
		if (Strings.isNullOrEmpty(packageName))
			return PACKAGE_DEFAULT;
		int packageDelimeterIndex = packageName.lastIndexOf('.');
		if (packageDelimeterIndex == -1)
			return packageName;
		String simplePackageName = packageName.substring(packageDelimeterIndex + 1);
		return Strings.isNullOrEmpty(simplePackageName) ? PACKAGE_DEFAULT : simplePackageName;
	}
}
