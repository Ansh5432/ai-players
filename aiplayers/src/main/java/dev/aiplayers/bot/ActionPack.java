package dev.aiplayers.bot;

import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Translates input state (movement keys, attack, use, look direction) into player actions every tick.
 * Both the AI and the manual GUI control go through this class, so there is exactly one place that touches
 * the player's movement fields.
 *
 * <p>Block breaking and item use logic is adapted from Carpet's {@code EntityPlayerActionPack} (MIT, see NOTICE.md).
 */
public final class ActionPack {
	/** Vanilla survival reach for blocks. */
	private static final double BLOCK_REACH = 4.5D;
	/** Vanilla survival reach for attacking entities. */
	private static final double ENTITY_REACH = 3.0D;
	private static final int USE_COOLDOWN_TICKS = 3;
	private static final int BLOCK_HIT_DELAY_TICKS = 5;
	private static final int MAX_TICKS_SINCE_ATTACK = 100;

	private final BotPlayer bot;

	private float forward;
	private float strafing;
	private boolean sneaking;
	private boolean sprinting;
	private boolean jumping;
	private boolean attackHeld;
	private boolean useHeld;
	private boolean attackWasHeld;
	private boolean useWasHeld;

	private int itemUseCooldown;
	private int blockHitDelay;
	private int ticksSinceAttack = MAX_TICKS_SINCE_ATTACK;
	private BlockPos currentBlock;
	private float curBlockDamageMP;

	public ActionPack(BotPlayer bot) {
		this.bot = bot;
	}

	// ---------------------------------------------------------------- movement state

	public void setForward(float value) {
		this.forward = value;
	}

	public void setStrafing(float value) {
		this.strafing = value;
	}

	public void setJumping(boolean value) {
		this.jumping = value;
	}

	public void setSneaking(boolean value) {
		this.sneaking = value;

		if (value) {
			this.sprinting = false;
		}
	}

	public void setSprinting(boolean value) {
		this.sprinting = value;

		if (value) {
			this.sneaking = false;
		}
	}

	public void setAttackHeld(boolean value) {
		this.attackHeld = value;
	}

	public void setUseHeld(boolean value) {
		this.useHeld = value;
	}

	public boolean isSneaking() {
		return this.sneaking;
	}

	public boolean isSprinting() {
		return this.sprinting;
	}

	/** Clears movement inputs but leaves attack and use untouched. Called by the AI at the start of every tick. */
	public void resetMovement() {
		this.forward = 0.0F;
		this.strafing = 0.0F;
		this.jumping = false;
		this.sneaking = false;
		this.sprinting = false;
	}

	/** Applies a complete manual input state. */
	public void applyInputFlags(int flags) {
		int f = flags & BotInput.MASK;
		this.forward = (BotInput.has(f, BotInput.FORWARD) ? 1.0F : 0.0F) - (BotInput.has(f, BotInput.BACKWARD) ? 1.0F : 0.0F);
		this.strafing = (BotInput.has(f, BotInput.LEFT) ? 1.0F : 0.0F) - (BotInput.has(f, BotInput.RIGHT) ? 1.0F : 0.0F);
		this.jumping = BotInput.has(f, BotInput.JUMP);

		// Sneaking and sprinting exclude each other; sneaking wins.
		this.sneaking = BotInput.has(f, BotInput.SNEAK);
		this.sprinting = BotInput.has(f, BotInput.SPRINT) && !this.sneaking;

		this.attackHeld = BotInput.has(f, BotInput.ATTACK);
		this.useHeld = BotInput.has(f, BotInput.USE);
	}

	/** The current input state as flags, for display in the GUI. */
	public int inputFlags() {
		int flags = 0;
		flags = BotInput.with(flags, BotInput.FORWARD, this.forward > 0.0F);
		flags = BotInput.with(flags, BotInput.BACKWARD, this.forward < 0.0F);
		flags = BotInput.with(flags, BotInput.LEFT, this.strafing > 0.0F);
		flags = BotInput.with(flags, BotInput.RIGHT, this.strafing < 0.0F);
		flags = BotInput.with(flags, BotInput.JUMP, this.jumping);
		flags = BotInput.with(flags, BotInput.SNEAK, this.sneaking);
		flags = BotInput.with(flags, BotInput.SPRINT, this.sprinting);
		flags = BotInput.with(flags, BotInput.ATTACK, this.attackHeld);
		flags = BotInput.with(flags, BotInput.USE, this.useHeld);
		return flags;
	}

	/** Releases everything: movement, attack, use. */
	public void stopAll() {
		this.attackHeld = false;
		this.useHeld = false;

		if (this.attackWasHeld) {
			this.releaseAttack();
		}

		if (this.useWasHeld) {
			this.releaseUse();
		}

		this.attackWasHeld = false;
		this.useWasHeld = false;
		this.resetMovement();
		this.bot.zza = 0.0F;
		this.bot.xxa = 0.0F;
		this.bot.setJumping(false);
		this.bot.setShiftKeyDown(false);
		this.bot.setSprinting(false);
	}

	// ---------------------------------------------------------------- looking

	public void look(float yaw, float pitch) {
		this.bot.setYRot(yaw % 360.0F);
		this.bot.setXRot(Mth.clamp(pitch, -90.0F, 90.0F));
		this.bot.setYHeadRot(this.bot.getYRot());
	}

	public void turn(float yawDelta, float pitchDelta) {
		this.look(this.bot.getYRot() + yawDelta, this.bot.getXRot() + pitchDelta);
	}

	public void lookAt(Vec3 position) {
		this.bot.lookAt(EntityAnchorArgument.Anchor.EYES, position);
		this.bot.setYHeadRot(this.bot.getYRot());
	}

	// ---------------------------------------------------------------- combat

	/** Ticks the weapon needs to recharge. Approximation of the vanilla attack speed attribute per weapon class. */
	private int attackDelay() {
		ItemStack stack = this.bot.getMainHandItem();

		if (stack.isEmpty()) {
			return 6;
		}

		if (stack.is(ItemTags.SWORDS)) {
			return 13;
		}

		if (stack.is(ItemTags.AXES)) {
			return 25;
		}

		if (stack.is(ItemTags.SPEARS)) {
			return 20;
		}

		return 17;
	}

	/** Must be called when the held item changes: vanilla resets the attack charge in that case. */
	public void resetAttackCooldown() {
		this.ticksSinceAttack = 0;
	}

	public boolean isAttackReady() {
		return this.ticksSinceAttack >= this.attackDelay();
	}

	/** Attacks the entity if the weapon is recharged. The caller is responsible for range and line of sight. */
	public boolean tryAttack(Entity target) {
		if (!this.isAttackReady()) {
			return false;
		}

		this.bot.attack(target);
		this.bot.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
		this.bot.resetAttackStrengthTicker();
		this.bot.resetLastActionTime();
		this.ticksSinceAttack = 0;
		return true;
	}

	// ---------------------------------------------------------------- per tick

	public void onUpdate() {
		if (this.ticksSinceAttack < MAX_TICKS_SINCE_ATTACK) {
			this.ticksSinceAttack++;
		}

		if (this.attackHeld) {
			this.tickAttack();
		} else if (this.attackWasHeld) {
			this.releaseAttack();
		}

		this.attackWasHeld = this.attackHeld;

		if (this.useHeld) {
			this.tickUse();
		} else if (this.useWasHeld) {
			this.releaseUse();
		}

		this.useWasHeld = this.useHeld;

		float velocity = this.sneaking ? 0.3F : 1.0F;
		this.bot.zza = this.forward * velocity;
		this.bot.xxa = this.strafing * velocity;
		this.bot.setJumping(this.jumping);
		this.bot.setShiftKeyDown(this.sneaking);
		this.bot.setSprinting(this.sprinting);
	}

	private HitResult target() {
		return BotTracer.rayTrace(this.bot, 1.0F, BLOCK_REACH, false);
	}

	private void tickAttack() {
		HitResult hit = this.target();

		switch (hit.getType()) {
			case ENTITY -> {
				EntityHitResult entityHit = (EntityHitResult) hit;

				if (entityHit.getLocation().distanceToSqr(this.bot.getEyePosition()) <= ENTITY_REACH * ENTITY_REACH) {
					this.tryAttack(entityHit.getEntity());
				}
			}
			case BLOCK -> this.mineBlock((BlockHitResult) hit);
			default -> {
			}
		}
	}

	private void mineBlock(BlockHitResult blockHit) {
		if (this.blockHitDelay > 0) {
			this.blockHitDelay--;
			return;
		}

		ServerLevel level = this.bot.level();
		BlockPos pos = blockHit.getBlockPos();
		Direction side = blockHit.getDirection();

		if (this.bot.blockActionRestricted(level, pos, this.bot.gameMode.getGameModeForPlayer())) {
			return;
		}

		if (this.currentBlock != null && level.getBlockState(this.currentBlock).isAir()) {
			this.currentBlock = null;
			return;
		}

		BlockState state = level.getBlockState(pos);

		if (this.currentBlock == null || !this.currentBlock.equals(pos)) {
			if (this.currentBlock != null) {
				this.bot.gameMode.handleBlockBreakAction(this.currentBlock, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, side, level.getMaxY(), -1);
			}

			this.bot.gameMode.handleBlockBreakAction(pos, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, side, level.getMaxY(), -1);
			boolean notAir = !state.isAir();

			if (notAir && this.curBlockDamageMP == 0) {
				state.attack(level, pos, this.bot);
			}

			if (notAir && state.getDestroyProgress(this.bot, level, pos) >= 1) {
				// Instant break.
				this.currentBlock = null;
			} else {
				this.currentBlock = pos;
				this.curBlockDamageMP = 0;
			}
		} else {
			this.curBlockDamageMP += state.getDestroyProgress(this.bot, level, pos);

			if (this.curBlockDamageMP >= 1) {
				this.bot.gameMode.handleBlockBreakAction(pos, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, side, level.getMaxY(), -1);
				this.currentBlock = null;
				this.blockHitDelay = BLOCK_HIT_DELAY_TICKS;
			}

			level.destroyBlockProgress(-1, pos, (int) (this.curBlockDamageMP * 10));
		}

		this.bot.resetLastActionTime();
		this.bot.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
	}

	private void releaseAttack() {
		if (this.currentBlock == null) {
			return;
		}

		ServerLevel level = this.bot.level();
		level.destroyBlockProgress(-1, this.currentBlock, -1);
		this.bot.gameMode.handleBlockBreakAction(this.currentBlock, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, Direction.DOWN, level.getMaxY(), -1);
		this.currentBlock = null;
	}

	private void tickUse() {
		if (this.itemUseCooldown > 0) {
			this.itemUseCooldown--;
			return;
		}

		if (this.bot.isUsingItem()) {
			return;
		}

		HitResult hit = this.target();

		for (InteractionHand hand : InteractionHand.values()) {
			switch (hit.getType()) {
				case BLOCK -> {
					this.bot.resetLastActionTime();
					ServerLevel level = this.bot.level();
					BlockHitResult blockHit = (BlockHitResult) hit;
					BlockPos pos = blockHit.getBlockPos();
					Direction side = blockHit.getDirection();

					if (pos.getY() < level.getMaxY() - (side == Direction.UP ? 1 : 0) && level.mayInteract(this.bot, pos)) {
						InteractionResult result = this.bot.gameMode.useItemOn(this.bot, level, this.bot.getItemInHand(hand), hand, blockHit);

						if (result instanceof InteractionResult.Success success) {
							if (success.swingSource() == InteractionResult.SwingSource.SERVER_ONLY) {
								this.bot.swing(hand, SwingAnimation.DEFAULT, true);
							}

							this.itemUseCooldown = USE_COOLDOWN_TICKS;
							return;
						}
					}
				}
				case ENTITY -> {
					this.bot.resetLastActionTime();
					EntityHitResult entityHit = (EntityHitResult) hit;
					Entity entity = entityHit.getEntity();
					Vec3 relativeHitPos = entityHit.getLocation().subtract(entity.getX(), entity.getY(), entity.getZ());

					if (entity.interact(this.bot, hand, relativeHitPos).consumesAction()) {
						this.itemUseCooldown = USE_COOLDOWN_TICKS;
						return;
					}

					if (this.bot.interactOn(entity, hand, relativeHitPos).consumesAction()) {
						this.itemUseCooldown = USE_COOLDOWN_TICKS;
						return;
					}
				}
				default -> {
				}
			}

			ItemStack held = this.bot.getItemInHand(hand);

			if (this.bot.gameMode.useItem(this.bot, this.bot.level(), held, hand).consumesAction()) {
				this.itemUseCooldown = USE_COOLDOWN_TICKS;
				return;
			}
		}
	}

	private void releaseUse() {
		this.itemUseCooldown = 0;
		this.bot.releaseUsingItem();
	}
}
