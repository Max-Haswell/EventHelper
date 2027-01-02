package com.gamerforea.eventhelper.util;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.Constants;
import org.apache.commons.lang3.StringUtils;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

public final class ItemInventoryValidator
{
	public static final String NBT_KEY_ID = "UID";
	private static final int NBT_KEY_ID_LEGACY_TYPE = Constants.NBT.TAG_INT;

	private final ItemStack stack;
	private final String nbtIdKey;
	private final Predicate<Item> itemValidator;
	private final Function<EntityPlayer, ItemStack> stackGetter;

	private boolean itemInHotbar = true;
	private int slotIndex = -1;
	private int slotNumber = -1;

	public ItemInventoryValidator(ItemStack stack)
	{
		this(stack, null, true);
	}

	public ItemInventoryValidator(ItemStack stack, Predicate<Item> itemValidator)
	{
		this(stack, null, true, itemValidator);
	}

	public ItemInventoryValidator(ItemStack stack, Function<EntityPlayer, ItemStack> stackGetter)
	{
		this(stack, null, true, stackGetter);
	}

	public ItemInventoryValidator(ItemStack stack, Predicate<Item> itemValidator, Function<EntityPlayer, ItemStack> stackGetter)
	{
		this(stack, null, true, itemValidator, stackGetter);
	}

	public ItemInventoryValidator(ItemStack stack, String nbtKeyId, boolean generateIdIfAbsent)
	{
		this(stack, nbtKeyId, generateIdIfAbsent, null, null);
	}

	public ItemInventoryValidator(ItemStack stack, String nbtKeyId, boolean generateIdIfAbsent, Predicate<Item> itemValidator)
	{
		this(stack, nbtKeyId, generateIdIfAbsent, itemValidator, null);
	}

	public ItemInventoryValidator(ItemStack stack, String nbtKeyId, boolean generateIdIfAbsent, Function<EntityPlayer, ItemStack> stackGetter)
	{
		this(stack, nbtKeyId, generateIdIfAbsent, null, stackGetter);
	}

	public ItemInventoryValidator(ItemStack stack, String nbtKeyId, boolean generateIdIfAbsent, Predicate<Item> itemValidator, Function<EntityPlayer, ItemStack> stackGetter)
	{
		this.stack = stack;
		this.nbtIdKey = nbtKeyId = StringUtils.defaultIfBlank(nbtKeyId, NBT_KEY_ID);
		this.itemValidator = itemValidator;
		this.stackGetter = stackGetter;

		if (generateIdIfAbsent && stack != null && (itemValidator == null || itemValidator.test(stack.getItem())))
		{
			NBTTagCompound nbt = stack.getTagCompound();
			if (nbt == null)
			{
				nbt = new NBTTagCompound();
				stack.setTagCompound(nbt);
			}
			if (this.getId(nbt) == null)
				nbt.setString(nbtKeyId, UUID.randomUUID().toString());
		}
	}

	public boolean isItemInHotbar()
	{
		return this.itemInHotbar;
	}

	public void setItemInHotbar(boolean itemInHotbar)
	{
		this.itemInHotbar = itemInHotbar;
	}

	public int getSlotIndex()
	{
		return this.slotIndex;
	}

	public void setSlotIndex(int slotIndex)
	{
		this.slotIndex = slotIndex;
	}

	public void setSlotIndex(int slotIndex, boolean itemInHotbar)
	{
		this.setSlotIndex(slotIndex);
		this.setItemInHotbar(itemInHotbar);
	}

	public int getSlotNumber()
	{
		return this.slotNumber;
	}

	public void setSlotNumber(int slotNumber)
	{
		this.slotNumber = slotNumber;
	}

	public boolean tryGetSlotNumberFromPlayerSlot(Slot slot)
	{
		if (slot != null && this.slotIndex >= 0 && slot.inventory instanceof InventoryPlayer && slot.getSlotIndex() == this.slotIndex)
		{
			this.setSlotNumber(slot.slotNumber);
			return true;
		}
		return false;
	}

	public boolean canInteractWith(EntityPlayer player)
	{
		// Требование "предмет выбран" имеет смысл только для хотбара (0..8): currentItem
		// бывает только таким. Раньше при slotIndex >= 9 (основной инвентарь) и оставшемся
		// по умолчанию itemInHotbar = true условие было невыполнимо всегда, и валидатор
		// навсегда запрещал взаимодействовать с предметом из основного инвентаря.
		if (this.itemInHotbar && this.slotIndex >= 0 && this.slotIndex < 9 && this.slotIndex != player.inventory.currentItem)
			return false;
		if (this.stack != null)
		{
			ItemStack stackToCheck;
			if (this.stackGetter == null)
			{
				if (this.slotIndex < 0)
					return true;
				stackToCheck = player.inventory.getStackInSlot(this.slotIndex);
			}
			else
				stackToCheck = this.stackGetter.apply(player);
			return stackToCheck != null && (this.itemValidator == null || this.itemValidator.test(stackToCheck.getItem())) && this.isSameItemInventory(this.stack, stackToCheck);
		}
		return true;
	}

	public boolean canSlotClick(int slot, int button, int buttonType, EntityPlayer player)
	{
		if (this.slotNumber >= 0 && slot == this.slotNumber)
			return false;

		// Смена клавишей (тип 2): кликнутый слот меняется местами с хотбаром [button].
		// Предмет уезжает из слота slotIndex и тогда, когда кликают не по нему, а по любому
		// другому слоту с кнопкой того хотбар-слота, где он лежит. Раньше проверка зависела
		// от флага itemInHotbar: индекс 0..8 - это хотбар по определению, независимо от флага
		// (мод мог выставить slotIndex одним вызовом setSlotIndex(int), не трогая флаг).
		if (buttonType == 2 && this.slotIndex >= 0 && this.slotIndex < 9 && button == this.slotIndex)
			return false;

		// Двойной клик (тип 6) собирает в кликнутый слот одинаковые стеки со всего инвентаря -
		// включая отслеживаемый, если кликнутый стек равен ему по предмету и NBT (копия с тем
		// же UID или такой же предмет без UID). Предмет при этом переезжает в чужой слот,
		// хотя клик был не по нему.
		if (buttonType == 6 && this.stack != null && player != null && this.slotIndex >= 0 && this.slotIndex < player.inventory.mainInventory.length)
		{
			ItemStack tracked = player.inventory.mainInventory[this.slotIndex];
			if (tracked != null && this.isSameItemInventory(this.stack, tracked))
				return false;
		}

		return this.canInteractWith(player);
	}

	private boolean isSameItemInventory(ItemStack base, ItemStack comparison)
	{
		if (base == null || comparison == null)
			return false;

		if (base.getItem() != comparison.getItem())
			return false;

		String baseUID = base.hasTagCompound() ? this.getId(base.getTagCompound()) : null;
		String comparisonUID = comparison.hasTagCompound() ? this.getId(comparison.getTagCompound()) : null;

		// UID есть хотя бы с одной стороны - сравниваем строго по нему: копия без UID
		// считается чужим предметом (fail-closed), иначе UID можно было бы "потерять".
		if (baseUID != null || comparisonUID != null)
			return baseUID != null && baseUID.equals(comparisonUID);

		// UID нет ни у одной копии: предмет создан до установки мода или с
		// generateIdIfAbsent = false. Раньше такие предметы не проходили проверку никогда
		// (canInteractWith всегда false), то есть механика мода просто не работала.
		// Сравниваем сам стек: тот же предмет, та же мета, тот же NBT.
		return base.getItemDamage() == comparison.getItemDamage() && ItemStack.areItemStackTagsEqual(base, comparison);
	}

	/**
	 * Читает UID независимо от типа тега: строка - текущий формат, int - формат до 1.13.1
	 * (раньше значение писалось через setInteger(), а читалось через getString(), из-за чего
	 * сравнение всегда давало true).
	 */
	@Nullable
	private String getId(@Nonnull NBTTagCompound nbt)
	{
		if (nbt.hasKey(this.nbtIdKey, Constants.NBT.TAG_STRING))
		{
			String id = nbt.getString(this.nbtIdKey);
			// Пустая строка UID - это отсутствие UID, а не общий идентификатор:
			// раньше два предмета с "" считались одним и тем же предметом.
			return id.isEmpty() ? null : id;
		}
		if (nbt.hasKey(this.nbtIdKey, NBT_KEY_ID_LEGACY_TYPE))
			return Integer.toString(nbt.getInteger(this.nbtIdKey));
		return null;
	}
}
