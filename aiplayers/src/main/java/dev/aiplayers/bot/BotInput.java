package dev.aiplayers.bot;

/** Bit flags describing the manual input state of a bot. Shared by server and client. */
public final class BotInput {
	public static final int FORWARD = 1;
	public static final int BACKWARD = 1 << 1;
	public static final int LEFT = 1 << 2;
	public static final int RIGHT = 1 << 3;
	public static final int JUMP = 1 << 4;
	public static final int SNEAK = 1 << 5;
	public static final int SPRINT = 1 << 6;
	public static final int ATTACK = 1 << 7;
	public static final int USE = 1 << 8;
	public static final int MASK = (1 << 9) - 1;

	private BotInput() {
	}

	public static boolean has(int flags, int bit) {
		return (flags & bit) != 0;
	}

	public static int with(int flags, int bit, boolean enabled) {
		return enabled ? (flags | bit) : (flags & ~bit);
	}

	public static int toggle(int flags, int bit) {
		return flags ^ bit;
	}
}
