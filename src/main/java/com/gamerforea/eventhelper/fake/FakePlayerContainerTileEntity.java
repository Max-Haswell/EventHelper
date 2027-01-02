package com.gamerforea.eventhelper.fake;

import com.mojang.authlib.GameProfile;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.FakePlayer;

import javax.annotation.Nonnull;
import java.util.Objects;

public final class FakePlayerContainerTileEntity extends FakePlayerContainer
{
	private final TileEntity tile;

	public FakePlayerContainerTileEntity(@Nonnull FakePlayer modFake, @Nonnull TileEntity tile)
	{
		super(modFake);
		Objects.requireNonNull(tile, "tile must not be null");
		this.tile = tile;
	}

	public FakePlayerContainerTileEntity(@Nonnull FakePlayerContainer fake, @Nonnull TileEntity tile)
	{
		super(fake);
		Objects.requireNonNull(tile, "tile must not be null");
		this.tile = tile;
	}

	public FakePlayerContainerTileEntity(@Nonnull GameProfile modFakeProfile, @Nonnull TileEntity tile)
	{
		super(modFakeProfile);
		Objects.requireNonNull(tile, "tile must not be null");
		this.tile = tile;
	}

	@Override
	public final World getWorld()
	{
		return this.tile.getWorldObj();
	}
}
