package dev.aiplayers.ai;

import java.util.List;

import dev.aiplayers.bot.ActionPack;
import dev.aiplayers.bot.BotPlayer;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Steers a bot along a path found by {@link PathFinder}. */
public final class PathFollower {
	public enum Status {
		/** Still walking along the path. */
		MOVING,
		/** Every node of the path has been reached. */
		FINISHED,
		/** The bot was pushed too far away from the path to continue. */
		OFF_PATH,
		/** The bot has not made any progress for a while. */
		STUCK
	}

	private static final double NODE_REACHED_HORIZONTAL_SQ = 0.35D * 0.35D;
	private static final double NODE_REACHED_VERTICAL = 1.5D;
	private static final double OFF_PATH_HORIZONTAL_SQ = 6.0D * 6.0D;
	private static final double OFF_PATH_VERTICAL = 4.0D;
	private static final double NO_PROGRESS_SQ = 1.0E-4D;
	private static final int STUCK_TICKS = 30;

	private List<BlockPos> path = List.of();
	private int index;
	private boolean complete;
	private int stuckTicks;
	private Vec3 lastPosition;

	public void setPath(PathFinder.Result result) {
		this.path = result.nodes();
		this.complete = result.reached();
		this.index = 0;
		this.stuckTicks = 0;
		this.lastPosition = null;
	}

	public void clear() {
		this.path = List.of();
		this.complete = false;
		this.index = 0;
		this.stuckTicks = 0;
		this.lastPosition = null;
	}

	public boolean hasPath() {
		return this.index < this.path.size();
	}

	/** Whether the current path ends at the goal (as opposed to a best-effort partial path). */
	public boolean isComplete() {
		return this.complete;
	}

	/**
	 * Applies this tick's inputs to walk along the path.
	 *
	 * @param sprint whether the bot should sprint
	 */
	public Status follow(BotPlayer bot, boolean sprint) {
		while (this.index < this.path.size()) {
			BlockPos node = this.path.get(this.index);
			double dx = node.getX() + 0.5D - bot.getX();
			double dz = node.getZ() + 0.5D - bot.getZ();
			double dy = node.getY() - bot.getY();

			if (dx * dx + dz * dz <= NODE_REACHED_HORIZONTAL_SQ && Math.abs(dy) < NODE_REACHED_VERTICAL) {
				this.index++;
				this.stuckTicks = 0;
			} else {
				break;
			}
		}

		if (this.index >= this.path.size()) {
			return Status.FINISHED;
		}

		BlockPos node = this.path.get(this.index);
		double dx = node.getX() + 0.5D - bot.getX();
		double dz = node.getZ() + 0.5D - bot.getZ();
		double dy = node.getY() - bot.getY();

		if (dx * dx + dz * dz > OFF_PATH_HORIZONTAL_SQ || Math.abs(dy) > OFF_PATH_VERTICAL) {
			return Status.OFF_PATH;
		}

		Vec3 position = bot.position();

		if (this.lastPosition != null && position.distanceToSqr(this.lastPosition) < NO_PROGRESS_SQ) {
			this.stuckTicks++;
		} else {
			this.stuckTicks = 0;
		}

		this.lastPosition = position;

		if (this.stuckTicks > STUCK_TICKS) {
			this.stuckTicks = 0;
			return Status.STUCK;
		}

		ActionPack pack = bot.actionPack();
		pack.look((float) Math.toDegrees(Math.atan2(-dx, dz)), 0.0F);
		pack.setForward(1.0F);
		pack.setSprinting(sprint);

		boolean needsToClimb = node.getY() > bot.blockPosition().getY();

		if (bot.onGround() && (needsToClimb || bot.horizontalCollision)) {
			pack.setJumping(true);
		}

		return Status.MOVING;
	}
}
