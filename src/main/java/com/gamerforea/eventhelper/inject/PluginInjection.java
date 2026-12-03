package com.gamerforea.eventhelper.inject;

import org.bukkit.World;
import org.bukkit.entity.Player;

public interface PluginInjection
{
	boolean isInPrivate(World world, int x, int y, int z);

	boolean isPrivateMember(Player player, int x, int y, int z);

	boolean isPrivateOwner(Player player, int x, int y, int z);

	// EH-19: мир координат передаётся явно, старые реализации остаются рабочими
	default boolean isPrivateMember(Player player, World world, int x, int y, int z)
	{
		return this.isPrivateMember(player, x, y, z);
	}

	default boolean isPrivateOwner(Player player, World world, int x, int y, int z)
	{
		return this.isPrivateOwner(player, x, y, z);
	}
}
