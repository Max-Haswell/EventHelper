package com.gamerforea.eventhelper.util;

import net.minecraft.nbt.NBTTagCompound;
import org.junit.Test;

import static org.junit.Assert.*;

public class ItemInventoryValidatorIdRepairTest
{
	@Test
	public void replacesExistingIdWithWrongNbtType()
	{
		NBTTagCompound nbt = new NBTTagCompound();
		nbt.setString(ItemInventoryValidator.NBT_KEY_ID, "not-an-integer");

		ItemInventoryValidator.ensureInventoryId(nbt, ItemInventoryValidator.NBT_KEY_ID);

		assertTrue(nbt.hasKey(ItemInventoryValidator.NBT_KEY_ID, 3));
		assertNotEquals(0, nbt.getInteger(ItemInventoryValidator.NBT_KEY_ID));
	}

	@Test
	public void preservesValidIntegerId()
	{
		NBTTagCompound nbt = new NBTTagCompound();
		nbt.setInteger(ItemInventoryValidator.NBT_KEY_ID, 13579);

		ItemInventoryValidator.ensureInventoryId(nbt, ItemInventoryValidator.NBT_KEY_ID);

		assertEquals(13579, nbt.getInteger(ItemInventoryValidator.NBT_KEY_ID));
	}
}
