package dev.aiplayers.bot;

import org.jspecify.annotations.Nullable;

import dev.aiplayers.mixin.ConnectionAccessor;

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;

import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;

/**
 * A connection that goes nowhere. All outgoing packets are dropped, but the connection reports itself as open so
 * that vanilla code (ender pearls, teleports) treats the bot like a connected player.
 *
 * <p>Adapted from Carpet's {@code FakeClientConnection} (MIT, see NOTICE.md).
 */
public class BotConnection extends Connection {
	public BotConnection(PacketFlow flow) {
		super(flow);
		// An embedded channel makes isOpen() return true without touching any real network stack.
		((ConnectionAccessor) this).aiplayers$setChannel(new EmbeddedChannel());
	}

	@Override
	public void setReadOnly() {
	}

	@Override
	public void send(Packet<?> packet, @Nullable ChannelFutureListener listener, boolean flush) {
	}

	@Override
	public void handleDisconnection() {
	}

	@Override
	public void setListenerForServerboundHandshake(PacketListener listener) {
	}

	@Override
	public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> protocolInfo, T listener) {
	}
}
