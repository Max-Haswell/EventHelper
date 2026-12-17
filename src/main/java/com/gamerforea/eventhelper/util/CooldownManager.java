package com.gamerforea.eventhelper.util;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import gnu.trove.iterator.TObjectLongIterator;
import gnu.trove.map.TObjectLongMap;
import gnu.trove.map.hash.TObjectLongHashMap;

import javax.annotation.Nonnull;
import java.util.concurrent.TimeUnit;

public class CooldownManager<T>
{
	private final TObjectLongMap<T> cooldowns = new TObjectLongHashMap<>();
	private final long cooldown;

	public CooldownManager(long cooldown, @Nonnull TimeUnit timeUnit)
	{
		this(toTicks(cooldown, timeUnit));
	}

	static long toTicks(long cooldown, @Nonnull TimeUnit timeUnit)
	{
		if (cooldown <= 0)
			return 0;

		// Round up: a positive duration shorter than one server tick must still
		// produce a cooldown, rather than being truncated to zero.
		long nanos = timeUnit.toNanos(cooldown);
		long nanosPerTick = TimeUnit.SECONDS.toNanos(1) / 20;
		return nanos / nanosPerTick + (nanos % nanosPerTick == 0 ? 0 : 1);
	}

	public CooldownManager(long cooldownInTicks)
	{
		this.cooldown = Math.max(0, cooldownInTicks);
		if (this.cooldown > 0)
			FMLCommonHandler.instance().bus().register(this);
	}

	public boolean canAdd(@Nonnull T key)
	{
		return this.cooldown <= 0 || !this.cooldowns.containsKey(key);
	}

	public boolean add(@Nonnull T key)
	{
		if (this.cooldown <= 0)
			return true;
		if (this.canAdd(key))
		{
			this.cooldowns.put(key, this.cooldown);
			return true;
		}
		return false;
	}

	public long getCooldown(@Nonnull T key)
	{
		return this.cooldown <= 0 ? 0 : this.cooldowns.get(key);
	}

	@SubscribeEvent
	public void onTick(TickEvent.ServerTickEvent event)
	{
		if (event.phase == TickEvent.Phase.END)
			for (TObjectLongIterator<T> iterator = this.cooldowns.iterator(); iterator.hasNext(); )
			{
				iterator.advance();
				long timer = iterator.value() - 1;
				if (timer <= 0)
					iterator.remove();
				else
					iterator.setValue(timer);
			}
	}
}
