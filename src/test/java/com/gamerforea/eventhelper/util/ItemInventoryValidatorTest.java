package com.gamerforea.eventhelper.util;

import net.minecraft.nbt.NBTTagCompound;
import org.junit.Test;

import static org.junit.Assert.*;

public class ItemInventoryValidatorTest
{
	@Test
	public void matchesGeneratedIntegerIds()
	{
		NBTTagCompound first = new NBTTagCompound();
		NBTTagCompound second = new NBTTagCompound();
		first.setInteger(ItemInventoryValidator.NBT_KEY_ID, 12345);
		second.setInteger(ItemInventoryValidator.NBT_KEY_ID, 12345);

		assertTrue(ItemInventoryValidator.hasSameInventoryId(first, second, ItemInventoryValidator.NBT_KEY_ID));
	}

	@Test
	public void rejectsDifferentMissingAndWrongTypeIds()
	{
		NBTTagCompound first = new NBTTagCompound();
		NBTTagCompound different = new NBTTagCompound();
		first.setInteger(ItemInventoryValidator.NBT_KEY_ID, 12345);
		different.setInteger(ItemInventoryValidator.NBT_KEY_ID, 54321);
		assertFalse(ItemInventoryValidator.hasSameInventoryId(first, different, ItemInventoryValidator.NBT_KEY_ID));
		assertFalse(ItemInventoryValidator.hasSameInventoryId(first, new NBTTagCompound(), ItemInventoryValidator.NBT_KEY_ID));

		NBTTagCompound wrongType = new NBTTagCompound();
		wrongType.setString(ItemInventoryValidator.NBT_KEY_ID, "12345");
		assertFalse(ItemInventoryValidator.hasSameInventoryId(wrongType, wrongType, ItemInventoryValidator.NBT_KEY_ID));
	}
}
