package dev.aiplayers.ai;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * A* over integer "feet cells" for a two block tall walker.
 *
 * <p>Supported moves are walking in eight directions (diagonals never cut corners), stepping up one block and
 * dropping up to three blocks. Cells containing fluids, fire, powder snow or standing on magma are avoided. The
 * search never touches unloaded chunks and gives up after a configurable number of expanded nodes, in which case
 * the path to the node closest to the goal is returned.
 *
 * <p>Known limitations: doors, ladders, vines, swimming and block placement/breaking are not planned.
 */
public final class PathFinder {
	/** Path result. {@code nodes} excludes the start cell. {@code reached} is false for best-effort partial paths. */
	public record Result(List<BlockPos> nodes, boolean reached) {
	}

	private static final int MAX_DROP = 3;
	private static final double DIAGONAL_COST = Math.sqrt(2.0D);
	private static final int[][] DIRECTIONS = {
			{1, 0}, {-1, 0}, {0, 1}, {0, -1},
			{1, 1}, {1, -1}, {-1, 1}, {-1, -1}
	};

	private final ServerLevel level;
	private final int maxNodes;
	private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
	private final Map<Long, Boolean> fitCache = new HashMap<>();
	private final Map<Long, Boolean> supportCache = new HashMap<>();

	private PathFinder(ServerLevel level, int maxNodes) {
		this.level = level;
		this.maxNodes = maxNodes;
	}

	/**
	 * Searches a path from {@code start} to a cell within {@code goalRadius} blocks (horizontally, and at most one
	 * block vertically) of {@code goal}.
	 */
	public static Result search(ServerLevel level, BlockPos start, BlockPos goal, int goalRadius, int maxNodes) {
		return new PathFinder(level, maxNodes).run(start, goal, goalRadius);
	}

	/**
	 * Finds a cell near {@code pos} where a bot can stand, looking a few blocks down and two blocks up.
	 *
	 * @return the standable cell or null if there is none
	 */
	public static BlockPos findStandable(ServerLevel level, BlockPos pos) {
		PathFinder finder = new PathFinder(level, 0);
		int[] offsets = {0, -1, -2, -3, -4, 1, 2};

		for (int offset : offsets) {
			int y = pos.getY() + offset;

			if (finder.fits(pos.getX(), y, pos.getZ()) && finder.supported(pos.getX(), y, pos.getZ())) {
				return new BlockPos(pos.getX(), y, pos.getZ());
			}
		}

		return null;
	}

	// ---------------------------------------------------------------- search

	private static final class Node {
		final int x;
		final int y;
		final int z;
		final double h;
		double g;
		double f;
		Node parent;
		boolean closed;

		Node(int x, int y, int z, double g, double h, Node parent) {
			this.x = x;
			this.y = y;
			this.z = z;
			this.g = g;
			this.h = h;
			this.f = g + h;
			this.parent = parent;
		}
	}

	private record Entry(Node node, double f) {
	}

	private Result run(BlockPos startPos, BlockPos goal, int goalRadius) {
		Map<Long, Node> nodes = new HashMap<>();
		PriorityQueue<Entry> open = new PriorityQueue<>(Comparator.comparingDouble(Entry::f));

		Node start = new Node(startPos.getX(), startPos.getY(), startPos.getZ(), 0.0D, heuristic(startPos.getX(), startPos.getY(), startPos.getZ(), goal, goalRadius), null);
		nodes.put(key(start.x, start.y, start.z), start);
		open.add(new Entry(start, start.f));
		Node best = start;
		int expanded = 0;

		while (!open.isEmpty() && expanded < this.maxNodes) {
			Entry entry = open.poll();
			Node current = entry.node();

			if (current.closed || entry.f() > current.f) {
				continue; // stale queue entry
			}

			if (isGoal(current.x, current.y, current.z, goal, goalRadius)) {
				return new Result(buildPath(current), true);
			}

			current.closed = true;
			expanded++;

			for (int[] direction : DIRECTIONS) {
				int dx = direction[0];
				int dz = direction[1];
				boolean diagonal = dx != 0 && dz != 0;
				int nx = current.x + dx;
				int nz = current.z + dz;

				if (diagonal && (!this.fits(current.x + dx, current.y, current.z) || !this.fits(current.x, current.y, current.z + dz))) {
					continue; // would cut a corner
				}

				if (this.fits(nx, current.y, nz)) {
					if (this.supported(nx, current.y, nz)) {
						best = this.relax(nodes, open, current, nx, current.y, nz, diagonal ? DIAGONAL_COST : 1.0D, goal, goalRadius, best);
					} else if (!diagonal) {
						// Nothing to stand on: try to drop down.
						for (int drop = 1; drop <= MAX_DROP; drop++) {
							int ny = current.y - drop;

							if (!this.fits(nx, ny, nz)) {
								break;
							}

							if (this.supported(nx, ny, nz)) {
								best = this.relax(nodes, open, current, nx, ny, nz, 1.0D + 0.5D * drop, goal, goalRadius, best);
								break;
							}
						}
					}
				} else if (!diagonal && this.fits(current.x, current.y + 1, current.z) && this.fits(nx, current.y + 1, nz) && this.supported(nx, current.y + 1, nz)) {
					// Step up one block (requires head room above the current cell).
					best = this.relax(nodes, open, current, nx, current.y + 1, nz, 1.6D, goal, goalRadius, best);
				}
			}
		}

		if (best == start) {
			return new Result(List.of(), isGoal(start.x, start.y, start.z, goal, goalRadius));
		}

		return new Result(buildPath(best), false);
	}

	private Node relax(Map<Long, Node> nodes, PriorityQueue<Entry> open, Node parent, int x, int y, int z, double cost, BlockPos goal, int goalRadius, Node best) {
		long key = key(x, y, z);
		double g = parent.g + cost;
		Node existing = nodes.get(key);

		if (existing != null) {
			if (existing.closed || g >= existing.g) {
				return best;
			}

			// Better route to an already known cell: update it and queue a fresh entry (the old one becomes stale).
			existing.g = g;
			existing.f = g + existing.h;
			existing.parent = parent;
			open.add(new Entry(existing, existing.f));
			return betterOf(best, existing);
		}

		Node created = new Node(x, y, z, g, heuristic(x, y, z, goal, goalRadius), parent);
		nodes.put(key, created);
		open.add(new Entry(created, created.f));
		return betterOf(best, created);
	}

	private static Node betterOf(Node currentBest, Node candidate) {
		if (candidate.h < currentBest.h - 1.0E-9D || (Math.abs(candidate.h - currentBest.h) <= 1.0E-9D && candidate.g < currentBest.g)) {
			return candidate;
		}

		return currentBest;
	}

	private static List<BlockPos> buildPath(Node end) {
		List<BlockPos> path = new ArrayList<>();

		for (Node node = end; node.parent != null; node = node.parent) {
			path.add(new BlockPos(node.x, node.y, node.z));
		}

		Collections.reverse(path);
		return path;
	}

	private static boolean isGoal(int x, int y, int z, BlockPos goal, int radius) {
		int dx = x - goal.getX();
		int dz = z - goal.getZ();
		return dx * dx + dz * dz <= radius * radius && Math.abs(y - goal.getY()) <= 1;
	}

	private static double heuristic(int x, int y, int z, BlockPos goal, int radius) {
		double dx = Math.abs(x - goal.getX());
		double dz = Math.abs(z - goal.getZ());
		double horizontal = Math.max(dx, dz) + (DIAGONAL_COST - 1.0D) * Math.min(dx, dz);
		return Math.max(0.0D, horizontal - radius) + 0.5D * Math.abs(y - goal.getY());
	}

	/** Packs a cell into a long: 26 bits x, 26 bits z, 12 bits y (offset so that negative y works). */
	private static long key(int x, int y, int z) {
		return ((long) x << 38) | (((long) z & 0x3FFFFFFL) << 12) | ((y + 2048) & 0xFFFL);
	}

	// ---------------------------------------------------------------- terrain queries

	private static boolean isHazard(BlockState state) {
		return !state.getFluidState().isEmpty()
				|| state.is(BlockTags.FIRE)
				|| state.is(Blocks.POWDER_SNOW)
				|| state.is(Blocks.MAGMA_BLOCK);
	}

	/** Whether a player can occupy the feet cell (x, y, z), i.e. feet and head cells are free and harmless. */
	private boolean fits(int x, int y, int z) {
		long key = key(x, y, z);
		Boolean cached = this.fitCache.get(key);

		if (cached != null) {
			return cached;
		}

		boolean result = this.computeFits(x, y, z);
		this.fitCache.put(key, result);
		return result;
	}

	private boolean computeFits(int x, int y, int z) {
		if (y < this.level.getMinY() || y + 1 > this.level.getMaxY()) {
			return false;
		}

		this.cursor.set(x, y, z);

		if (!this.level.hasChunkAt(this.cursor)) {
			return false;
		}

		BlockState feet = this.level.getBlockState(this.cursor);
		this.cursor.set(x, y + 1, z);
		BlockState head = this.level.getBlockState(this.cursor);

		if (isHazard(feet) || isHazard(head)) {
			return false;
		}

		if (feet.isAir() && head.isAir()) {
			return true;
		}

		return this.level.noCollision(new AABB(x + 0.2D, y + 0.13D, z + 0.2D, x + 0.8D, y + 1.8D, z + 0.8D));
	}

	/** Whether the block below the feet cell (x, y, z) can be stood on. */
	private boolean supported(int x, int y, int z) {
		long key = key(x, y, z);
		Boolean cached = this.supportCache.get(key);

		if (cached != null) {
			return cached;
		}

		boolean result = this.computeSupported(x, y, z);
		this.supportCache.put(key, result);
		return result;
	}

	private boolean computeSupported(int x, int y, int z) {
		this.cursor.set(x, y - 1, z);

		if (!this.level.hasChunkAt(this.cursor)) {
			return false;
		}

		BlockState below = this.level.getBlockState(this.cursor);

		if (below.is(Blocks.MAGMA_BLOCK)) {
			return false;
		}

		if (below.isCollisionShapeFullBlock(this.level, this.cursor)) {
			return true;
		}

		if (below.isAir()) {
			return false;
		}

		// Partial blocks (slabs, stairs, carpets, ...): standable if something solid is within reach below the feet.
		return !this.level.noCollision(new AABB(x + 0.2D, y - 0.6D, z + 0.2D, x + 0.8D, y + 0.12D, z + 0.8D));
	}
}
