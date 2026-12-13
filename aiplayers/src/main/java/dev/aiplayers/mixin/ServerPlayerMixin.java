package dev.aiplayers.mixin;

import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.authlib.GameProfile;

import dev.aiplayers.bot.BotPlayer;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin extends Player {
	// Never called: only needed so that super.getKnownMovement() can be referenced.
	public ServerPlayerMixin(Level level, GameProfile gameProfile) {
		super(level, gameProfile);
		throw new AssertionError();
	}

	/**
	 * Vanilla players report their movement from the last client packet. A bot never sends one, so use the
	 * movement the server computed.
	 */
	@ModifyExpressionValue(
			method = {"getKnownMovement", "getKnownSpeed"}, // ServerPlayer overrides both with the same field
			at = @At(value = "FIELD", target = "Lnet/minecraft/server/level/ServerPlayer;lastKnownClientMovement:Lnet/minecraft/world/phys/Vec3;", opcode = Opcodes.GETFIELD),
			require = 2
	)
	private Vec3 aiplayers$useServerMovement(Vec3 original) {
		return ((Player) this) instanceof BotPlayer ? super.getKnownMovement() : original;
	}
}
