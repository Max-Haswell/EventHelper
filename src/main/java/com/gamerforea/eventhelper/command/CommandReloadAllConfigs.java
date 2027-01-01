package com.gamerforea.eventhelper.command;

import com.gamerforea.eventhelper.EventHelper;
import com.gamerforea.eventhelper.config.ConfigUtils;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentText;

public final class CommandReloadAllConfigs extends CommandBase
{
	private static final String NAME = "reloadallconfigs";

	@Override
	public String getCommandName()
	{
		return NAME;
	}

	@Override
	public String getCommandUsage(ICommandSender sender)
	{
		return '/' + NAME;
	}

	/**
	 * Команда перезагружает конфиги, то есть меняет правила защиты: она доступна только
	 * операторам (уровень 4), как и остальные административные команды Forge.
	 */
	@Override
	public int getRequiredPermissionLevel()
	{
		return 4;
	}

	@Override
	public void processCommand(ICommandSender sender, String[] args)
	{
		// Шаги независимы: сломанный конфиг одного мода не должен мешать перезагрузить
		// остальные и не должен выбрасывать исключение в диспетчер команд - раньше в этом
		// случае админ видел общую ошибку и не знал, что именно не применилось.
		try
		{
			for (String configName : ConfigUtils.reloadAllConfigs())
				sender.addChatMessage(new ChatComponentText(configName + " config has been reloaded"));
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed reloading mod configs");
			sender.addChatMessage(new ChatComponentText("Failed reloading mod configs, see the server log"));
		}

		// Ядро самого EventHelper не читается через аннотации, поэтому обновляем его отдельно.
		try
		{
			EventHelper.reloadCoreConfig();
			sender.addChatMessage(new ChatComponentText(EventHelper.CORE_CONFIG_NAME + " config has been reloaded"));
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed reloading {}, craftPackage/explosions/debug are unchanged", EventHelper.CORE_CONFIG_NAME);
			sender.addChatMessage(new ChatComponentText("Failed reloading " + EventHelper.CORE_CONFIG_NAME + " config, see the server log"));
		}

		// plugins/pluginHooking применялись только при старте сервера: без этого вызова
		// команда сообщала об успехе, а список плагинов и хук регионов оставались прежними.
		try
		{
			EventHelper.applyPluginHooks();
			sender.addChatMessage(new ChatComponentText("Plugin hooks have been reloaded"));
		}
		catch (Throwable throwable)
		{
			EventHelper.error(throwable, "Failed reloading plugin hooks");
			sender.addChatMessage(new ChatComponentText("Failed reloading plugin hooks, see the server log"));
		}
	}
}
