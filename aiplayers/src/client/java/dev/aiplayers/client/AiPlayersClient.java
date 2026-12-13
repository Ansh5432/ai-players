package dev.aiplayers.client;

import com.mojang.blaze3d.platform.InputConstants;

import dev.aiplayers.AiPlayersMod;
import dev.aiplayers.net.BotCommandPayload;
import dev.aiplayers.net.BotInfo;
import dev.aiplayers.net.BotListPayload;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class AiPlayersClient implements ClientModInitializer {
	private static KeyMapping openKey;
	private static KeyMapping gotoKey;

	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(BotListPayload.TYPE, (payload, context) -> ClientBotState.update(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientBotState.clear());

		KeyMapping.Category category = KeyMapping.Category.register(AiPlayersMod.id("main"));
		openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.aiplayers.open", InputConstants.Type.KEYBOARD, InputConstants.KEY_U, category));
		gotoKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.aiplayers.goto", InputConstants.Type.KEYBOARD, InputConstants.KEY_R, category));

		ClientTickEvents.END_CLIENT_TICK.register(AiPlayersClient::onTick);
	}

	private static void onTick(Minecraft client) {
		if (client.player == null) {
			return;
		}

		while (openKey.consumeClick()) {
			if (client.gui.screen() == null) {
				client.setScreenAndShow(new BotControlScreen());
			}
		}

		while (gotoKey.consumeClick()) {
			sendSelectedBotToCrosshair(client);
		}

		if (client.gui.screen() instanceof BotControlScreen screen) {
			screen.clientTick();
		}
	}

	private static void sendSelectedBotToCrosshair(Minecraft client) {
		BotInfo selected = ClientBotState.selected();

		if (selected == null) {
			client.player.sendSystemMessage(Component.translatable("gui.aiplayers.select_first"));
			return;
		}

		ClientBotState.send(BotCommandPayload.of(BotCommandPayload.Op.GOTO_CROSSHAIR, selected.id()));
	}
}
