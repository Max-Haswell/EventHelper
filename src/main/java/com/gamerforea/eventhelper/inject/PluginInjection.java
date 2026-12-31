package com.gamerforea.eventhelper.inject;

import org.bukkit.World;
import org.bukkit.entity.Player;

import javax.annotation.Nonnull;

public interface PluginInjection
{
	boolean isInPrivate(@Nonnull World world, int x, int y, int z);

	boolean isPrivateMember(@Nonnull World world, @Nonnull Player player, int x, int y, int z);

	boolean isPrivateOwner(@Nonnull World world, @Nonnull Player player, int x, int y, int z);
}
