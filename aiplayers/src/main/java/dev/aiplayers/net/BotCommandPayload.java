package dev.aiplayers.net;

import java.util.UUID;

import dev.aiplayers.AiPlayersMod;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client to server: a request from the GUI. Which fields are used depends on {@link Op}; unused fields are ignored.
 *
 * <ul>
 *   <li>{@code text}: bot name for SPAWN (may be empty)</li>
 *   <li>{@code value}: mode ordinal for SET_MODE, input flags for INPUT</li>
 *   <li>{@code yaw}, {@code pitch}: rotation delta in degrees for LOOK_DELTA</li>
 * </ul>
 */
public record BotCommandPayload(Op op, UUID bot, String text, int value, float yaw, float pitch) implements CustomPacketPayload {
	public static final int MAX_TEXT_LENGTH = 64;

	public enum Op {
		LIST,
		SPAWN,
		DESPAWN,
		SET_MODE,
		BRING,
		GOTO_CROSSHAIR,
		INPUT,
		LOOK_DELTA,
		LOOK_AT_ME;

		private static final Op[] VALUES = values();

		/** Returns null for an unknown ordinal so that the server can ignore packets from newer clients. */
		public static Op byOrdinal(int ordinal) {
			return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : null;
		}
	}

	public static final CustomPacketPayload.Type<BotCommandPayload> TYPE = new CustomPacketPayload.Type<>(AiPlayersMod.id("command"));
	public static final StreamCodec<FriendlyByteBuf, BotCommandPayload> CODEC = CustomPacketPayload.codec(BotCommandPayload::write, BotCommandPayload::new);

	private static final UUID NO_BOT = new UUID(0L, 0L);

	public BotCommandPayload(FriendlyByteBuf buf) {
		this(Op.byOrdinal(buf.readByte()), new UUID(buf.readLong(), buf.readLong()), buf.readUtf(), buf.readVarInt(), buf.readFloat(), buf.readFloat());
	}

	public static BotCommandPayload of(Op op) {
		return new BotCommandPayload(op, NO_BOT, "", 0, 0.0F, 0.0F);
	}

	public static BotCommandPayload of(Op op, UUID bot) {
		return new BotCommandPayload(op, bot, "", 0, 0.0F, 0.0F);
	}

	public static BotCommandPayload ofValue(Op op, UUID bot, int value) {
		return new BotCommandPayload(op, bot, "", value, 0.0F, 0.0F);
	}

	public static BotCommandPayload spawn(String name) {
		return new BotCommandPayload(Op.SPAWN, NO_BOT, name, 0, 0.0F, 0.0F);
	}

	public static BotCommandPayload look(UUID bot, float yawDelta, float pitchDelta) {
		return new BotCommandPayload(Op.LOOK_DELTA, bot, "", 0, yawDelta, pitchDelta);
	}

	public void write(FriendlyByteBuf buf) {
		buf.writeByte(this.op == null ? -1 : this.op.ordinal());
		buf.writeLong(this.bot.getMostSignificantBits());
		buf.writeLong(this.bot.getLeastSignificantBits());
		buf.writeUtf(this.text);
		buf.writeVarInt(this.value);
		buf.writeFloat(this.yaw);
		buf.writeFloat(this.pitch);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
