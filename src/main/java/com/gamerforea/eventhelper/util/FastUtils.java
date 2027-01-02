package com.gamerforea.eventhelper.util;

import com.gamerforea.eventhelper.config.ConfigUtils;
import com.gamerforea.eventhelper.fake.FakePlayerContainer;
import com.mojang.authlib.GameProfile;
import cpw.mods.fml.common.FMLCommonHandler;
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
import net.minecraft.server.management.ServerConfigurationManager;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.UUID;
import java.util.function.Function;

public final class FastUtils
{
	@Deprecated
	@Nonnull
	public static Configuration getConfig(@Nonnull String cfgName)
	{
		return ConfigUtils.getConfig(cfgName);
	}

	public static void stopPotionEffect(@Nonnull EntityLivingBase entity, @Nonnull Potion potion)
	{
		if (entity != null && potion != null)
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
		if (world != null && tileClass != null && mapper != null && entity instanceof EntityPlayer && world.blockExists(x, y, z))
		{
			TileEntity tile = world.getTileEntity(x, y, z);
			if (tile != null && tileClass.isInstance(tile))
			{
				FakePlayerContainer fake = mapper.apply((T) tile);
				if (fake == null)
					return false;

				fake.setProfile(entity);
				return true;
			}
		}
		return false;
	}

	public static boolean isOnline(@Nullable EntityPlayer player)
	{
		if (player == null)
			return false;

		if (player instanceof FakePlayer)
			return true;

		MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
		if (server == null)
			return false;

		ServerConfigurationManager manager = server.getConfigurationManager();
		if (manager == null)
			return false;

		// Сравнение по UUID, а не через equals: Entity его не переопределяет, поэтому прежняя
		// проверка узнавала только тот же самый объект. Игрок, полученный модом из другого
		// места (по UUID, из сохранения, в обёртке), считался оффлайн - мод отказывался
		// действовать от его лица и молча работал от фейкового игрока.
		UUID playerId = player.getUniqueID();
		for (EntityPlayer playerOnline : (Iterable<EntityPlayer>) manager.playerEntityList)
		{
			if (playerOnline == player)
				return true;
			if (playerId != null && playerId.equals(playerOnline.getUniqueID()))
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
			if (connection == null || connection.func_147362_b() == null || !connection.func_147362_b().isChannelOpen())
				return false;
		}

		return !checkAlive || player.isEntityAlive();
	}

	@Nonnull
	public static FakePlayer getFake(@Nullable World world, @Nonnull FakePlayer fake)
	{
		World target = world == null ? getEntityWorld() : world;

		if (fake.worldObj != target)
		{
			// mcServer у EntityPlayerMP - final: игрока, созданного для другого экземпляра
			// сервера (например, после перезапуска интегрированного сервера), перепривязать
			// нельзя. Просим фабрику игрока мира назначения; если она вернула того же
			// (кэш Forge по профилю) - остаётся синхронизировать измерение ниже.
			if (target instanceof WorldServer)
			{
				try
				{
					FakePlayer rebound = FakePlayerFactory.get((WorldServer) target, fake.getGameProfile());
					if (rebound != fake)
					{
						rebound.worldObj = target;
						rebound.dimension = target.provider.dimensionId;
						return rebound;
					}
				}
				catch (Throwable throwable)
				{
					// Фабрика недоступна (профиль неполный и т.п.) - перепривязываем сами.
				}
			}

			fake.worldObj = target;
		}

		// Раньше менялся только worldObj, а dimension оставался от мира создания: моды,
		// проверяющие fake.dimension (телепортация, спавн сущностей, выбор мира),
		// действовали в старом измерении при фактически новом мире.
		fake.dimension = target.provider.dimensionId;
		return fake;
	}

	@Nonnull
	public static FakePlayer getFake(@Nullable World world, @Nonnull GameProfile profile)
	{
		return getFake(world, FakePlayerFactory.get(getServerWorld(world), profile));
	}

	/**
	 * {@link FakePlayerFactory} работает только с серверными мирами: клиентский мир (или мир,
	 * не принадлежащий серверу) давал ClassCastException прямо в конструкторе фейкового игрока,
	 * то есть ломал любой вызов из мода.
	 */
	@Nonnull
	private static WorldServer getServerWorld(@Nullable World world)
	{
		if (world instanceof WorldServer)
			return (WorldServer) world;

		World entityWorld = getEntityWorld();
		if (entityWorld instanceof WorldServer)
			return (WorldServer) entityWorld;

		throw new IllegalStateException("Server world is not available for a fake player");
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

	/**
	 * Сервер, к которому привязываются фейковые игроки.
	 *
	 * <p>Раньше здесь возвращался {@code null} (несмотря на {@code @Nonnull}), и первый же
	 * {@code getEntityWorld()} падал с {@link NullPointerException} без объяснения причины -
	 * например, если мод спросил фейкового игрока на клиентской стороне.</p>
	 */
	@Nonnull
	private static MinecraftServer getServer()
	{
		MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
		if (server == null)
			throw new IllegalStateException("Minecraft server is not available: a fake player can only be created on the server side");

		return server;
	}

	@Nonnull
	private static World getEntityWorld()
	{
		return getServer().getEntityWorld();
	}
}
