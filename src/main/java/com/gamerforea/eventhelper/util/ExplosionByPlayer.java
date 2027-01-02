package com.gamerforea.eventhelper.util;

import com.gamerforea.eventhelper.EventHelper;
import com.gamerforea.eventhelper.fake.FakePlayerContainer;
import com.mojang.authlib.GameProfile;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.enchantment.EnchantmentProtection;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.play.server.S27PacketExplosion;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.DamageSource;
import net.minecraft.util.MathHelper;
import net.minecraft.util.Vec3;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.Explosion;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.ForgeEventFactory;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.*;

public final class ExplosionByPlayer extends Explosion
{
	private final EntityPlayer player;
	private final World world;
	private final Map<EntityPlayer, Vec3> playerKnockbackMap = new HashMap<>();

	public ExplosionByPlayer(
			@Nonnull GameProfile modFakeProfile,
			@Nullable EntityPlayer player,
			@Nonnull World world, @Nullable Entity exploder, double x, double y, double z, float size)
	{
		this(player == null ? exploder instanceof EntityPlayer ? (EntityPlayer) exploder : FastUtils.getFake(world, modFakeProfile) : player, world, exploder, x, y, z, size);
	}

	public ExplosionByPlayer(
			@Nonnull FakePlayer modFake,
			@Nullable EntityPlayer player,
			@Nonnull World world, @Nullable Entity exploder, double x, double y, double z, float size)
	{
		this(player == null ? exploder instanceof EntityPlayer ? (EntityPlayer) exploder : modFake : player, world, exploder, x, y, z, size);
	}

	public ExplosionByPlayer(
			@Nonnull FakePlayerContainer fake,
			@Nonnull World world, @Nullable Entity exploder, double x, double y, double z, float size)
	{
		this(fake.get(), world, exploder, x, y, z, size);
	}

	public ExplosionByPlayer(
			@Nonnull EntityPlayer player,
			@Nonnull World world, @Nullable Entity exploder, double x, double y, double z, float size)
	{
		super(world, exploder, x, y, z, size);
		this.world = world;
		this.player = player;
	}

	@Override
	public final void doExplosionA()
	{
		// Клиентский мир: разрушение и урон выполняет сервер, а Bukkit-мир для клиентского
		// мира не существует. Раньше здесь всё равно шёл полный расчёт: на каждый взрыв
		// получались тысячи неудачных конвертаций и записей в лог.
		if (this.world == null || this.world.isRemote)
			return;

		// Взрыв нулевого (или отрицательного) размера ничего не делает, но успевает
		// собрать список из 4096 лучей - выходим так же, как ванильный Explosion.
		if (this.explosionSize <= 0)
		{
			super.doExplosionA();
			return;
		}

		if (!EventHelper.explosions)
		{
			// Конфиг выключает проверки регионов/плагинов, а не сами взрывы: раньше взрыв
			// превращался в пустышку без урона и без разрушений.
			super.doExplosionA();
			return;
		}

		this.affectedBlockPositions.addAll(this.getPositions());
		float size = this.explosionSize;
		this.explosionSize *= 2;
		try
		{
			int minX = MathHelper.floor_double(this.explosionX - this.explosionSize - 1);
			int maxX = MathHelper.floor_double(this.explosionX + this.explosionSize + 1);
			int minY = MathHelper.floor_double(this.explosionY - this.explosionSize - 1);
			int maxY = MathHelper.floor_double(this.explosionY + this.explosionSize + 1);
			int minZ = MathHelper.floor_double(this.explosionZ - this.explosionSize - 1);
			int maxZ = MathHelper.floor_double(this.explosionZ + this.explosionSize + 1);
			List<Entity> entities = this.world.getEntitiesWithinAABBExcludingEntity(this.exploder, AxisAlignedBB.getBoundingBox(minX, minY, minZ, maxX, maxY, maxZ));
			// Forge вызывает этот хук внутри Explosion#doExplosionA: переопределяя метод, его нужно
			// вызывать явно, иначе моды-защитники не получат ExplosionEvent.Detonate.
			ForgeEventFactory.onExplosionDetonate(this.world, this, entities, this.explosionSize);
			Vec3 vec3 = Vec3.createVectorHelper(this.explosionX, this.explosionY, this.explosionZ);

			for (Entity entity : entities)
			{
				double distance = entity.getDistance(this.explosionX, this.explosionY, this.explosionZ) / this.explosionSize;

				if (distance <= 1)
				{
					double distanceX = entity.posX - this.explosionX;
					double distanceY = entity.posY + entity.getEyeHeight() - this.explosionY;
					double distanceZ = entity.posZ - this.explosionZ;
					double distance1 = MathHelper.sqrt_double(distanceX * distanceX + distanceY * distanceY + distanceZ * distanceZ);

					if (distance1 != 0)
					{
						distanceX /= distance1;
						distanceY /= distance1;
						distanceZ /= distance1;
						double density = this.world.getBlockDensity(vec3, entity.boundingBox);
						double d5 = (1 - distance) * density;
						int damage = (int) ((d5 * d5 + d5) / 2 * 8 * this.explosionSize + 1);

						// Взрыв должен приходить плагинам как ENTITY_EXPLOSION с реальным уроном,
						// а не как ENTITY_ATTACK с нулём.
						if (EventUtils.cantDamage(this.player, entity, DamageCause.ENTITY_EXPLOSION, damage))
							continue;

						entity.attackEntityFrom(DamageSource.setExplosionSource(this), damage);
						double d6 = EnchantmentProtection.func_92092_a(entity, d5);
						entity.motionX += distanceX * d6;
						entity.motionY += distanceY * d6;
						entity.motionZ += distanceZ * d6;

						if (entity instanceof EntityPlayer)
						{
							EntityPlayer player = (EntityPlayer) entity;
							this.playerKnockbackMap.put(player, Vec3.createVectorHelper(distanceX * d5, distanceY * d5, distanceZ * d5));
						}
					}
				}
			}

			this.explosionSize = size;
		}
		finally
		{
			this.explosionSize = size;
		}
	}

	private Set<ChunkPosition> getPositions()
	{
		Set<ChunkPosition> set = new HashSet<>();
		// Конвертация игрока в Bukkit-сущность идёт через рефлексию: в цикле по тысячам
		// блоков её нельзя делать на каждый блок, поэтому резолвим один раз.
		Player bPlayer = null;
		// Событие разрушения строится по миру взрыва. Игрок (особенно фейковый из
		// FakePlayerContainer) может быть в другом измерении, и раньше BlockBreakEvent
		// создавался по его миру: WG/GPP проверяли регионы чужого мира, то есть ломать
		// блоки внутри привата в мире взрыва было можно.
		org.bukkit.World bWorld = null;
		try
		{
			bWorld = ConvertUtils.toBukkitWorld(this.world);
			bPlayer = ConvertUtils.toBukkitEntity(this.player);
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed converting explosion player, blocks are not broken: [Player: {}]", String.valueOf(this.player));
		}

		for (int i = 0; i < 16; ++i)
		{
			for (int j = 0; j < 16; ++j)
			{
				for (int k = 0; k < 16; ++k)
				{
					if (i == 0 || i == 15 || j == 0 || j == 15 || k == 0 || k == 15)
					{
						// Ванильная формула (Explosion#doExplosionA): компоненты луча лежат в [-1, 1].
						// Было i / 30F - 1F, то есть [-1, -0.5] - все лучи смотрели в один октант,
						// и взрыв выгрызал узкий конус вместо сферы.
						double distanceX = i / 15.0F * 2.0F - 1.0F;
						double distanceY = j / 15.0F * 2.0F - 1.0F;
						double distanceZ = k / 15.0F * 2.0F - 1.0F;
						double distance = Math.sqrt(distanceX * distanceX + distanceY * distanceY + distanceZ * distanceZ);
						distanceX /= distance;
						distanceY /= distance;
						distanceZ /= distance;
						float size = this.explosionSize * (0.7F + this.world.rand.nextFloat() * 0.6F);
						double dX = this.explosionX;
						double dY = this.explosionY;
						double dZ = this.explosionZ;

						for (float f = 0.3F; size > 0F; size -= f * 0.75F)
						{
							int x = MathHelper.floor_double(dX);
							int y = MathHelper.floor_double(dY);
							int z = MathHelper.floor_double(dZ);
							Block block = this.world.getBlock(x, y, z);
							boolean isAir = block.getMaterial() == Material.air;

							if (!isAir)
							{
								float resistance = this.exploder != null ? this.exploder.func_145772_a(this, this.world, x, y, z, block) : block.getExplosionResistance(this.exploder, this.world, x, y, z, this.explosionX, this.explosionY, this.explosionZ);
								size -= (resistance + 0.3F) * f;
							}

							if (size > 0 && (this.exploder == null || this.exploder.func_145774_a(this, this.world, x, y, z, block, size)))
							{
								// BlockBreakEvent для воздуха - это лишние тысячи событий на взрыв
								// (и некорректные события для плагинов), поэтому спрашиваем только блоки.
								// Мир не найден или игрок не сконвертирован - блок не добавляем (fail-closed).
								if (isAir || (bPlayer != null && bWorld != null && !EventUtils.cantBreak(bPlayer, bWorld, x, y, z)))
									set.add(new ChunkPosition(x, y, z));
							}

							dX += distanceX * f;
							dY += distanceY * f;
							dZ += distanceZ * f;
						}
					}
				}
			}
		}
		return set;
	}

	@Override
	public final Map func_77277_b()
	{
		return this.playerKnockbackMap;
	}

	public static ExplosionByPlayer createExplosion(
			@Nonnull GameProfile modFakeProfile,
			@Nullable EntityPlayer player,
			@Nonnull World world, @Nullable Entity exploder, double x, double y, double z, float size, boolean smoke)
	{
		return newExplosion(modFakeProfile, player, world, exploder, x, y, z, size, false, smoke);
	}

	public static ExplosionByPlayer createExplosion(
			@Nonnull FakePlayer modFake,
			@Nullable EntityPlayer player,
			@Nonnull World world, @Nullable Entity exploder, double x, double y, double z, float size, boolean smoke)
	{
		return newExplosion(modFake, player, world, exploder, x, y, z, size, false, smoke);
	}

	@Nonnull
	public static ExplosionByPlayer createExplosion(
			@Nonnull FakePlayerContainer fake,
			@Nonnull World world, @Nullable Entity exploder, double x, double y, double z, float size, boolean smoke)
	{
		return newExplosion(fake, world, exploder, x, y, z, size, false, smoke);
	}

	@Nonnull
	public static ExplosionByPlayer createExplosion(
			@Nonnull EntityPlayer player,
			@Nonnull World world, @Nullable Entity exploder, double x, double y, double z, float size, boolean smoke)
	{
		return newExplosion(player, world, exploder, x, y, z, size, false, smoke);
	}

	public static ExplosionByPlayer newExplosion(
			@Nonnull GameProfile modFakeProfile,
			@Nullable EntityPlayer player,
			@Nonnull World world,
			@Nullable Entity exploder, double x, double y, double z, float size, boolean flame, boolean smoke)
	{
		ExplosionByPlayer explosion = new ExplosionByPlayer(modFakeProfile, player, world, exploder, x, y, z, size);
		return newExplosion(explosion, world, x, y, z, size, flame, smoke);
	}

	public static ExplosionByPlayer newExplosion(
			@Nonnull FakePlayer modFake,
			@Nullable EntityPlayer player,
			@Nonnull World world,
			@Nullable Entity exploder, double x, double y, double z, float size, boolean flame, boolean smoke)
	{
		ExplosionByPlayer explosion = new ExplosionByPlayer(modFake, player, world, exploder, x, y, z, size);
		return newExplosion(explosion, world, x, y, z, size, flame, smoke);
	}

	@Nonnull
	public static ExplosionByPlayer newExplosion(
			@Nonnull FakePlayerContainer fake,
			@Nonnull World world,
			@Nullable Entity exploder, double x, double y, double z, float size, boolean flame, boolean smoke)
	{
		ExplosionByPlayer explosion = new ExplosionByPlayer(fake, world, exploder, x, y, z, size);
		return newExplosion(explosion, world, x, y, z, size, flame, smoke);
	}

	@Nonnull
	public static ExplosionByPlayer newExplosion(
			@Nonnull EntityPlayer player,
			@Nonnull World world,
			@Nullable Entity exploder, double x, double y, double z, float size, boolean flame, boolean smoke)
	{
		ExplosionByPlayer explosion = new ExplosionByPlayer(player, world, exploder, x, y, z, size);
		return newExplosion(explosion, world, x, y, z, size, flame, smoke);
	}

	private static ExplosionByPlayer newExplosion(
			@Nonnull ExplosionByPlayer explosion,
			@Nonnull World world, double x, double y, double z, float size, boolean flame, boolean smoke)
	{
		explosion.isFlaming = flame;
		explosion.isSmoking = smoke;

		if (ForgeEventFactory.onExplosionStart(world, explosion))
			return explosion;

		boolean isServerWorld = world instanceof WorldServer;
		explosion.doExplosionA();
		explosion.doExplosionB(!isServerWorld);

		if (isServerWorld)
		{
			if (!smoke)
				explosion.affectedBlockPositions.clear();

			for (EntityPlayer target : (Iterable<EntityPlayer>) world.playerEntities)
			{
				if (!(target instanceof EntityPlayerMP))
					continue;

				// У фейкового/отключённого игрока соединения нет: безусловный каст и вызов
				// playerNetServerHandler давали NPE и роняли взрыв целиком.
				NetHandlerPlayServer connection = ((EntityPlayerMP) target).playerNetServerHandler;
				if (connection == null || target.getDistanceSq(x, y, z) >= 4096)
					continue;

				connection.sendPacket(new S27PacketExplosion(x, y, z, size, explosion.affectedBlockPositions, (Vec3) explosion.func_77277_b().get(target)));
			}
		}

		return explosion;
	}
}
