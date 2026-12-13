package dev.aiplayers.ai;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

import dev.aiplayers.AiPlayersConfig;
import dev.aiplayers.bot.ActionPack;
import dev.aiplayers.bot.BotMode;
import dev.aiplayers.bot.BotPlayer;
import dev.aiplayers.bot.BotTracer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Decision making of a single bot. Runs once per tick, before the bot's {@link ActionPack} is applied.
 *
 * <p>Priority order: survive (keep afloat), fight nearby hostiles, eat when hungry, then behave according to the
 * current {@link BotMode}.
 */
public final class Brain {
	private enum Nav {
		/** Walking towards the goal. */
		MOVING,
		/** The goal has been reached. */
		ARRIVED,
		/** No way to the goal could be found. */
		FAILED,
		/** Nothing to do this tick (waiting for the search budget or the next search). */
		WAITING
	}

	private static final int SEARCH_COOLDOWN_TICKS = 10;
	private static final int FAILURE_BACKOFF_TICKS = 60;
	private static final int MAX_FAILED_SEARCHES = 3;
	private static final int MAX_STUCK_EVENTS = 3;
	private static final int THREAT_SCAN_INTERVAL_TICKS = 5;
	private static final int EAT_CHECK_INTERVAL_TICKS = 40;
	private static final double THREAT_RANGE = 8.0D;
	private static final double GOTO_THREAT_RANGE = 3.0D;
	private static final double MELEE_REACH = 3.0D;
	private static final double DIRECT_CHASE_RANGE = 4.5D;
	/** Hostile mobs that a bot must never pick a fight with (registry paths). */
	private static final Set<String> NEVER_ATTACKED = Set.of("warden", "ender_dragon", "wither");

	private final BotPlayer bot;
	private final PathFollower follower = new PathFollower();

	private BlockPos anchor;
	private BlockPos gotoTarget;
	private BlockPos wanderGoal;
	private BlockPos pathGoal;
	private LivingEntity target;
	private boolean approachingOwner;
	private int searchCooldown;
	private int failedSearches;
	private int stuckEvents;
	private int wanderDelay;
	private int eatCooldown;
	private int threatScanCooldown;

	public Brain(BotPlayer bot) {
		this.bot = bot;
	}

	// ---------------------------------------------------------------- state changes

	public void onModeChanged(BotMode mode) {
		this.follower.clear();
		this.pathGoal = null;
		this.target = null;
		this.wanderGoal = null;
		this.approachingOwner = false;
		this.failedSearches = 0;
		this.stuckEvents = 0;
		this.searchCooldown = 0;
		this.wanderDelay = 0;
		this.anchor = (mode == BotMode.WANDER || mode == BotMode.GUARD) ? this.bot.blockPosition() : null;

		if (mode != BotMode.GOTO) {
			this.gotoTarget = null;
		}
	}

	/** Sets the destination for {@link BotMode#GOTO}. The bot must be switched to that mode separately. */
	public void setGotoTarget(BlockPos destination) {
		this.gotoTarget = destination;
		this.pathGoal = null;
		this.failedSearches = 0;
		this.stuckEvents = 0;
		this.searchCooldown = 0;
		this.follower.clear();
	}

	public void onTeleported() {
		this.follower.clear();
		this.pathGoal = null;
		this.searchCooldown = 0;
	}

	// ---------------------------------------------------------------- tick

	public void tick() {
		BotMode mode = this.bot.botMode();

		if (mode == BotMode.MANUAL) {
			return;
		}

		ActionPack pack = this.bot.actionPack();
		pack.resetMovement();

		if (this.searchCooldown > 0) {
			this.searchCooldown--;
		}

		if (this.eatCooldown > 0) {
			this.eatCooldown--;
		}

		// Never sink: keep swimming upwards in water and lava.
		if (this.bot.isInWater() || this.bot.isInLava()) {
			pack.setJumping(true);
		}

		if ((mode == BotMode.WANDER || mode == BotMode.GUARD) && this.anchor == null) {
			this.anchor = this.bot.blockPosition();
		}

		// Eating takes a while and must not be interrupted by switching items.
		if (!this.bot.isUsingItem()) {
			LivingEntity threat = this.findThreat(mode);

			if (threat != null) {
				this.fight(threat);
				return;
			}

			if (AiPlayersConfig.get().autoEat && this.eatCooldown == 0) {
				if (BotItems.startEating(this.bot)) {
					return;
				}

				this.eatCooldown = EAT_CHECK_INTERVAL_TICKS;
			}
		}

		switch (mode) {
			case FOLLOW -> this.tickFollow();
			case WANDER -> this.tickWander();
			case GUARD -> this.tickGuard();
			case GOTO -> this.tickGoto();
			default -> this.follower.clear();
		}
	}

	// ---------------------------------------------------------------- modes

	private void tickFollow() {
		ServerPlayer owner = this.bot.botOwner();

		if (owner == null) {
			this.follower.clear();
			return;
		}

		AiPlayersConfig config = AiPlayersConfig.get();

		if (owner.level() != this.bot.level() || this.bot.distanceToSqr(owner) > config.followTeleportDistance * config.followTeleportDistance) {
			this.bot.moveNear(owner.level(), owner.position());
			return;
		}

		double dx = owner.getX() - this.bot.getX();
		double dz = owner.getZ() - this.bot.getZ();
		double distance = Math.sqrt(dx * dx + dz * dz);
		double stopDistance = config.followStopDistance;

		// Hysteresis: start approaching well outside the stop distance, stop as soon as it is reached.
		if (distance > stopDistance + 1.5D) {
			this.approachingOwner = true;
		} else if (distance <= stopDistance) {
			this.approachingOwner = false;
		}

		if (this.approachingOwner) {
			Nav nav = this.navigate(owner.blockPosition(), (int) stopDistance, distance > 8.0D);

			if (nav == Nav.ARRIVED || nav == Nav.FAILED) {
				this.approachingOwner = false;
			}
		} else {
			this.follower.clear();
			this.bot.actionPack().lookAt(owner.getEyePosition());
		}
	}

	private void tickWander() {
		if (this.wanderGoal == null) {
			if (this.wanderDelay > 0) {
				this.wanderDelay--;
				return;
			}

			this.wanderGoal = this.pickWanderTarget();

			if (this.wanderGoal == null) {
				this.wanderDelay = 40;
				return;
			}
		}

		Nav nav = this.navigate(this.wanderGoal, 0, false);

		if (nav == Nav.ARRIVED || nav == Nav.FAILED) {
			this.wanderGoal = null;
			this.wanderDelay = 60 + ThreadLocalRandom.current().nextInt(100);
		}
	}

	private BlockPos pickWanderTarget() {
		int radius = AiPlayersConfig.get().wanderRadius;
		ThreadLocalRandom random = ThreadLocalRandom.current();

		for (int attempt = 0; attempt < 6; attempt++) {
			int x = this.anchor.getX() + random.nextInt(-radius, radius + 1);
			int z = this.anchor.getZ() + random.nextInt(-radius, radius + 1);
			BlockPos candidate = PathFinder.findStandable(this.bot.level(), new BlockPos(x, this.anchor.getY(), z));

			if (candidate != null && horizontalDistanceSq(candidate, this.bot.position()) >= 9.0D) {
				return candidate;
			}
		}

		return null;
	}

	private void tickGuard() {
		if (horizontalDistanceSq(this.anchor, this.bot.position()) > 2.5D * 2.5D) {
			this.navigate(this.anchor, 1, false);
		} else {
			this.follower.clear();
		}
	}

	private void tickGoto() {
		if (this.gotoTarget == null) {
			this.bot.setBotMode(BotMode.IDLE);
			return;
		}

		Nav nav = this.navigate(this.gotoTarget, 0, true);

		if (nav == Nav.ARRIVED) {
			this.bot.notifyOwner(Component.literal(this.bot.botName() + " arrived at its destination."));
			this.bot.setBotMode(BotMode.IDLE);
		} else if (nav == Nav.FAILED) {
			this.bot.notifyOwner(Component.literal(this.bot.botName() + " could not find a way to its destination."));
			this.bot.setBotMode(BotMode.IDLE);
		}
	}

	// ---------------------------------------------------------------- combat

	private LivingEntity findThreat(BotMode mode) {
		AiPlayersConfig config = AiPlayersConfig.get();
		double range = switch (mode) {
			case GUARD -> (double) config.guardRadius;
			case GOTO -> GOTO_THREAT_RANGE;
			default -> THREAT_RANGE;
		};

		if (this.target != null) {
			if (this.isValidTarget(this.target, mode, range * 1.5D)) {
				return this.target;
			}

			this.target = null;
		}

		if (this.threatScanCooldown > 0) {
			this.threatScanCooldown--;
			return null;
		}

		this.threatScanCooldown = THREAT_SCAN_INTERVAL_TICKS - 1;

		AABB box = this.bot.getBoundingBox().inflate(range);
		List<Entity> candidates = this.bot.level().getEntities(this.bot, box, entity -> entity instanceof Enemy && entity instanceof LivingEntity);
		LivingEntity best = null;
		double bestDistance = Double.MAX_VALUE;

		for (Entity candidate : candidates) {
			LivingEntity living = (LivingEntity) candidate;

			if (!this.isValidTarget(living, mode, range) || !this.hasLineOfSight(living)) {
				continue;
			}

			double distance = this.bot.distanceToSqr(living);

			if (distance < bestDistance) {
				best = living;
				bestDistance = distance;
			}
		}

		this.target = best;
		return best;
	}

	private boolean isValidTarget(LivingEntity living, BotMode mode, double range) {
		if (!living.isAlive() || living.isSpectator()) {
			return false;
		}

		if (NEVER_ATTACKED.contains(BuiltInRegistries.ENTITY_TYPE.getKey(living.getType()).getPath())) {
			return false;
		}

		if (this.bot.distanceToSqr(living) > range * range) {
			return false;
		}

		if (mode == BotMode.GUARD && this.anchor != null) {
			int radius = AiPlayersConfig.get().guardRadius;
			double dx = living.getX() - (this.anchor.getX() + 0.5D);
			double dz = living.getZ() - (this.anchor.getZ() + 0.5D);

			if (dx * dx + dz * dz > (double) radius * radius) {
				return false;
			}
		}

		return true;
	}

	private boolean hasLineOfSight(LivingEntity other) {
		Vec3 from = this.bot.getEyePosition();
		Vec3 to = other.getEyePosition();
		return this.bot.level().clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, this.bot)).getType() == HitResult.Type.MISS;
	}

	private void fight(LivingEntity enemy) {
		ActionPack pack = this.bot.actionPack();
		BotItems.selectBestWeapon(this.bot);

		Vec3 aim = enemy.getEyePosition();
		double distance = Math.sqrt(this.bot.getEyePosition().distanceToSqr(aim));
		pack.lookAt(aim);

		if (distance <= MELEE_REACH) {
			HitResult hit = BotTracer.rayTrace(this.bot, 1.0F, MELEE_REACH, false);

			if (hit instanceof EntityHitResult entityHit && entityHit.getEntity() == enemy) {
				pack.tryAttack(enemy);
			}

			if (distance > 1.8D) {
				pack.setForward(1.0F);
			}

			this.follower.clear();
			return;
		}

		double verticalGap = Math.abs(enemy.getY() - this.bot.getY());

		if (distance <= DIRECT_CHASE_RANGE && verticalGap < 1.2D && this.hasLineOfSight(enemy)) {
			pack.setForward(1.0F);
			pack.setSprinting(true);

			if (this.bot.onGround() && this.bot.horizontalCollision) {
				pack.setJumping(true);
			}

			this.follower.clear();
			return;
		}

		this.navigate(enemy.blockPosition(), 1, true);
	}

	// ---------------------------------------------------------------- navigation

	private static double horizontalDistanceSq(BlockPos pos, Vec3 position) {
		double dx = pos.getX() + 0.5D - position.x;
		double dz = pos.getZ() + 0.5D - position.z;
		return dx * dx + dz * dz;
	}

	private static double horizontalDistanceSq(BlockPos a, BlockPos b) {
		double dx = a.getX() - b.getX();
		double dz = a.getZ() - b.getZ();
		return dx * dx + dz * dz;
	}

	private boolean isWithinGoal(BlockPos goal, int radius) {
		double dx = goal.getX() + 0.5D - this.bot.getX();
		double dz = goal.getZ() + 0.5D - this.bot.getZ();
		double reach = radius + 0.6D;
		return dx * dx + dz * dz <= reach * reach && Math.abs(goal.getY() - this.bot.getY()) <= 1.5D;
	}

	/**
	 * Walks towards {@code goal}, searching a new path when there is none or the goal moved away from the one the
	 * current path was made for.
	 */
	private Nav navigate(BlockPos goal, int radius, boolean sprint) {
		if (this.isWithinGoal(goal, radius)) {
			this.follower.clear();
			this.pathGoal = null;
			this.stuckEvents = 0;
			return Nav.ARRIVED;
		}

		boolean goalMoved = this.pathGoal == null || horizontalDistanceSq(goal, this.pathGoal) > 4.0D;

		if ((!this.follower.hasPath() || goalMoved) && this.searchCooldown == 0 && PathBudget.tryAcquire()) {
			this.searchCooldown = SEARCH_COOLDOWN_TICKS;
			PathFinder.Result result = PathFinder.search(this.bot.level(), this.bot.blockPosition(), goal, radius, AiPlayersConfig.get().maxPathSearchNodes);
			this.pathGoal = goal;

			if (result.nodes().isEmpty()) {
				this.follower.clear();

				if (result.reached()) {
					return Nav.ARRIVED;
				}

				if (++this.failedSearches >= MAX_FAILED_SEARCHES) {
					this.failedSearches = 0;
					this.searchCooldown = FAILURE_BACKOFF_TICKS;
					return Nav.FAILED;
				}

				return Nav.WAITING;
			}

			this.failedSearches = 0;
			this.follower.setPath(result);
		}

		if (!this.follower.hasPath()) {
			return Nav.WAITING;
		}

		PathFollower.Status status = this.follower.follow(this.bot, sprint);

		switch (status) {
			case MOVING -> {
				return Nav.MOVING;
			}
			case OFF_PATH -> {
				this.follower.clear();
				this.searchCooldown = 0;
				return Nav.WAITING;
			}
			case STUCK -> {
				this.follower.clear();

				if (++this.stuckEvents >= MAX_STUCK_EVENTS) {
					this.stuckEvents = 0;
					this.searchCooldown = FAILURE_BACKOFF_TICKS;
					return Nav.FAILED;
				}

				this.searchCooldown = 0;
				return Nav.WAITING;
			}
			default -> {
				// FINISHED: either at the goal, or at the end of a partial path. The next tick decides which.
				return Nav.WAITING;
			}
		}
	}
}
