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

public final class ItemBlockList
{
	private static final String[] DEFAULT_VALUES = { "minecraft:bedrock", "modid:block_name@meta" };
	private static final char SEPARATOR = '@';
	private static final int ALL_META = -1;

	private final Set<String> rawSet = new HashSet<>();
	private final Map<Item, TIntSet> items = new HashMap<>();
	private final Map<Block, TIntSet> blocks = new HashMap<>();
	private boolean loaded = true;
	private boolean warnedNotReady;

	public ItemBlockList()
	{
		this(false);
	}

	public ItemBlockList(boolean initWithDefaultValues)
	{
		if (initWithDefaultValues)
			this.addRaw(Arrays.asList(DEFAULT_VALUES));
	}

	public void clear()
	{
		this.loaded = true;
		this.items.clear();
		this.blocks.clear();
		this.rawSet.clear();
	}

	public Set<String> getRaw()
	{
		return Collections.unmodifiableSet(this.rawSet);
	}

	public void addRaw(@Nonnull Collection<String> strings)
	{
		this.loaded = false;
		this.items.clear();
		this.blocks.clear();
		this.rawSet.addAll(strings);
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
		return item instanceof ItemBlock && this.contains(Block.getBlockFromItem(item), meta) || contains(this.items, item, meta);
	}

	public boolean contains(@Nonnull Block block, int meta)
	{
		this.load();
		return contains(this.blocks, block, meta);
	}

	private void load()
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

		FMLControlledNamespacedRegistry<Item> itemRegistry = GameData.getItemRegistry();
		FMLControlledNamespacedRegistry<Block> blockRegistry = GameData.getBlockRegistry();

		// Разбор идёт в локальные карты, а this.loaded ставится только в самом конце:
		// раньше флаг поднимался до разбора, и список, на котором разбор прервался
		// исключением, больше никогда не перечитывался (оставался полупустым).
		Map<Item, TIntSet> items = new HashMap<>();
		Map<Block, TIntSet> blocks = new HashMap<>();

		for (String raw : this.rawSet)
		{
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

		this.items.clear();
		this.items.putAll(items);
		this.blocks.clear();
		this.blocks.putAll(blocks);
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
