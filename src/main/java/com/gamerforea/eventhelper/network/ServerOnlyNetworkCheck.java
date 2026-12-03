package com.gamerforea.eventhelper.network;

import cpw.mods.fml.relauncher.Side;

import java.util.Map;

/**
 * EventHelper — серверная библиотека. Отсутствие EventHelper на клиенте
 * (или другая версия на удалённой стороне) никогда не должно отклонять
 * подключение. Вынесено в отдельный класс, чтобы правило можно было
 * тестировать без инициализации FML/серверных зависимостей EventHelper.
 */
public final class ServerOnlyNetworkCheck
{
	private ServerOnlyNetworkCheck()
	{
	}

	public static boolean accept(Map<String, String> remoteVersions, Side side)
	{
		return true;
	}
}
