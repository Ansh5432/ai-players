package dev.aiplayers.bot;

import java.util.Set;

import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;

/**
 * Packet listener of a bot. It ignores every disconnect request except the ones that are meant to remove the bot,
 * otherwise vanilla code paths such as shutting down the server would try to kick a connection that does not exist.
 *
 * <p>Adapted from Carpet's {@code NetHandlerPlayServerFake} (MIT, see NOTICE.md).
 */
public class BotPacketListener extends ServerGamePacketListenerImpl {
	public BotPacketListener(MinecraftServer server, Connection connection, ServerPlayer player, CommonListenerCookie cookie) {
		super(server, connection, player, cookie);
	}

	@Override
	public void disconnect(Component message) {
		if (message.getContents() instanceof TranslatableContents text
				&& (text.getKey().equals("multiplayer.disconnect.idling") || text.getKey().equals("multiplayer.disconnect.duplicate_login"))) {
			((BotPlayer) this.player).kill(message);
		}
	}

	@Override
	public void teleport(PositionMoveRotation position, Set<Relative> relatives) {
		super.teleport(position, relatives);

		if (this.player.level().getPlayerByUUID(this.player.getUUID()) != null) {
			this.resetPosition();
			this.player.level().getChunkSource().move(this.player);
		}
	}
}
