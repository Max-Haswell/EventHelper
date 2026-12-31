package com.gamerforea.eventhelper.inject.wg;

import com.gamerforea.eventhelper.EventHelper;
import com.gamerforea.eventhelper.inject.PluginInjection;
import com.gamerforea.eventhelper.util.InjectionUtils;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.World;
import org.bukkit.entity.Player;

import javax.annotation.Nonnull;

public final class WGInjection
{
	public static PluginInjection getInjection()
	{
		Class<?> clazz = InjectionUtils.injectClass("WorldGuard", WGInjection.class);
		if (clazz != null)
			try
			{
				return (PluginInjection) clazz.newInstance();
			}
			catch (Throwable throwable)
			{
				EventHelper.LOGGER.error("Failed creating WorldGuard injection", throwable);
			}
		return null;
	}

	public static final class Inj implements PluginInjection
	{
		@Override
		public boolean isInPrivate(@Nonnull World world, int x, int y, int z)
		{
			for (ProtectedRegion region : WorldGuardPlugin.inst().getRegionManager(world).getApplicableRegions(new Vector(x, y, z)))
			{
				if (!region.getId().equals(ProtectedRegion.GLOBAL_REGION))
					return true;
			}
			return false;
		}

		@Override
		public boolean isPrivateMember(@Nonnull World world, @Nonnull Player player, int x, int y, int z)
		{
			WorldGuardPlugin wg = WorldGuardPlugin.inst();
			// Мир берётся из аргументов: раньше использовался мир игрока, и проверка уходила
			// в чужой менеджер регионов (например, для фейкового игрока из другого мира).
			return wg.getRegionManager(world).getApplicableRegions(new Vector(x, y, z)).isMemberOfAll(wg.wrapPlayer(player, true));
		}

		@Override
		public boolean isPrivateOwner(@Nonnull World world, @Nonnull Player player, int x, int y, int z)
		{
			WorldGuardPlugin wg = WorldGuardPlugin.inst();
			return wg.getRegionManager(world).getApplicableRegions(new Vector(x, y, z)).isOwnerOfAll(wg.wrapPlayer(player, true));
		}
	}
}
