package dev.aiplayers.ai;

import dev.aiplayers.AiPlayersConfig;

/**
 * Limits how many path searches are started per server tick across all bots, so that many bots re-planning at the
 * same time cannot stall the server. A bot that is refused simply tries again on the next tick.
 *
 * <p>Only ever accessed from the server thread.
 */
public final class PathBudget {
	private static int used;

	private PathBudget() {
	}

	public static void reset() {
		used = 0;
	}

	public static boolean tryAcquire() {
		if (used >= AiPlayersConfig.get().pathSearchesPerTick) {
			return false;
		}

		used++;
		return true;
	}
}
