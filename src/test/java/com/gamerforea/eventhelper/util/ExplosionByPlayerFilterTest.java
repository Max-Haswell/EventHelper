package com.gamerforea.eventhelper.util;

import net.minecraft.world.ChunkPosition;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

public class ExplosionByPlayerFilterTest
{
	@Test
	public void checksEachUniquePositionOnceAndRemovesDenied()
	{
		ChunkPosition first = new ChunkPosition(1, 2, 3);
		ChunkPosition denied = new ChunkPosition(4, 5, 6);
		ChunkPosition last = new ChunkPosition(7, 8, 9);
		Set<ChunkPosition> candidates = new LinkedHashSet<>(Arrays.asList(first, new ChunkPosition(1, 2, 3), denied, last));
		List<ChunkPosition> checked = new ArrayList<>();

		Set<ChunkPosition> result = ExplosionByPlayer.filterPositions(candidates, (x, y, z) ->
		{
			checked.add(new ChunkPosition(x, y, z));
			return x == 4 && y == 5 && z == 6;
		});

		assertEquals(Arrays.asList(first, denied, last), checked);
		assertEquals(Arrays.asList(first, last), new ArrayList<>(result));
	}

	@Test
	public void keepsAllowedOrderAndHandlesEmptyAndAllDenied()
	{
		Set<ChunkPosition> empty = new LinkedHashSet<>();
		assertTrue(ExplosionByPlayer.filterPositions(empty, (x, y, z) -> true).isEmpty());

		ChunkPosition a = new ChunkPosition(0, 64, 0);
		ChunkPosition b = new ChunkPosition(-1, 65, 12);
		Set<ChunkPosition> candidates = new LinkedHashSet<>(Arrays.asList(a, b));
		assertEquals(Arrays.asList(a, b), new ArrayList<>(ExplosionByPlayer.filterPositions(candidates, (x, y, z) -> false)));

		Set<ChunkPosition> denied = new LinkedHashSet<>(Arrays.asList(a, b));
		assertTrue(ExplosionByPlayer.filterPositions(denied, (x, y, z) -> true).isEmpty());
	}
}
