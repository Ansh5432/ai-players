package dev.aiplayers.mixin;

import io.netty.channel.Channel;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.network.Connection;

/** Gives {@code BotConnection} write access to the netty channel of a {@link Connection}. */
@Mixin(Connection.class)
public interface ConnectionAccessor {
	@Accessor("channel")
	void aiplayers$setChannel(Channel channel);
}
