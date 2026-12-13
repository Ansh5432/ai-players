package dev.aiplayers.bot;

import java.util.Locale;

/**
 * High level behaviour of a bot. {@link #MANUAL} disables the AI entirely; every other mode is driven by the
 * {@code Brain}.
 */
public enum BotMode {
	/** Stand still, but still defend against nearby hostiles and eat when hungry. */
	IDLE,
	/** Follow the owner, teleporting if the owner gets too far away. */
	FOLLOW,
	/** Roam randomly around the position where the mode was set. */
	WANDER,
	/** Hold the position where the mode was set and attack hostiles that come near. */
	GUARD,
	/** Walk to a single target block, then switch to {@link #IDLE}. */
	GOTO,
	/** AI disabled: the bot only does what the controlling user sends. */
	MANUAL;

	private static final BotMode[] VALUES = values();

	public static BotMode byOrdinal(int ordinal) {
		return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : IDLE;
	}

	public String translationKey() {
		return "gui.aiplayers.mode." + this.name().toLowerCase(Locale.ROOT);
	}

	public String commandName() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	/** Modes a user may pick directly (GOTO is only entered through a target). */
	public boolean isUserSelectable() {
		return this != GOTO;
	}
}
