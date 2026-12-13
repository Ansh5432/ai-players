package dev.aiplayers.mixin;

import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.aiplayers.bot.BotPlayer;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

@Mixin(Player.class)
public abstract class PlayerMixin {
	/**
	 * Vanilla resets the velocity of a hit player after sending it to the player's client. Bots have no client that
	 * would apply the knockback, so the velocity must stay on the server.
	 */
	@WrapOperation(method = "causeExtraKnockback", at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/Entity;syncVelocity:Z", opcode = Opcodes.GETFIELD, ordinal = 0))
	private boolean aiplayers$keepKnockbackOnServerForBots(Entity target, Operation<Boolean> original) {
		return original.call(target) && !(target instanceof BotPlayer);
	}
}
