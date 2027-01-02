package com.gamerforea.eventhelper.util;

import com.gamerforea.eventhelper.EventHelper;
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
	private volatile boolean registered;
	// unregister() вызывается явно (например, при выходе игрока): после него менеджер
	// не должен снова подписаться на шину при первом add().
	private volatile boolean closed;
	private boolean registrationFailureLogged;

	public CooldownManager(long cooldown, @Nonnull TimeUnit timeUnit)
	{
		// toSeconds() - целочисленное деление, из-за которого кулдаун меньше секунды превращался в 0
		// (то есть полностью отключался). Считаем в миллисекундах и не даём округлиться до нуля.
		this(cooldown <= 0 ? 0 : Math.max(1, timeUnit.toMillis(cooldown) / 50));
	}

	public CooldownManager(long cooldownInTicks)
	{
		this.cooldown = Math.max(0, cooldownInTicks);
		// Подписка не может бросать исключение в конструктор: менеджер создают и в статических
		// инициализаторах модов, и на клиентской стороне, и во время остановки сервера, когда
		// шина FML уже недоступна - раньше один кулдаун ломал загрузку всего мода.
		this.tryRegister();
	}

	// Синхронизировано: add() могут дёргать из нескольких потоков (карта кулдаунов для
	// этого уже защищена монитором cooldowns), и без замка два потока одновременно
	// увидели бы !registered и подписали бы объект на шину дважды - тогда onTick
	// приходил бы дважды за тик и кулдаун истекал бы вдвое быстрее.
	/**
	 * Подписывает менеджер на серверный тик.
	 *
	 * @return true, если менеджер подписан
	 */
	private synchronized boolean tryRegister()
	{
		if (this.closed || this.registered || this.cooldown <= 0)
			return this.registered;

		try
		{
			FMLCommonHandler.instance().bus().register(this);
			this.registered = true;
			return true;
		}
		catch (Throwable throwable)
		{
			// Шина ещё не создана (менеджер построен слишком рано) или уже остановлена.
			// Сообщаем один раз и повторим попытку при первом add(): без подписки тики
			// не идут, и кулдаун никогда не закончится.
			if (!this.registrationFailureLogged)
			{
				this.registrationFailureLogged = true;
				EventHelper.LOGGER.warn("Cooldown manager is not registered on the tick bus yet, retrying on first use: {}", String.valueOf(throwable));
			}
			return false;
		}
	}

	/**
	 * Отписывает менеджер от шины событий. Обязательно вызывать, если менеджер создаётся
	 * на игрока/сущность/тайл: шина FML держит сильную ссылку и без этого объекта не соберёт GC.
	 */
	public final synchronized void unregister()
	{
		this.closed = true;
		if (this.registered)
		{
			this.registered = false;
			try
			{
				FMLCommonHandler.instance().bus().unregister(this);
			}
			catch (Throwable throwable)
			{
				// Шина уже остановлена (выгрузка мира/остановка сервера): отписка не нужна.
				EventHelper.LOGGER.debug("Failed unregistering cooldown manager: {}", String.valueOf(throwable));
			}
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

		// Вторая попытка подписки: если конструктор вызывали до готовности шины FML,
		// без этого тики не пошли бы и кулдаун стал бы вечным.
		if (!this.registered)
			this.tryRegister();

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
