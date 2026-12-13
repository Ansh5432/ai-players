package dev.aiplayers.net;

import java.util.ArrayList;
import java.util.List;

import dev.aiplayers.AiPlayersMod;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server to client: the bots the receiving player may control, plus limits for the GUI. */
public record BotListPayload(List<BotInfo> bots, int maxBots, boolean canSpawn) implements CustomPacketPayload {
	/** Upper bound accepted when decoding, to keep a malformed packet from allocating unbounded memory. */
	public static final int MAX_BOTS = 256;

	public static final CustomPacketPayload.Type<BotListPayload> TYPE = new CustomPacketPayload.Type<>(AiPlayersMod.id("list"));
	public static final StreamCodec<FriendlyByteBuf, BotListPayload> CODEC = CustomPacketPayload.codec(BotListPayload::write, BotListPayload::read);

	private static BotListPayload read(FriendlyByteBuf buf) {
		int count = buf.readVarInt();

		if (count < 0 || count > MAX_BOTS) {
			throw new IllegalArgumentException("Invalid bot count: " + count);
		}

		List<BotInfo> bots = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			bots.add(new BotInfo(buf));
		}

		return new BotListPayload(List.copyOf(bots), buf.readVarInt(), buf.readBoolean());
	}

	public void write(FriendlyByteBuf buf) {
		buf.writeVarInt(this.bots.size());

		for (BotInfo bot : this.bots) {
			bot.write(buf);
		}

		buf.writeVarInt(this.maxBots);
		buf.writeBoolean(this.canSpawn);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
