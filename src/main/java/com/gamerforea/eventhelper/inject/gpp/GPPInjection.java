package com.gamerforea.eventhelper.inject.gpp;

import com.gamerforea.eventhelper.EventHelper;
import com.gamerforea.eventhelper.inject.PluginInjection;
import com.gamerforea.eventhelper.util.InjectionUtils;
import net.kaikk.mc.gpp.Claim;
import net.kaikk.mc.gpp.GriefPreventionPlus;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import javax.annotation.Nonnull;

public final class GPPInjection
{
	public static PluginInjection getInjection()
	{
		Class<?> clazz = InjectionUtils.injectClass("GriefPreventionPlus", GPPInjection.class);
		if (clazz != null)
			try
			{
				return (PluginInjection) clazz.newInstance();
			}
			catch (Throwable throwable)
			{
				EventHelper.LOGGER.error("Failed creating GriefPreventionPlus injection", throwable);
			}
		return null;
	}

	public static final class Inj implements PluginInjection
	{
		@Override
		public boolean isInPrivate(@Nonnull World world, int x, int y, int z)
		{
			return getClaim(world, x, y, z) != null;
		}

		@Override
		public boolean isPrivateMember(@Nonnull World world, @Nonnull Player player, int x, int y, int z)
		{
			Claim claim = getClaim(world, x, y, z);
			// canBuild учитывает владельца, доверенных игроков, публичные права,
			// подзоны и режим ignoreClaims - раньше членом клейма считался только владелец.
			return claim == null || claim.canBuild(player) == null;
		}

		@Override
		public boolean isPrivateOwner(@Nonnull World world, @Nonnull Player player, int x, int y, int z)
		{
			Claim claim = getClaim(world, x, y, z);
			return claim != null && player.getUniqueId().equals(claim.getOwnerID());
		}

		private static Claim getClaim(@Nonnull World world, int x, int y, int z)
		{
			return GriefPreventionPlus.getInstance().getDataStore().getClaimAt(new Location(world, x, y, z), false);
		}
	}
}
