package dev.aiplayers;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.aiplayers.ai.PathBudget;
import dev.aiplayers.bot.BotManager;
import dev.aiplayers.command.AiPlayerCommand;
import dev.aiplayers.net.ServerNetworking;

import net.minecraft.resources.Identifier;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

public final class AiPlayersMod implements ModInitializer {
	public static final String MOD_ID = "aiplayers";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
		AiPlayersConfig.load();
		ServerNetworking.register();
		AiPlayerCommand.register();
		BotManager.registerEvents();

		// Path searches are budgeted per tick; the budget is refilled once the tick is over.
		ServerTickEvents.END_SERVER_TICK.register(server -> PathBudget.reset());
	}
}
