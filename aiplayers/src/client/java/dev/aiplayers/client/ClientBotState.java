package dev.aiplayers.client;

import java.util.List;
import java.util.UUID;

import dev.aiplayers.net.BotCommandPayload;
import dev.aiplayers.net.BotInfo;
import dev.aiplayers.net.BotListPayload;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** Client-side copy of the bot list the server last sent, plus the selection. Only used on the client thread. */
public final class ClientBotState {
	private static List<BotInfo> bots = List.of();
	private static int maxBots;
	private static boolean canSpawn;
	private static UUID selectedId;

	private ClientBotState() {
	}

	public static void update(BotListPayload payload) {
		bots = payload.bots();
		maxBots = payload.maxBots();
		canSpawn = payload.canSpawn();

		boolean selectionStillExists = false;

		for (BotInfo bot : bots) {
			if (bot.id().equals(selectedId)) {
				selectionStillExists = true;
				break;
			}
		}

		if (!selectionStillExists) {
			selectedId = bots.isEmpty() ? null : bots.get(0).id();
		}
	}

	public static void clear() {
		bots = List.of();
		maxBots = 0;
		canSpawn = false;
		selectedId = null;
	}

	public static List<BotInfo> bots() {
		return bots;
	}

	public static int maxBots() {
		return maxBots;
	}

	public static boolean canSpawn() {
		return canSpawn;
	}

	public static UUID selectedId() {
		return selectedId;
	}

	public static void select(UUID id) {
		selectedId = id;
	}

	public static BotInfo selected() {
		for (BotInfo bot : bots) {
			if (bot.id().equals(selectedId)) {
				return bot;
			}
		}

		return null;
	}

	/** Whether the server the client is connected to has this mod (it registered the command packet). */
	public static boolean serverHasMod() {
		// Returns false instead of throwing when the client is not in a game.
		return ClientPlayNetworking.canSend(BotCommandPayload.TYPE);
	}

	public static void send(BotCommandPayload payload) {
		if (serverHasMod()) {
			ClientPlayNetworking.send(payload);
		}
	}
}
