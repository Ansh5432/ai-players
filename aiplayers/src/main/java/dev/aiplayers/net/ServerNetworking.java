package dev.aiplayers.net;

import java.util.ArrayList;
import java.util.List;

import dev.aiplayers.AiPlayersConfig;
import dev.aiplayers.bot.BotInput;
import dev.aiplayers.bot.BotManager;
import dev.aiplayers.bot.BotMode;
import dev.aiplayers.bot.BotPlayer;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

/** Registers the packets of the GUI and handles requests from clients. Every request is validated here. */
public final class ServerNetworking {
	/** Upper bound of a single rotation request, in degrees. */
	private static final float MAX_LOOK_DELTA = 180.0F;
	/** Upper bound of bots listed to a client; matches the decoder limit. */
	private static final int MAX_LISTED_BOTS = BotListPayload.MAX_BOTS;

	private ServerNetworking() {
	}

	public static void register() {
		PayloadTypeRegistry.serverboundPlay().register(BotCommandPayload.TYPE, BotCommandPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(BotListPayload.TYPE, BotListPayload.CODEC);

		ServerPlayNetworking.registerGlobalReceiver(BotCommandPayload.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			MinecraftServer server = player.level().getServer();
			// Normally already on the server thread; execute() runs the task immediately in that case.
			server.execute(() -> handle(server, player, payload));
		});
	}

	private static void handle(MinecraftServer server, ServerPlayer player, BotCommandPayload payload) {
		BotCommandPayload.Op op = payload.op();

		if (op == null) {
			return; // unknown operation from a newer client
		}

		switch (op) {
			case LIST -> {
				// Nothing to do: the list is sent below.
			}
			case SPAWN -> {
				if (payload.text().length() > BotCommandPayload.MAX_TEXT_LENGTH) {
					player.sendSystemMessage(Component.literal("Bot name is too long."));
				} else {
					player.sendSystemMessage(BotManager.spawn(player, payload.text()).message());
				}
			}
			default -> {
				BotPlayer bot = BotManager.find(server, payload.bot());

				if (bot == null) {
					player.sendSystemMessage(Component.literal("That bot no longer exists."));
				} else if (!BotManager.canControl(player, bot)) {
					player.sendSystemMessage(Component.literal("You do not control " + bot.botName() + "."));
				} else {
					handleBotOperation(player, bot, payload);
				}
			}
		}

		sendList(player);
	}

	private static void handleBotOperation(ServerPlayer player, BotPlayer bot, BotCommandPayload payload) {
		switch (payload.op()) {
			case DESPAWN -> player.sendSystemMessage(BotManager.despawn(player, bot).message());
			case SET_MODE -> {
				BotManager.Outcome outcome = BotManager.setMode(player, bot, BotMode.byOrdinal(payload.value()));

				if (!outcome.success()) {
					player.sendSystemMessage(outcome.message());
				}
			}
			case BRING -> {
				BotManager.Outcome outcome = BotManager.bring(player, bot);

				if (!outcome.success()) {
					player.sendSystemMessage(outcome.message());
				}
			}
			case GOTO_CROSSHAIR -> {
				BotManager.Outcome outcome = BotManager.gotoCrosshair(player, bot);
				player.sendSystemMessage(outcome.message());
			}
			case INPUT -> {
				if (bot.botMode() == BotMode.MANUAL) {
					bot.actionPack().applyInputFlags(payload.value() & BotInput.MASK);
				}
			}
			case LOOK_DELTA -> {
				if (bot.botMode() == BotMode.MANUAL && isUsableDelta(payload.yaw()) && isUsableDelta(payload.pitch())) {
					bot.actionPack().turn(payload.yaw(), payload.pitch());
				}
			}
			case LOOK_AT_ME -> bot.actionPack().lookAt(player.getEyePosition());
			default -> {
				// LIST and SPAWN are handled by the caller.
			}
		}
	}

	private static boolean isUsableDelta(float value) {
		return Float.isFinite(value) && Math.abs(value) <= MAX_LOOK_DELTA;
	}

	/** Sends the current list of controllable bots to a player. Safe to call for players without the client mod. */
	public static void sendList(ServerPlayer player) {
		if (!ServerPlayNetworking.canSend(player, BotListPayload.TYPE)) {
			return;
		}

		List<BotInfo> infos = new ArrayList<>();

		for (BotPlayer bot : BotManager.controllableBy(player)) {
			if (infos.size() >= MAX_LISTED_BOTS) {
				break;
			}

			infos.add(BotManager.info(bot));
		}

		ServerPlayNetworking.send(player, new BotListPayload(List.copyOf(infos), AiPlayersConfig.get().maxBotsPerOwner, BotManager.canSpawn(player)));
	}
}
