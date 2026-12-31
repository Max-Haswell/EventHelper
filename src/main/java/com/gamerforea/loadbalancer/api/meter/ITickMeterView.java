package com.gamerforea.loadbalancer.api.meter;

import java.util.concurrent.TimeUnit;

public interface ITickMeterView
{
	long averageTickTime(MeterPeriod period);

	default long averageTickTime(MeterPeriod period, TimeUnit timeUnit)
	{
		return timeUnit.convert(this.averageTickTime(period), TimeUnit.NANOSECONDS);
	}

	default float averageTPS(MeterPeriod period)
	{
		long tickTime = this.averageTickTime(period);
		return tickTime == 0 ? 20.0F : Math.min(20.0F, 1_000_000_000.0F / (float) tickTime);
	}

	default float averageTickTimePercentage(ITickMeterView parentTickMeter, MeterPeriod period)
	{
		long tickTime = Math.max(0L, this.averageTickTime(period));
		// Родитель без данных (dummy-метр, когда LoadBalancer не установлен) возвращает 0:
		// раньше из этого получалось "100% тика", и мод, который по этому проценту включает
		// пропуск тиков, отключал себя даже на пустом сервере.
		long parentTickTime = parentTickMeter == null ? 0L : parentTickMeter.averageTickTime(period);
		if (tickTime == 0 || parentTickTime <= 0)
			return 0.0F;

		return Math.min(1.0F, (float) tickTime / (float) parentTickTime);
	}
}
