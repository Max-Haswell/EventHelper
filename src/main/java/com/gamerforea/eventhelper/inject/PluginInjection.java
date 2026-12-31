package com.gamerforea.eventhelper.inject;

import org.bukkit.World;
import org.bukkit.entity.Player;

import javax.annotation.Nonnull;

public interface PluginInjection
{
	boolean isInPrivate(@Nonnull World world, int x, int y, int z);

	boolean isPrivateMember(@Nonnull World world, @Nonnull Player player, int x, int y, int z);

	boolean isPrivateOwner(@Nonnull World world, @Nonnull Player player, int x, int y, int z);

	/**
	 * Совместимость с 1.7.10-1.13.1: тогда мир не передавался, а брался из игрока.
	 *
	 * <p>Метод оставлен, чтобы моды, собранные под старую версию, не падали с
	 * {@link NoSuchMethodError}. Для инъекций, собранных под старую версию (они реализуют
	 * только этот вариант), {@link com.gamerforea.eventhelper.inject.InjectionManager}
	 * сам переходит на него - см. обработку {@link AbstractMethodError}.</p>
	 *
	 * @deprecated мир надо передавать явно: у фейкового игрока он может не совпадать
	 * с миром блока
	 */
	@Deprecated
	default boolean isPrivateMember(@Nonnull Player player, int x, int y, int z)
	{
		return this.isPrivateMember(player.getWorld(), player, x, y, z);
	}

	/**
	 * @deprecated см. {@link #isPrivateMember(Player, int, int, int)}
	 */
	@Deprecated
	default boolean isPrivateOwner(@Nonnull Player player, int x, int y, int z)
	{
		return this.isPrivateOwner(player.getWorld(), player, x, y, z);
	}
}
