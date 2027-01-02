package com.gamerforea.eventhelper.fake;

import com.mojang.authlib.GameProfile;
import net.minecraft.world.World;
import net.minecraftforge.common.util.FakePlayer;

import javax.annotation.Nonnull;
import java.util.Objects;

public final class FakePlayerContainerWorld extends FakePlayerContainer
{
	private final World world;

	public FakePlayerContainerWorld(@Nonnull FakePlayer modFake, @Nonnull World world)
	{
		super(modFake);
		Objects.requireNonNull(world, "world must not be null");
		this.world = world;
	}

	public FakePlayerContainerWorld(@Nonnull FakePlayerContainer fake, @Nonnull World world)
	{
		super(fake);
		Objects.requireNonNull(world, "world must not be null");
		this.world = world;
	}

	public FakePlayerContainerWorld(@Nonnull GameProfile modFakeProfile, @Nonnull World world)
	{
		super(modFakeProfile);
		Objects.requireNonNull(world, "world must not be null");
		this.world = world;
	}

	@Override
	public final World getWorld()
	{
		return this.world;
	}
}
