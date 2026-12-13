package dev.aiplayers.bot;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import dev.aiplayers.AiPlayersMod;
import dev.aiplayers.ai.Brain;

import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.Vec3;

/**
 * A server-side player without a client: it joins the server through a fake connection, ticks like any other
 * player and is driven by its {@link Brain} and {@link ActionPack}.
 *
 * <p>The fake connection technique is adapted from Carpet's {@code EntityPlayerMPFake} (MIT, see NOTICE.md).
 */
public class BotPlayer extends ServerPlayer {
	private final ActionPack botActions = new ActionPack(this);
	private final Brain botBrain = new Brain(this);

	/** Run by {@code PlayerListMixin} right before the player is placed into the world. */
	public Runnable fixStartingPosition = () -> { };

	private UUID botOwnerId;
	private BotMode botMode = BotMode.FOLLOW;
	private boolean brainDisabled;

	private BotPlayer(MinecraftServer server, ServerLevel level, GameProfile profile, ClientInformation clientInformation) {
		super(server, level, profile, clientInformation);
	}

	/**
	 * Creates a bot and places it into the world. Must be called on the server thread.
	 */
	public static BotPlayer create(MinecraftServer server, ServerLevel level, GameProfile profile, UUID ownerId, Vec3 pos, float yaw, float pitch) {
		BotPlayer bot = new BotPlayer(server, level, profile, ClientInformation.createDefault());
		bot.botOwnerId = ownerId;
		bot.fixStartingPosition = () -> bot.snapTo(pos.x, pos.y, pos.z, yaw, pitch);

		server.getPlayerList().placeNewPlayer(new BotConnection(PacketFlow.SERVERBOUND), bot, new CommonListenerCookie(profile, 0, bot.clientInformation(), false));
		loadPlayerData(bot);
		bot.stopRiding(); // otherwise the bot would be put back onto the vehicle stored in its player data
		bot.teleportTo(level, pos.x, pos.y, pos.z, Set.of(), yaw, pitch, true);
		bot.setHealth(20.0F);
		bot.unsetRemoved();
		bot.getAttribute(Attributes.STEP_HEIGHT).setBaseValue(0.6F);
		bot.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
		server.getPlayerList().broadcastAll(new ClientboundRotateHeadPacket(bot, (byte) (bot.yHeadRot * 256 / 360)), level.dimension());
		server.getPlayerList().broadcastAll(ClientboundEntityPositionSyncPacket.of(bot), level.dimension());
		bot.entityData.set(DATA_PLAYER_MODE_CUSTOMISATION, (byte) 0x7f); // show all skin layers
		bot.getAbilities().flying = false;
		return bot;
	}

	private static void loadPlayerData(BotPlayer player) {
		try (ProblemReporter.ScopedCollector collector = new ProblemReporter.ScopedCollector(player.problemPath(), AiPlayersMod.LOGGER)) {
			Optional<ValueInput> data = player.level().getServer().getPlayerList().loadPlayerData(player.nameAndId())
					.map(tag -> TagValueInput.create(collector, player.registryAccess(), tag));
			data.ifPresent(input -> {
				player.load(input);
				player.loadAndSpawnEnderPearls(input);
				player.loadAndSpawnParentVehicle(input);
			});
		}
	}

	// ---------------------------------------------------------------- accessors

	public ActionPack actionPack() {
		return this.botActions;
	}

	public Brain botBrain() {
		return this.botBrain;
	}

	public UUID botOwnerId() {
		return this.botOwnerId;
	}

	public BotMode botMode() {
		return this.botMode;
	}

	public String botName() {
		return this.getGameProfile().name();
	}

	/** The online owner of this bot, or null if the owner is not online. */
	public ServerPlayer botOwner() {
		if (this.botOwnerId == null) {
			return null;
		}

		return this.level().getServer().getPlayerList().getPlayer(this.botOwnerId);
	}

	public boolean isOwnedBy(UUID uuid) {
		return this.botOwnerId != null && this.botOwnerId.equals(uuid);
	}

	public void notifyOwner(Component message) {
		ServerPlayer owner = this.botOwner();

		if (owner != null) {
			owner.sendSystemMessage(message);
		}
	}

	public void setBotMode(BotMode newMode) {
		if (newMode == this.botMode) {
			return;
		}

		BotMode previous = this.botMode;
		this.botMode = newMode;
		this.brainDisabled = false;

		if (previous == BotMode.MANUAL || newMode == BotMode.MANUAL) {
			this.botActions.stopAll();
		}

		this.botBrain.onModeChanged(newMode);
	}

	/** Moves the bot to a position, possibly in another dimension. */
	public void moveNear(ServerLevel level, Vec3 pos) {
		this.stopRiding();
		this.teleportTo(level, pos.x, pos.y, pos.z, Set.of(), this.getYRot(), this.getXRot(), true);
		this.botBrain.onTeleported();
	}

	// ---------------------------------------------------------------- lifecycle

	@Override
	public void tick() {
		if (this.level().getServer().getTickCount() % 10 == 0) {
			this.connection.resetPosition();
			this.level().getChunkSource().move(this);
		}

		if (this.isAlive()) {
			if (!this.brainDisabled) {
				try {
					this.botBrain.tick();
				} catch (RuntimeException e) {
					// A bug in the AI must never take the whole server down.
					this.brainDisabled = true;
					this.botActions.stopAll();
					AiPlayersMod.LOGGER.error("The AI of bot {} failed and has been disabled", this.botName(), e);
					this.notifyOwner(Component.literal(this.botName() + ": AI failed and was disabled (see server log). Change its mode or respawn it."));
				}
			}

			this.botActions.onUpdate();
		}

		super.tick();
		this.doTick();
	}

	@Override
	public void onEquipItem(EquipmentSlot slot, ItemStack previous, ItemStack stack) {
		if (!this.isUsingItem()) {
			super.onEquipItem(slot, previous, stack);
		}
	}

	@Override
	public void kill(ServerLevel level) {
		this.kill(Component.literal("Killed"));
	}

	/** Removes the bot from the server with the given reason. */
	public void kill(Component reason) {
		this.shakeOff();

		if (reason.getContents() instanceof TranslatableContents text && text.getKey().equals("multiplayer.disconnect.duplicate_login")) {
			this.connection.onDisconnect(new DisconnectionDetails(reason));
		} else {
			MinecraftServer server = this.level().getServer();
			server.schedule(new TickTask(server.getTickCount(), () -> this.connection.onDisconnect(new DisconnectionDetails(reason))));
		}
	}

	private void shakeOff() {
		if (this.getVehicle() instanceof Player) {
			this.stopRiding();
		}

		for (Entity passenger : this.getIndirectPassengers()) {
			if (passenger instanceof Player) {
				passenger.stopRiding();
			}
		}
	}

	@Override
	public void die(DamageSource cause) {
		this.shakeOff();
		super.die(cause);
		this.setHealth(20);
		this.foodData = new FoodData();
		Component deathMessage = this.getCombatTracker().getDeathMessage();
		this.notifyOwner(Component.literal(this.botName() + " died: ").append(deathMessage));
		this.kill(deathMessage);
	}

	@Override
	public String getIpAddress() {
		return "127.0.0.1";
	}

	@Override
	public boolean allowsListing() {
		return false;
	}

	@Override
	public ServerPlayer teleport(TeleportTransition transition) {
		ServerPlayer result = super.teleport(transition);

		if (this.wonGame) {
			// Leaving the End through the exit portal would require a respawn, which bots do not support.
			this.kill(Component.literal("Left the End"));
			return result;
		}

		// There is no client that could acknowledge the dimension change, so complete it here.
		if (this.connection.player.isChangingDimension()) {
			this.connection.player.hasChangedDimension();
		}

		return this.connection.player;
	}
}
