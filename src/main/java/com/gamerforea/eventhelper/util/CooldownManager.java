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
	private boolean registered;

	public CooldownManager(long cooldown, @Nonnull TimeUnit timeUnit)
	{
		// toSeconds() - целочисленное деление, из-за которого кулдаун меньше секунды превращался в 0
		// (то есть полностью отключался). Считаем в миллисекундах и не даём округлиться до нуля.
		this(cooldown <= 0 ? 0 : Math.max(1, timeUnit.toMillis(cooldown) / 50));
	}

	public CooldownManager(long cooldownInTicks)
	{
		this.cooldown = Math.max(0, cooldownInTicks);
		if (this.cooldown > 0)
		{
			FMLCommonHandler.instance().bus().register(this);
			this.registered = true;
		}
	}

	/**
	 * Отписывает менеджер от шины событий. Обязательно вызывать, если менеджер создаётся
	 * на игрока/сущность/тайл: шина FML держит сильную ссылку и без этого объекта не соберёт GC.
	 */
	public final void unregister()
	{
		if (this.registered)
		{
			this.registered = false;
			FMLCommonHandler.instance().bus().unregister(this);
		}
	}

	public boolean canAdd(@Nonnull T key)
	{
		if (this.cooldown <= 0)
			return true;

		// Карта меняется из тика и из вызывающего кода (мод может спрашивать кулдаун
		// из асинхронной задачи) - без блокировки это порча структуры/ConcurrentModificationException.
		synchronized (this.cooldowns)
		{
			return !this.cooldowns.containsKey(key);
		}
	}

	public boolean add(@Nonnull T key)
	{
		if (this.cooldown <= 0)
			return true;

		synchronized (this.cooldowns)
		{
			if (this.cooldowns.containsKey(key))
				return false;

			this.cooldowns.put(key, this.cooldown);
			return true;
		}
	}

	public long getCooldown(@Nonnull T key)
	{
		if (this.cooldown <= 0)
			return 0;

		synchronized (this.cooldowns)
		{
			return this.cooldowns.get(key);
		}
	}

	@SubscribeEvent
	public void onTick(TickEvent.ServerTickEvent event)
	{
		if (event.phase != TickEvent.Phase.END)
			return;

		synchronized (this.cooldowns)
		{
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
}
