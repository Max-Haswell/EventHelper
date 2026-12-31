package com.gamerforea.loadbalancer.api;

import com.gamerforea.loadbalancer.dummy.DummyLoadBalancerAPI;
import com.google.common.collect.Lists;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.ServiceLoader;

final class LoadBalancerAPIProvider
{
	private static final Logger LOGGER = LogManager.getLogger("LoadBalancerAPIProvider");
	private static volatile ILoadBalancerAPI loadBalancerAPI;

	// Несколько модов могут обратиться к API одновременно (например, из своих потоков):
	// без synchronized каждая сторона могла получить свой экземпляр провайдера.
	public static synchronized ILoadBalancerAPI getLoadBalancerAPI()
	{
		ILoadBalancerAPI api = loadBalancerAPI;
		if (api != null)
			return api;

		try
		{
			List<ILoadBalancerAPI> implementations = Lists.newArrayList(ServiceLoader.load(ILoadBalancerAPI.class));
			if (!implementations.isEmpty())
			{
				api = Collections.max(implementations, Comparator.comparingInt(ILoadBalancerAPI::getPriority));
				LOGGER.info("LoadBalancerAPI implementation found: {}", api.getClass().getName());
				return loadBalancerAPI = api;
			}

			LOGGER.warn("LoadBalancerAPI implementation not found. Fallback to dummy implementation");
		}
		catch (Throwable throwable)
		{
			// ServiceLoader бросает ServiceConfigurationError - это Error, а не Exception:
			// провайдер объявлен, но его классы не загружаются (LoadBalancer не установлен,
			// остался старый сервис-файл, у провайдера нет зависимости). Исключение уходило
			// наружу из ILoadBalancerAPI.getInstance() на каждом вызове (кэш оставался
			// пустым) и роняло вызывающий мод вместо работы с dummy-реализацией.
			// Так же ведёт себя провайдер, у которого падает getPriority().
			LOGGER.warn("Failed loading LoadBalancerAPI implementation, fallback to dummy implementation", throwable);
		}

		return loadBalancerAPI = DummyLoadBalancerAPI.INSTANCE;
	}
}
