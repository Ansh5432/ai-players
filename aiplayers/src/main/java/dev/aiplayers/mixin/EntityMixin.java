package dev.aiplayers.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.aiplayers.bot.BotPlayer;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

@Mixin(Entity.class)
public abstract class EntityMixin {
	@Shadow
	public abstract LivingEntity getControllingPassenger();

	/**
	 * Bots have no client that could be authoritative about their movement, so the server must be.
	 * Also covers vehicles that are controlled by a bot.
	 */
	@Inject(method = "isLocalInstanceAuthoritative", at = @At("HEAD"), cancellable = true)
	private void aiplayers$botIsAuthoritative(CallbackInfoReturnable<Boolean> cir) {
		Entity self = (Entity) (Object) this;

		if (self instanceof BotPlayer || this.getControllingPassenger() instanceof BotPlayer) {
			cir.setReturnValue(!self.level().isClientSide());
		}
	}
}
