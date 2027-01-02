package com.gamerforea.eventhelper.config;

import com.gamerforea.eventhelper.EventHelper;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.LoaderState;
import cpw.mods.fml.common.registry.FMLControlledNamespacedRegistry;
import cpw.mods.fml.common.registry.GameData;
import gnu.trove.set.TIntSet;
import gnu.trove.set.hash.TIntHashSet;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import org.apache.commons.lang3.StringUtils;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.*;
import java.util.concurrent.CopyOnWriteArraySet;

public final class ItemBlockList
{
	private static final String[] DEFAULT_VALUES = { "minecraft:bedrock", "modid:block_name@meta" };
	private static final char SEPARATOR = '@';
	private static final int ALL_META = -1;

	// CopyOnWriteArraySet: load() читает набор в том потоке, который спрашивает список,
	// а /reloadallconfigs переписывает его с главного - обычный HashSet дал бы
	// ConcurrentModificationException прямо в contains().
	private volatile Set<String> rawSet = new CopyOnWriteArraySet<>();
	// Разобранные списки публикуются целой ссылкой (см. load()): мод может спрашивать
	// список из другого потока (взрыв, асинхронная задача), и промежуточное состояние
	// "карты уже очищены, но ещё не заполнены" читалось как "запрещённых блоков нет".
	private volatile Map<Item, TIntSet> items = Collections.emptyMap();
	private volatile Map<Block, TIntSet> blocks = Collections.emptyMap();
	private volatile boolean loaded = true;
	private volatile boolean warnedNotReady;

	public ItemBlockList()
	{
		this(false);
	}

	public ItemBlockList(boolean initWithDefaultValues)
	{
		if (initWithDefaultValues)
			this.addRaw(Arrays.asList(DEFAULT_VALUES));
	}

	public synchronized void clear()
	{
		this.rawSet = new CopyOnWriteArraySet<>();
		this.loaded = true;
		this.items = Collections.emptyMap();
		this.blocks = Collections.emptyMap();
	}

	public Set<String> getRaw()
	{
		// Снимок, а не живая обёртка: раньше возвращалась обёртка над внутренним набором,
		// которая после addRaw() менялась "сама", а после setRaw() (набор заменяется
		// целиком) навсегда оставалась со старым содержимым. У ClassSet всегда был снимок.
		return Collections.unmodifiableSet(new CopyOnWriteArraySet<>(this.rawSet));
	}

	public synchronized void addRaw(@Nonnull Collection<String> strings)
	{
		this.loaded = false;
		this.items = Collections.emptyMap();
		this.blocks = Collections.emptyMap();
		this.rawSet.addAll(strings);
	}

	/**
	 * Заменяет весь набор строк одной операцией.
	 *
	 * <p>Через {@code clear()} + {@code addRaw()} это делать нельзя: между вызовами список
	 * выглядит "загруженным и пустым", и проверка, попавшая в это окно (например, во время
	 * {@code /reloadallconfigs}), считает, что запрещённых блоков нет - правило из конфига
	 * молча перестаёт работать. Так же набор обновляет {@link ConfigUtils}.</p>
	 */
	public synchronized void setRaw(@Nonnull Collection<String> strings)
	{
		Set<String> raw = new CopyOnWriteArraySet<>(strings);
		this.rawSet = raw;
		this.items = Collections.emptyMap();
		this.blocks = Collections.emptyMap();
		this.loaded = false;
	}

	public boolean isEmpty()
	{
		this.load();
		// Реестры ещё не готовы: список не пуст, а неизвестен - не даём вызывающему
		// сделать вывод "ограничений нет" по пустому списку.
		return this.loaded && this.items.isEmpty() && this.blocks.isEmpty();
	}

	public boolean contains(@Nullable ItemStack stack)
	{
		return stack != null && this.contains(stack.getItem(), stack.getItemDamage());
	}

	public boolean contains(@Nonnull Item item, int meta)
	{
		this.load();
		// Ссылки читаются по одной: разбор может подменить карты прямо во время проверки.
		if (item instanceof ItemBlock && contains(this.blocks, Block.getBlockFromItem(item), meta))
			return true;
		return contains(this.items, item, meta);
	}

	public boolean contains(@Nonnull Block block, int meta)
	{
		this.load();
		return contains(this.blocks, block, meta);
	}

	private void load()
	{
		// Быстрый путь без блокировки: флаг volatile, набор публикуется одной ссылкой.
		if (this.loaded)
			return;

		// Медленный путь под замком: иначе читатель мог разобрать набор, пока addRaw/setRaw
		// его ещё заполняли, и поставить loaded = true - список остался бы устаревшим навсегда
		// (правило из конфига не применялось до следующей перезагрузки).
		synchronized (this)
		{
			if (this.loaded)
				return;

			// Реестры игры заполняются не сразу: если разобрать список раньше (например,
			// при чтении конфига в preInit), он навсегда останется пустым.
			if (!Loader.instance().hasReachedState(LoaderState.AVAILABLE))
			{
				if (!this.warnedNotReady)
				{
					this.warnedNotReady = true;
					EventHelper.LOGGER.warn("Item/block list requested before game registries are ready, loading deferred");
				}
				return;
			}

			this.loadLocked();
		}
	}

	private void loadLocked()
	{
		FMLControlledNamespacedRegistry<Item> itemRegistry = GameData.getItemRegistry();
		FMLControlledNamespacedRegistry<Block> blockRegistry = GameData.getBlockRegistry();

		// Разбор идёт в локальные карты, а this.loaded ставится только в самом конце:
		// раньше флаг поднимался до разбора, и список, на котором разбор прервался
		// исключением, больше никогда не перечитывался (оставался полупустым).
		Map<Item, TIntSet> items = new HashMap<>();
		Map<Block, TIntSet> blocks = new HashMap<>();

		for (String raw : this.rawSet)
		{
			if (raw == null)
				continue;

			String s = raw.trim();
			if (s.isEmpty())
				continue;

			try
			{
				String[] parts = StringUtils.split(s, SEPARATOR);
				if (parts == null || parts.length == 0)
					continue;

				String name = parts[0];
				int meta = parts.length > 1 ? safeParseInt(parts[1]) : ALL_META;
				Item item = itemRegistry.getObject(name);
				Block block = blockRegistry.getObject(name);

				if (item != null)
					put(items, item, meta);
				if (block != null && block != Blocks.air)
					put(blocks, block, meta);

				if (EventHelper.debug && item == null && (block == null || block == Blocks.air))
					EventHelper.LOGGER.warn("Item/block {} not found", name);
			}
			catch (Throwable throwable)
			{
				EventHelper.LOGGER.warn("Failed parsing item/block entry '{}': {}", s, String.valueOf(throwable));
			}
		}

		// Публикация одной ссылкой: читатель видит либо старый список, либо готовый новый,
		// но никогда - пустую карту посередине.
		this.items = items;
		this.blocks = blocks;
		this.loaded = true;
	}

	private static <K> boolean put(Map<K, TIntSet> map, K key, int value)
	{
		TIntSet set = map.get(key);
		if (set == null)
			map.put(key, set = new TIntHashSet());
		return set.add(value);
	}

	private static <K> boolean contains(Map<K, TIntSet> map, K key, int value)
	{
		TIntSet set = map.get(key);
		return set != null && (set.contains(value) || set.contains(ALL_META));
	}

	private static int safeParseInt(String s)
	{
		try
		{
			return Integer.parseInt(s);
		}
		catch (Throwable throwable)
		{
			// Опечатка в мете раньше молча расширяла правило до всего предмета/блока.
			EventHelper.LOGGER.warn("Invalid metadata '{}' in item/block list, ALL metadata is assumed", s);
			return ALL_META;
		}
	}
}
