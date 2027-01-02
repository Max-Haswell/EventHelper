package com.gamerforea.eventhelper.fake;

import com.gamerforea.eventhelper.EventHelper;
import com.gamerforea.eventhelper.util.ConvertUtils;
import com.gamerforea.eventhelper.util.EventUtils;
import com.gamerforea.eventhelper.util.ExplosionByPlayer;
import com.gamerforea.eventhelper.util.FastUtils;
import com.google.common.base.Preconditions;
import com.mojang.authlib.GameProfile;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraftforge.common.util.FakePlayer;
import org.bukkit.entity.Player;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.util.UUID;

public abstract class FakePlayerContainer
{
	private static final String NBT_OWNER_NAME = "eventhelper_fakeName";
	private static final String NBT_OWNER_UUID = "eventhelper_fakeUUID";
	private final GameProfile modFakeProfile;
	private FakePlayer modFake;

	@Nullable
	public GameProfile profile;
	private FakePlayer player;

	private WeakReference<EntityPlayer> realPlayer;

	protected FakePlayerContainer(@Nonnull FakePlayer modFake)
	{
		this(modFake.getGameProfile());
		this.modFake = modFake;
	}

	protected FakePlayerContainer(@Nonnull FakePlayerContainer fake)
	{
		this(fake.modFakeProfile);
		this.modFake = fake.modFake;
		this.setParent(fake);
	}

	protected FakePlayerContainer(@Nonnull GameProfile modFakeProfile)
	{
		Preconditions.checkArgument(modFakeProfile.isComplete(), "modFakeProfile is incomplete");
		this.modFakeProfile = modFakeProfile;
	}

	public abstract World getWorld();

	public final EntityPlayer get()
	{
		if (this.realPlayer != null)
		{
			EntityPlayer p = this.realPlayer.get();
			// Прямая запись в публичное поле profile после setRealPlayer() тоже должна
			// применяться: иначе get() (cantBreak/cantDamage/взрыв) продолжал бы действовать
			// от лица прежнего владельца, хотя getPlayer() и writeToNBT уже видят нового.
			if (p == null || p instanceof EntityPlayerMP && ((EntityPlayerMP) p).playerNetServerHandler == null || !sameProfile(p.getGameProfile(), this.validProfile()))
				this.realPlayer = null;
			else
				return p;
		}

		return this.getPlayer();
	}

	public final FakePlayer getPlayer()
	{
		// profile - публичное поле (совместимость с 1.7.10-1.13.1): сюда могли положить
		// неполный GameProfile мимо setProfile(). FakePlayerFactory на таком профиле падает,
		// поэтому неполный профиль игнорируется и берётся фейковый игрок мода.
		GameProfile profile = this.validProfile();

		if (this.player != null)
		{
			// Закэшированный игрок соответствует профилю на момент создания. Прямая запись
			// в публичное поле (замена владельца или его очистка) раньше игнорировалась:
			// контейнер продолжал действовать от лица прежнего владельца (его прав в
			// регионах), а writeToNBT уже писал нового. Не совпал - выбрасываем кэш.
			if (profile != null && sameProfile(this.player.getGameProfile(), profile))
				return FastUtils.getFake(this.getWorld(), this.player);

			this.player = null;
		}
		if (profile != null)
			return this.player = FastUtils.getFake(this.getWorld(), profile);
		if (this.modFake != null)
			return FastUtils.getFake(this.getWorld(), this.modFake);
		return this.modFake = FastUtils.getFake(this.getWorld(), this.modFakeProfile);
	}

	/**
	 * Профиль владельца, только если он полный (есть имя и UUID). Неполный профиль
	 * равносилен его отсутствию: с ним не построить ни фейкового игрока, ни NBT.
	 */
	@Nullable
	private GameProfile validProfile()
	{
		GameProfile profile = this.profile;
		return profile != null && profile.isComplete() ? profile : null;
	}

	private static boolean sameProfile(@Nullable GameProfile a, @Nullable GameProfile b)
	{
		return a != null && b != null && b.getId() != null && b.getId().equals(a.getId()) && b.getName() != null && b.getName().equals(a.getName());
	}

	public final void setRealPlayer(@Nullable Entity entity)
	{
		this.setRealPlayer(entity instanceof EntityPlayer ? (EntityPlayer) entity : null);
	}

	public final void setRealPlayer(@Nullable EntityPlayer player)
	{
		this.reset();
		if (player != null)
		{
			this.setProfile(player);
			if (this.profile != null && !(player instanceof FakePlayer))
				this.realPlayer = new WeakReference<>(player);
		}
	}

	public final void setParent(@Nullable FakePlayerContainer container)
	{
		this.reset();
		if (container != null && container.validProfile() != null)
		{
			this.profile = container.profile;
			this.player = container.player;
			this.realPlayer = container.realPlayer;
		}
	}

	@Nullable
	public final GameProfile getProfile()
	{
		return this.validProfile();
	}

	public final void setProfile(@Nullable Entity entity)
	{
		this.setProfile(entity instanceof EntityPlayer ? (EntityPlayer) entity : null);
	}

	public final void setProfile(@Nullable EntityPlayer player)
	{
		this.setProfile(player == null ? null : player.getGameProfile());
	}

	public final void setProfile(@Nullable GameProfile profile)
	{
		this.reset();
		this.profile = profile == null || !profile.isComplete() ? null : profile;
	}

	/**
	 * Проверка ломания блока от лица владельца контейнера.
	 *
	 * <p>Мир берётся у контейнера, а не у игрока: фейковый игрок живёт в мире сервера, и для
	 * тайла/сущности из другого измерения BlockBreakEvent строился по чужому миру - WG/GPP
	 * проверяли регионы не того мира, и ломать блоки в привате было можно. Неизвестный мир
	 * даёт "ломать нельзя" (fail-closed).</p>
	 */
	public final boolean cantBreak(int x, int y, int z)
	{
		return this.cantBreakInWorld(x, y, z);
	}

	public final boolean cantBreak(double x, double y, double z)
	{
		return this.cantBreakInWorld(x, y, z);
	}

	private boolean cantBreakInWorld(double x, double y, double z)
	{
		try
		{
			EntityPlayer player = this.get();
			if (player == null)
				return true;

			// Перегрузка с миром принимает Bukkit-игрока: конвертируем один раз на вызов,
			// а не на каждый блок (для взрывов этим путём не ходят).
			Player bPlayer = ConvertUtils.toBukkitEntity(player);
			if (bPlayer == null)
				return true;

			return EventUtils.cantBreak(bPlayer, ConvertUtils.toBukkitWorld(this.getWorld()), (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
		}
		catch (Throwable throwable)
		{
			// EventUtils уже логирует свои ошибки; здесь остаются сбои конвертации мира/игрока.
			EventHelper.error(throwable, "Failed checking block break for fake player: [X: {}, Y: {}, Z: {}]", x, y, z);
			return true;
		}
	}

	public final boolean cantDamage(@Nonnull Entity target)
	{
		return EventUtils.cantDamage(this.get(), target);
	}

	@Nonnull
	public final ExplosionByPlayer createExplosion(
			@Nullable Entity entityIn, double x, double y, double z, float strength, boolean isSmoking)
	{
		return ExplosionByPlayer.createExplosion(this, this.getWorld(), entityIn, x, y, z, strength, isSmoking);
	}

	@Nonnull
	public final ExplosionByPlayer newExplosion(@Nullable
														Entity entityIn, double x, double y, double z, float strength, boolean isFlaming, boolean isSmoking)
	{
		return ExplosionByPlayer.newExplosion(this, this.getWorld(), entityIn, x, y, z, strength, isFlaming, isSmoking);
	}

	private void reset()
	{
		this.profile = null;
		this.player = null;
		this.realPlayer = null;
	}

	public final void writeToNBT(NBTTagCompound nbt)
	{
		GameProfile profile = this.validProfile();
		if (profile != null)
		{
			nbt.setString(NBT_OWNER_NAME, profile.getName());
			nbt.setString(NBT_OWNER_UUID, profile.getId().toString());
			// Ключи старого формата при переиспользуемом NBT тоже убираем: иначе после
			// порчи нового UUID чтение откатилось бы к устаревшему владельцу из них.
			nbt.removeTag("ownerName");
			nbt.removeTag("ownerUUID");
		}
		else
		{
			// NBT переиспользуется между сохранениями: без очистки здесь останется
			// прежний владелец и после перезагрузки вернутся его права.
			nbt.removeTag(NBT_OWNER_NAME);
			nbt.removeTag(NBT_OWNER_UUID);
			nbt.removeTag("ownerName");
			nbt.removeTag("ownerUUID");
		}
	}

	public final void readFromNBT(NBTTagCompound nbt)
	{
		// Профиль мог быть выставлен раньше (setRealPlayer) - иначе кэшированный фейковый
		// игрок остался бы с прежним владельцем после чтения из NBT.
		this.reset();
		this.profile = readProfile(nbt, NBT_OWNER_NAME, NBT_OWNER_UUID);
		if (this.profile == null)
			this.profile = readProfile(nbt, "ownerName", "ownerUUID");
	}

	private static GameProfile readProfile(NBTTagCompound nbt, String nameKey, String uuidKey)
	{
		String name = nbt.getString(nameKey);
		if (!name.isEmpty())
		{
			String uuid = nbt.getString(uuidKey);
			if (!uuid.isEmpty())
			{
				try
				{
					return new GameProfile(UUID.fromString(uuid), name);
				}
				catch (IllegalArgumentException e)
				{
					// Битый UUID в NBT раньше вылетал исключением из readFromNBT, то есть
					// ломал загрузку чанка/тайла. Теперь владелец просто игнорируется.
					EventHelper.LOGGER.warn("Invalid owner UUID '{}' for fake player '{}', owner is reset", uuid, name);
				}
			}
		}

		return null;
	}
}
