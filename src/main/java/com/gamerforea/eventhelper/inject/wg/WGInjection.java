package com.gamerforea.eventhelper.inject.wg;

import com.gamerforea.eventhelper.EventHelper;
import com.gamerforea.eventhelper.inject.PluginInjection;
import com.gamerforea.eventhelper.util.InjectionUtils;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.World;
import org.bukkit.entity.Player;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class WGInjection
{
	public static PluginInjection getInjection()
	{
		Class<?> clazz = InjectionUtils.injectClass("WorldGuard", WGInjection.class);
		if (clazz != null)
			try
			{
				return (PluginInjection) clazz.newInstance();
			}
			catch (Throwable throwable)
			{
				EventHelper.LOGGER.error("Failed creating WorldGuard injection", throwable);
			}
		return null;
	}

	public static final class Inj implements PluginInjection
	{
		// Мир -> менеджер регионов. Отдельно запоминаются миры, в которых WG регионы
		// не включает: getRegionManager возвращает для них null, и на каждый проверяемый
		// блок (взрыв проверяет их тысячи) получался бы новый поход в WG.
		// Негативный ответ живёт только WITHOUT_REGIONS_RECHECK_MS: включённые позже
		// регионы (/wg reload, мир загрузился после WG) иначе не подхватывались бы,
		// пока жив экземпляр инъекции, а транзиентное исключение WG (например, плагин
		// ещё не включён) навсегда отключало проверки этого мира.
		private static final long WITHOUT_REGIONS_RECHECK_MS = 30_000L;
		private static final long MANAGER_RECHECK_MS = 30_000L;

		private final Map<UUID, RegionManager> managers = new ConcurrentHashMap<>();
		// Мир, для которого был получен менеджер (слабая ссылка: выгруженный мир не удерживаем).
		private final Map<UUID, WeakReference<World>> managerWorlds = new ConcurrentHashMap<>();
		private final Map<UUID, Long> managerCheckedAt = new ConcurrentHashMap<>();
		private final Map<UUID, Long> withoutRegionsAt = new ConcurrentHashMap<>();

		@Override
		public boolean isInPrivate(@Nonnull World world, int x, int y, int z)
		{
			RegionManager manager = this.getRegionManager(world);
			// В мире без регионов приватных зон нет. Раньше здесь был NPE на null от WG,
			// а EventUtils.isInPrivate превращает исключение в "место приватное": моды
			// отказывали во всех действиях в таком мире и писали ошибку на каждый блок.
			if (manager == null)
				return false;

			for (ProtectedRegion region : manager.getApplicableRegions(new Vector(x, y, z)))
			{
				if (!region.getId().equals(ProtectedRegion.GLOBAL_REGION))
					return true;
			}
			return false;
		}

		@Override
		public boolean isPrivateMember(@Nonnull World world, @Nonnull Player player, int x, int y, int z)
		{
			RegionManager manager = this.getRegionManager(world);
			// Регионы не проверяются - ограничений нет; этот ответ используется только там,
			// где isInPrivate уже вернул true, то есть для миров с регионами.
			if (manager == null)
				return true;

			WorldGuardPlugin wg = WorldGuardPlugin.inst();
			// Мир берётся из аргументов: раньше использовался мир игрока, и проверка уходила
			// в чужой менеджер регионов (например, для фейкового игрока из другого мира).
			return manager.getApplicableRegions(new Vector(x, y, z)).isMemberOfAll(wg.wrapPlayer(player, true));
		}

		@Override
		public boolean isPrivateOwner(@Nonnull World world, @Nonnull Player player, int x, int y, int z)
		{
			RegionManager manager = this.getRegionManager(world);
			if (manager == null)
				return true;

			WorldGuardPlugin wg = WorldGuardPlugin.inst();
			return manager.getApplicableRegions(new Vector(x, y, z)).isOwnerOfAll(wg.wrapPlayer(player, true));
		}

		/**
		 * Менеджер регионов мира либо {@code null}, если WG регионы в этом мире не включает
		 * (это документированное поведение {@code WorldGuardPlugin#getRegionManager}).
		 *
		 * <p>Положительному ответу даётся срок {@link #MANAGER_RECHECK_MS}, а ещё он
		 * перепроверяется, если объект мира с тем же UUID оказался другим (мир выгрузили
		 * и загрузили заново - WG мог заменить менеджер). Негативному ответу (в том числе
		 * полученному после исключения от WG) даётся срок
		 * {@link #WITHOUT_REGIONS_RECHECK_MS}: через него проверка повторяется, потому что
		 * регионы могут появиться позже.</p>
		 */
		@Nullable
		private RegionManager getRegionManager(@Nonnull World world)
		{
			if (world == null)
				return null;

			UUID worldId = world.getUID();
			RegionManager manager = this.managers.get(worldId);
			long now = System.currentTimeMillis();

			if (manager != null)
			{
				Long managerCheckedAt = this.managerCheckedAt.get(worldId);
				WeakReference<World> managerWorld = this.managerWorlds.get(worldId);
				if (managerWorld != null && managerWorld.get() == world && managerCheckedAt != null && now - managerCheckedAt < MANAGER_RECHECK_MS)
					return manager;

				// Протухший положительный ответ ниже не используем как фолбэк:
				// при ошибке WG лучше честный "мир без регионов" с перепроверкой,
				// чем менеджер выгруженного мира.
				manager = null;
			}

			Long checkedAt = this.withoutRegionsAt.get(worldId);
			if (checkedAt != null)
			{
				if (now - checkedAt < WITHOUT_REGIONS_RECHECK_MS)
					return null;

				// Срок негативного ответа истёк - повторяем проверку у WG.
				this.withoutRegionsAt.remove(worldId, checkedAt);
			}

			try
			{
				manager = WorldGuardPlugin.inst().getRegionManager(world);
			}
			catch (Throwable throwable)
			{
				// Мир, о котором WG не знает (измерение мода), в части версий WG приводит
				// к исключению вместо null.
				EventHelper.LOGGER.warn("WorldGuard regions are not available for world '{}': actions there are not checked by WorldGuard ({})", world.getName(), String.valueOf(throwable));
			}

			if (manager == null)
			{
				this.managers.remove(worldId);
				this.managerWorlds.remove(worldId);
				this.managerCheckedAt.remove(worldId);
				this.withoutRegionsAt.put(worldId, now);
				if (checkedAt == null)
					EventHelper.LOGGER.info("WorldGuard regions are disabled for world '{}': there is nothing to check in it", world.getName());
				return null;
			}

			this.managers.put(worldId, manager);
			this.managerWorlds.put(worldId, new WeakReference<>(world));
			this.managerCheckedAt.put(worldId, now);
			this.withoutRegionsAt.remove(worldId);
			return manager;
		}
	}
}
