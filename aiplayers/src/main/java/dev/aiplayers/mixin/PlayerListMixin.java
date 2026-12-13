package dev.aiplayers.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.aiplayers.bot.BotPacketListener;
import dev.aiplayers.bot.BotPlayer;

import net.minecraft.network.Connection;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;

@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
	/** Applies the requested spawn position of a bot right before it is placed into the world. */
	@Inject(method = "placeNewPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;level()Lnet/minecraft/server/level/ServerLevel;"))
	private void aiplayers$fixStartingPosition(Connection connection, ServerPlayer player, CommonListenerCookie cookie, CallbackInfo ci) {
		if (player instanceof BotPlayer bot) {
			bot.fixStartingPosition.run();
		}
	}

	/** Gives bots a packet listener that tolerates the missing network connection. */
	@WrapOperation(method = "placeNewPlayer", at = @At(value = "NEW", target = "(Lnet/minecraft/server/MinecraftServer;Lnet/minecraft/network/Connection;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/server/network/CommonListenerCookie;)Lnet/minecraft/server/network/ServerGamePacketListenerImpl;"))
	private ServerGamePacketListenerImpl aiplayers$createBotListener(MinecraftServer server, Connection connection, ServerPlayer player, CommonListenerCookie cookie, Operation<ServerGamePacketListenerImpl> original) {
		if (player instanceof BotPlayer) {
			return new BotPacketListener(server, connection, player, cookie);
		}

		return original.call(server, connection, player, cookie);
	}
}
