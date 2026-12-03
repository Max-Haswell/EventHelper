package com.gamerforea.eventhelper.util;

import com.gamerforea.eventhelper.config.ConfigUtils;
import com.gamerforea.eventhelper.fake.FakePlayerContainer;
import com.mojang.authlib.GameProfile;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.ReflectionHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.projectile.EntityThrowable;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.world.WorldEvent;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

public final class FastUtils
{
	private static final Map<WorldServer, Map<GameProfile, FakePlayer>> FAKE_CACHE = new HashMap<>();
	private static volatile boolean worldListenerRegistered;

	@Deprecated
	@Nonnull
	public static Configuration getConfig(@Nonnull String cfgName)
	{
		return ConfigUtils.getConfig(cfgName);
	}

	public static void stopPotionEffect(@Nonnull EntityLivingBase entity, @Nonnull Potion potion)
	{
		stopPotionEffect(entity.getActivePotionEffect(potion));
	}

	public static void stopPotionEffect(@Nullable PotionEffect potionEffect)
	{
		if (potionEffect != null && potionEffect.getDuration() > 0)
			ReflectionHelper.setPrivateValue(PotionEffect.class, potionEffect, 0, "field_76460_b", "duration");
	}

	public static <T extends TileEntity> boolean setProfile(
			@Nonnull World world, int x, int y, int z,
			@Nonnull Entity entity, Class<T> tileClass, Function<T, FakePlayerContainer> mapper)
	{
		if (entity instanceof EntityPlayer && world.blockExists(x, y, z))
		{
			TileEntity tile = world.getTileEntity(x, y, z);
			if (tile != null && tileClass.isInstance(tile))
			{
				FakePlayerContainer fake = mapper.apply((T) tile);
				fake.setProfile(entity);
				return true;
			}
		}
		return false;
	}

	public static boolean isOnline(@Nonnull EntityPlayer player)
	{
		if (player instanceof FakePlayer)
			return true;

		for (EntityPlayer playerOnline : (Iterable<EntityPlayer>) getServer().getConfigurationManager().playerEntityList)
		{
			if (playerOnline.equals(player))
				return true;
		}

		return false;
	}

	public static boolean isValidRealPlayer(@Nullable EntityPlayer player)
	{
		return isValidRealPlayer(player, true);
	}

	public static boolean isValidRealPlayer(@Nullable EntityPlayer player, boolean checkAlive)
	{
		if (player == null || player instanceof FakePlayer)
			return false;

		if (player instanceof EntityPlayerMP)
		{
			NetHandlerPlayServer connection = ((EntityPlayerMP) player).playerNetServerHandler;
			if (connection == null || !connection.func_147362_b().isChannelOpen())
				return false;
		}

		return !checkAlive || player.isEntityAlive();
	}

	/**
	 * @deprecated Общий FakePlayer больше не мутируется: при другом мире возвращается
	 *             экземпляр для нужного мира из кэша {@link #getFake(World, GameProfile)}.
	 */
	@Deprecated
	@Nonnull
	public static FakePlayer getFake(@Nullable World world, @Nonnull FakePlayer fake)
	{
		World target = resolveWorld(world);
		if (fake.worldObj == target)
			return fake;
		return getFake(target, fake.getGameProfile());
	}

	/**
	 * EH-06: свой кэш (мир, профиль).
	 * Ядро кэширует фейков по имени на весь сервер и может вернуть null,
	 * а прямая правка worldObj у общего экземпляра ломает проверки в других измерениях.
	 */
	@Nonnull
	public static FakePlayer getFake(@Nullable World world, @Nonnull GameProfile profile)
	{
		WorldServer worldServer = (WorldServer) resolveWorld(world);
		synchronized (FAKE_CACHE)
		{
			Map<GameProfile, FakePlayer> byProfile = FAKE_CACHE.get(worldServer);
			if (byProfile == null)
			{
				byProfile = new HashMap<>();
				FAKE_CACHE.put(worldServer, byProfile);
			}

			FakePlayer fake = byProfile.get(profile);
			if (fake == null)
			{
				fake = new FakePlayer(worldServer, profile);
				byProfile.put(profile, fake);
			}
			return fake;
		}
	}

	@Nonnull
	private static World resolveWorld(@Nullable World world)
	{
		if (world instanceof WorldServer)
			return world;
		return getEntityWorld();
	}

	public static void registerWorldListener()
	{
		if (worldListenerRegistered)
			return;
		synchronized (FastUtils.class)
		{
			if (worldListenerRegistered)
				return;
			MinecraftForge.EVENT_BUS.register(new WorldUnloadHandler());
			worldListenerRegistered = true;
		}
	}

	public static void clearFakeCache()
	{
		synchronized (FAKE_CACHE)
		{
			FAKE_CACHE.clear();
		}
	}

	public static final class WorldUnloadHandler
	{
		@SubscribeEvent
		public void onWorldUnload(WorldEvent.Unload event)
		{
			if (!(event.world instanceof WorldServer))
				return;
			synchronized (FAKE_CACHE)
			{
				FAKE_CACHE.remove(event.world);
			}
		}
	}

	@Nonnull
	public static EntityPlayer getLivingPlayer(@Nullable EntityLivingBase entity, @Nonnull FakePlayer modFake)
	{
		return entity instanceof EntityPlayer ? (EntityPlayer) entity : getFake(entity == null ? null : entity.worldObj, modFake);
	}

	@Nonnull
	public static EntityPlayer getLivingPlayer(@Nullable EntityLivingBase entity, @Nonnull GameProfile modFakeProfile)
	{
		return entity instanceof EntityPlayer ? (EntityPlayer) entity : getFake(entity == null ? null : entity.worldObj, modFakeProfile);
	}

	@Nonnull
	public static EntityPlayer getThrowerPlayer(@Nullable EntityThrowable entity, @Nonnull FakePlayer modFake)
	{
		return getLivingPlayer(entity == null ? null : entity.getThrower(), modFake);
	}

	@Nonnull
	public static EntityPlayer getThrowerPlayer(@Nullable EntityThrowable entity, @Nonnull GameProfile modFakeProfile)
	{
		return getLivingPlayer(entity == null ? null : entity.getThrower(), modFakeProfile);
	}

	@Nonnull
	public static EntityLivingBase getThrower(@Nullable EntityThrowable entity, @Nonnull FakePlayer modFake)
	{
		if (entity == null)
			return getFake(getEntityWorld(), modFake);
		EntityLivingBase thrower = entity.getThrower();
		return thrower == null ? getFake(entity.worldObj, modFake) : thrower;
	}

	@Nonnull
	public static EntityLivingBase getThrower(@Nullable EntityThrowable entity, @Nonnull GameProfile modFakeProfile)
	{
		if (entity == null)
			return getFake(getEntityWorld(), modFakeProfile);
		EntityLivingBase thrower = entity.getThrower();
		return thrower == null ? getFake(entity.worldObj, modFakeProfile) : thrower;
	}

	@Nonnull
	private static MinecraftServer getServer()
	{
		return FMLCommonHandler.instance().getMinecraftServerInstance();
	}

	@Nonnull
	private static World getEntityWorld()
	{
		return getServer().getEntityWorld();
	}
}
