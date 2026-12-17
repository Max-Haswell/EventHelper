package com.gamerforea.eventhelper.util;

import com.gamerforea.eventhelper.EventHelper;
import com.gamerforea.eventhelper.inject.InjectionManager;
import com.gamerforea.eventhelper.util.function.ThrowableFunction;
import com.gamerforea.eventhelper.util.function.TriFunction;
import com.google.common.base.Strings;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.UUID;

import static com.gamerforea.eventhelper.util.ConvertUtils.*;
import static net.minecraft.util.MathHelper.floor_double;

public final class EventUtils
{
	// ==================== BlockBreak ====================

	public static boolean cantBreak(@Nonnull EntityPlayer player, int x, int y, int z)
	{
		// EH-02: мир координат, а не мир игрока
		return cantBreak(player, player.worldObj, x, y, z);
	}

	public static boolean cantBreak(@Nonnull EntityPlayer player, double x, double y, double z)
	{
		return cantBreak(player, player.worldObj, floor_double(x), floor_double(y), floor_double(z));
	}

	public static boolean cantBreak(@Nonnull EntityPlayer player, @Nullable World world, int x, int y, int z)
	{
		try
		{
			org.bukkit.World bWorld = toBukkitWorld(world);
			if (bWorld == null)
			{
				EventHelper.error(null, "Failed call BlockBreakEvent: unknown world [Player: {}, World: {}, X:{}, Y:{}, Z:{}]", String.valueOf(player), worldName(world), x, y, z);
				return true;
			}

			Player bPlayer = toBukkitEntity(player);
			BlockBreakEvent event = new BlockBreakEvent(bWorld.getBlockAt(x, y, z), bPlayer);
			EventHelper.callEvent(event);
			return event.isCancelled();
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed call BlockBreakEvent: [Player: {}, World: {}, X:{}, Y:{}, Z:{}]", String.valueOf(player), worldName(world), x, y, z);
			return true;
		}
	}

	public static boolean cantBreak(@Nonnull EntityPlayer player, @Nullable World world, double x, double y, double z)
	{
		return cantBreak(player, world, floor_double(x), floor_double(y), floor_double(z));
	}

	// ==================== EntityDamage ====================

	public static boolean cantDamage(@Nonnull Entity attacker, @Nonnull Entity victim)
	{
		// EH-15: нулевой урон часть плагинов игнорирует
		return cantDamage(attacker, victim, DamageCause.ENTITY_ATTACK, 1D);
	}

	public static boolean cantDamage(@Nonnull Entity attacker, @Nonnull Entity victim, @Nonnull DamageCause cause, double damage)
	{
		try
		{
			EntityDamageByEntityEvent event = new EntityDamageByEntityEvent(toBukkitEntity(attacker), toBukkitEntity(victim), cause, Math.max(damage, 0.001D));
			EventHelper.callEvent(event);
			return event.isCancelled();
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed call EntityDamageByEntityEvent: [Attacker: {}, Victim: {}, Cause: {}, Damage: {}]", String.valueOf(attacker), String.valueOf(victim), cause, damage);
			return true;
		}
	}

	// ==================== PlayerInteract ====================

	public static boolean cantInteract(
			@Nonnull EntityPlayer player, @Nullable ItemStack stack, int x, int y, int z, @Nonnull ForgeDirection side)
	{
		return cantInteract(player, player.worldObj, stack, x, y, z, side, Action.RIGHT_CLICK_BLOCK);
	}

	public static boolean cantInteract(
			@Nonnull EntityPlayer player, @Nullable ItemStack stack, int x, int y, int z, @Nonnull ForgeDirection side, @Nonnull Action action)
	{
		return cantInteract(player, player.worldObj, stack, x, y, z, side, action);
	}

	public static boolean cantInteract(
			@Nonnull EntityPlayer player, @Nullable World world, @Nullable ItemStack stack, int x, int y, int z, @Nonnull ForgeDirection side)
	{
		return cantInteract(player, world, stack, x, y, z, side, Action.RIGHT_CLICK_BLOCK);
	}

	public static boolean cantInteract(
			@Nonnull EntityPlayer player, @Nullable World world, @Nullable ItemStack stack, int x, int y, int z, @Nonnull ForgeDirection side, @Nonnull Action action)
	{
		try
		{
			org.bukkit.World bWorld = toBukkitWorld(world);
			if (bWorld == null)
			{
				EventHelper.error(null, "Failed call PlayerInteractEvent: unknown world [Player: {}, World: {}, X:{}, Y:{}, Z:{}]", String.valueOf(player), worldName(world), x, y, z);
				return true;
			}

			Player bPlayer = toBukkitEntity(player);
			PlayerInteractEvent event = new PlayerInteractEvent(bPlayer, action, toBukkitItemStackMirror(stack), bWorld.getBlockAt(x, y, z), toBukkitFace(side));
			EventHelper.callEvent(event);
			// EH-09: isCancelled() отражает только useInteractedBlock, запрет предмета тоже нужно учитывать
			return event.useInteractedBlock() == Event.Result.DENY || event.useItemInHand() == Event.Result.DENY;
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed call PlayerInteractEvent: [Player: {}, Item: {}, World: {}, X:{}, Y:{}, Z:{}, Side: {}, Action: {}]", String.valueOf(player), String.valueOf(stack), worldName(world), x, y, z, String.valueOf(side), action);
			return true;
		}
	}

	// ==================== BlockFromTo ====================

	public static boolean cantFromTo(@Nonnull World world, int fromX, int fromY, int fromZ, int toX, int toY, int toZ)
	{
		try
		{
			org.bukkit.World bWorld = toBukkitWorld(world);
			if (bWorld == null)
			{
				EventHelper.error(null, "Failed call BlockFromToEvent: unknown world [World: {}]", worldName(world));
				return true;
			}

			BlockFromToEvent event = new BlockFromToEvent(bWorld.getBlockAt(fromX, fromY, fromZ), bWorld.getBlockAt(toX, toY, toZ));
			EventHelper.callEvent(event);
			return event.isCancelled();
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed call BlockFromToEvent: [World: {}, FromX: {}, FromY: {}, FromZ: {}, ToX: {}, ToY: {}, ToZ: {}]", worldName(world), fromX, fromY, fromZ, toX, toY, toZ);
			return true;
		}
	}

	public static boolean cantFromTo(
			@Nonnull World world, int fromX, int fromY, int fromZ, @Nonnull ForgeDirection direction)
	{
		try
		{
			org.bukkit.World bWorld = toBukkitWorld(world);
			if (bWorld == null)
			{
				EventHelper.error(null, "Failed call BlockFromToEvent: unknown world [World: {}]", worldName(world));
				return true;
			}

			BlockFromToEvent event = new BlockFromToEvent(bWorld.getBlockAt(fromX, fromY, fromZ), toBukkitFace(direction));
			EventHelper.callEvent(event);
			return event.isCancelled();
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed call BlockFromToEvent: [World: {}, FromX: {}, FromY: {}, FromZ: {}, Direction: {}]", worldName(world), fromX, fromY, fromZ, String.valueOf(direction));
			return true;
		}
	}

	// ==================== Teleport ====================

	public static boolean cantTeleport(EntityPlayer player, World toWorld, double toX, double toY, double toZ)
	{
		return cantTeleport0(player, toWorld, toX, toY, toZ, ConvertUtils::toBukkitEntity, PlayerTeleportEvent::new, PlayerTeleportEvent.class);
	}

	public static boolean cantTeleport(EntityPlayer player, World fromWorld, double fromX, double fromY, double fromZ, World toWorld, double toX, double toY, double toZ)
	{
		return cantTeleport0(player, fromWorld, fromX, fromY, fromZ, toWorld, toX, toY, toZ, ConvertUtils::toBukkitEntity, PlayerTeleportEvent::new, PlayerTeleportEvent.class);
	}

	public static boolean cantTeleport(Entity entity, World toWorld, double toX, double toY, double toZ)
	{
		if (entity instanceof EntityPlayer)
			return cantTeleport((EntityPlayer) entity, toWorld, toX, toY, toZ);
		return cantTeleport0(entity, toWorld, toX, toY, toZ, ConvertUtils::toBukkitEntity, EntityTeleportEvent::new, EntityTeleportEvent.class);
	}

	public static boolean cantTeleport(Entity entity, World fromWorld, double fromX, double fromY, double fromZ, World toWorld, double toX, double toY, double toZ)
	{
		if (entity instanceof EntityPlayer)
			return cantTeleport((EntityPlayer) entity, fromWorld, fromX, fromY, fromZ, toWorld, toX, toY, toZ);
		return cantTeleport0(entity, fromWorld, fromX, fromY, fromZ, toWorld, toX, toY, toZ, ConvertUtils::toBukkitEntity, EntityTeleportEvent::new, EntityTeleportEvent.class);
	}

	private static <E extends Entity, BE extends org.bukkit.entity.Entity, EV extends Event & Cancellable> boolean cantTeleport0(E entity, World toWorld, double toX, double toY, double toZ, ThrowableFunction<? super E, ? extends BE, ?> entityConverter, TriFunction<? super BE, ? super Location, ? super Location, ? extends EV> eventConstuctor, Class<? extends EV> eventClass)
	{
		try
		{
			BE bukkitEntity = entityConverter.apply(entity);
			Location from = bukkitEntity.getLocation();
			Location to = new Location(toBukkitWorld(toWorld), toX, toY, toZ, from.getYaw(), from.getPitch());
			EV event = eventConstuctor.apply(bukkitEntity, from, to);
			EventHelper.callEvent(event);
			return event.isCancelled();
		}
		catch (Throwable throwable)
		{
			// EH-18: имя мира берётся безопасно, иначе лог сам падает с NPE
			EventHelper.error(throwable, "Failed call {}: [Entity: {}, ToWorld: {}, ToX: {}, ToY: {}, ToZ: {}]", eventClass.getSimpleName(), String.valueOf(entity), worldName(toWorld), toX, toY, toZ);
			return true;
		}
	}

	private static <E extends Entity, BE extends org.bukkit.entity.Entity, EV extends Event & Cancellable> boolean cantTeleport0(E entity, World fromWorld, double fromX, double fromY, double fromZ, World toWorld, double toX, double toY, double toZ, ThrowableFunction<? super E, ? extends BE, ?> entityConverter, TriFunction<? super BE, ? super Location, ? super Location, ? extends EV> eventConstuctor, Class<? extends EV> eventClass)
	{
		try
		{
			BE bukkitEntity = entityConverter.apply(entity);
			Location entityLocation = bukkitEntity.getLocation();
			Location from = new Location(toBukkitWorld(fromWorld), fromX, fromY, fromZ, entityLocation.getYaw(), entityLocation.getPitch());
			Location to = new Location(toBukkitWorld(toWorld), toX, toY, toZ, from.getYaw(), from.getPitch());
			EV event = eventConstuctor.apply(bukkitEntity, from, to);
			EventHelper.callEvent(event);
			return event.isCancelled();
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed call {}: [Entity: {}, FromWorld: {}, FromX: {}, FromY: {}, FromZ: {}, ToWorld: {}, ToX: {}, ToY: {}, ToZ: {}]", eventClass.getSimpleName(), String.valueOf(entity), worldName(fromWorld), fromX, fromY, fromZ, worldName(toWorld), toX, toY, toZ);
			return true;
		}
	}

	// ==================== Private checks ====================

	public static boolean isInPrivate(@Nonnull World world, int x, int y, int z)
	{
		try
		{
			org.bukkit.World bWorld = toBukkitWorld(world);
			if (bWorld == null)
			{
				EventHelper.error(null, "Failed check private: unknown world [World: {}, X:{}, Y:{}, Z:{}]", worldName(world), x, y, z);
				return true;
			}

			return InjectionManager.isInPrivate(bWorld, x, y, z);
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed check private: [World: {}, X: {}, Y: {}, Z: {}]", worldName(world), x, y, z);
			return true;
		}
	}

	public static boolean isPrivateMember(@Nonnull EntityPlayer player, double x, double y, double z)
	{
		return isPrivateMember(player, floor_double(x), floor_double(y), floor_double(z));
	}

	public static boolean isPrivateMember(@Nonnull EntityPlayer player, int x, int y, int z)
	{
		return isPrivateMember(player, player.worldObj, x, y, z);
	}

	// EH-19: мир передаётся явно
	public static boolean isPrivateMember(@Nonnull EntityPlayer player, @Nullable World world, int x, int y, int z)
	{
		try
		{
			return InjectionManager.isPrivateMember(toBukkitEntity(player), toBukkitWorld(world), x, y, z);
		}
		catch (Throwable throwable)
		{
				EventHelper.error(throwable, "Failed check private member: [Player: {}, World: {}, X: {}, Y: {}, Z: {}]", String.valueOf(player), worldName(world), x, y, z);
				// Membership grants access; conversion/check failures must deny it.
				return false;
		}
	}

	public static boolean isPrivateOwner(@Nonnull EntityPlayer player, double x, double y, double z)
	{
		return isPrivateOwner(player, floor_double(x), floor_double(y), floor_double(z));
	}

	public static boolean isPrivateOwner(@Nonnull EntityPlayer player, int x, int y, int z)
	{
		return isPrivateOwner(player, player.worldObj, x, y, z);
	}

	public static boolean isPrivateOwner(@Nonnull EntityPlayer player, @Nullable World world, int x, int y, int z)
	{
		try
		{
			return InjectionManager.isPrivateOwner(toBukkitEntity(player), toBukkitWorld(world), x, y, z);
		}
		catch (Throwable throwable)
		{
				EventHelper.error(throwable, "Failed check private owner: [Player: {}, World: {}, X: {}, Y: {}, Z: {}]", String.valueOf(player), worldName(world), x, y, z);
				// Ownership grants access; conversion/check failures must deny it.
				return false;
		}
	}

	public static boolean isInPrivate(@Nonnull Entity entity)
	{
		int x = floor_double(entity.posX);
		int y = floor_double(entity.posY);
		int z = floor_double(entity.posZ);
		return isInPrivate(entity.worldObj, x, y, z);
	}

	// ==================== Permissions ====================

	public static boolean hasPermission(@Nullable EntityPlayer player, @Nonnull String permission)
	{
		if (player == null)
			return false;

		try
		{
			Player bPlayer = toBukkitEntity(player);
			return bPlayer != null && bPlayer.hasPermission(permission);
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed checking permission: [Player: {}, Permission: {}]", player, permission);
			return false;
		}
	}

	public static boolean hasPermission(@Nullable UUID playerId, @Nonnull String permission)
	{
		if (playerId == null)
			return false;

		try
		{
			Player player = Bukkit.getPlayer(playerId);
			return player != null && player.hasPermission(permission);
		}
		catch (Throwable throwable)
		{
			// EH-18: подписи были перепутаны
			EventHelper.error(throwable, "Failed checking permission: [Player UUID: {}, Permission: {}]", playerId, permission);
			return false;
		}
	}

	public static boolean hasPermission(@Nullable String playerName, @Nonnull String permission)
	{
		if (Strings.isNullOrEmpty(playerName))
			return false;

		try
		{
			Player player = Bukkit.getPlayerExact(playerName);
			return player != null && player.hasPermission(permission);
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed checking permission: [Player name: {}, Permission: {}]", playerName, permission);
			return false;
		}
	}
}
