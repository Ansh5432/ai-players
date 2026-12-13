package dev.aiplayers.net;

import java.util.UUID;

import dev.aiplayers.bot.BotMode;

import net.minecraft.network.FriendlyByteBuf;

/** Snapshot of a bot as shown in the GUI. */
public record BotInfo(UUID id, String name, BotMode mode, float health, int food, int x, int y, int z, int inputFlags) {
	public BotInfo(FriendlyByteBuf buf) {
		this(new UUID(buf.readLong(), buf.readLong()), buf.readUtf(), BotMode.byOrdinal(buf.readByte()), buf.readFloat(), buf.readVarInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readVarInt());
	}

	public void write(FriendlyByteBuf buf) {
		buf.writeLong(this.id.getMostSignificantBits());
		buf.writeLong(this.id.getLeastSignificantBits());
		buf.writeUtf(this.name);
		buf.writeByte(this.mode.ordinal());
		buf.writeFloat(this.health);
		buf.writeVarInt(this.food);
		buf.writeInt(this.x);
		buf.writeInt(this.y);
		buf.writeInt(this.z);
		buf.writeVarInt(this.inputFlags);
	}
}
