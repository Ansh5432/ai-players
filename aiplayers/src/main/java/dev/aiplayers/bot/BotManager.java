package dev.aiplayers.bot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import com.mojang.authlib.GameProfile;

import dev.aiplayers.AiPlayersConfig;
import dev.aiplayers.ai.PathFinder;
import dev.aiplayers.net.BotInfo;

import net.minecraft.SharedConstants;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

/**
 * Server-side API for creating, finding, controlling and removing bots. Every operation that is triggered by a
 * player checks permissions here, so commands and network handlers cannot forget to.
 *
 * <p>There is deliberately no registry of bots: a bot is a player, so the player list is the source of truth.
 * All methods must be called on the server thread.
 */
public final class BotManager {
	private static final Pattern NAME_PATTERN = Pattern.compile("[A-Za-z0-9_]+");
	private static final int AUTO_NAME_ATTEMPTS = 99;

	/** Result of a player-triggered operation, with a message for the player. */
	public record Outcome(boolean success, Component message) {
		public static Outcome ok(String text) {
			return new Outcome(true, Component.literal(text));
		}

		public static Outcome fail(String text) {
			return new Outcome(false, Component.literal(text));
		}
	}

	private BotManager() {
	}

	public static void registerEvents() {
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			ServerPlayer player = handler.getPlayer();

			if (player instanceof BotPlayer || !AiPlayersConfig.get().removeBotsWhenOwnerLeaves) {
				return;
			}

			for (BotPlayer bot : botsOf(server, player.getUUID())) {
				bot.kill(Component.literal("Owner left the game"));
			}
		});
	}

	// ---------------------------------------------------------------- lookup

	public static List<BotPlayer> allBots(MinecraftServer server) {
		List<BotPlayer> bots = new ArrayList<>();

		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player instanceof BotPlayer bot) {
				bots.add(bot);
			}
		}

		return bots;
	}

	public static List<BotPlayer> botsOf(MinecraftServer server, UUID ownerId) {
		List<BotPlayer> bots = new ArrayList<>();

		for (BotPlayer bot : allBots(server)) {
			if (bot.isOwnedBy(ownerId)) {
				bots.add(bot);
			}
		}

		return bots;
	}

	/** The bots a player may control: their own, or all of them for operators. */
	public static List<BotPlayer> controllableBy(ServerPlayer player) {
		MinecraftServer server = player.level().getServer();
		return isOperator(player) ? allBots(server) : botsOf(server, player.getUUID());
	}

	public static BotPlayer find(MinecraftServer server, UUID botId) {
		for (BotPlayer bot : allBots(server)) {
			if (bot.getUUID().equals(botId)) {
				return bot;
			}
		}

		return null;
	}

	/** Finds a bot the player controls by its name, ignoring case. */
	public static BotPlayer findByName(ServerPlayer player, String name) {
		for (BotPlayer bot : controllableBy(player)) {
			if (bot.botName().equalsIgnoreCase(name)) {
				return bot;
			}
		}

		return null;
	}

	public static BotInfo info(BotPlayer bot) {
		BlockPos pos = bot.blockPosition();
		return new BotInfo(bot.getUUID(), bot.botName(), bot.botMode(), bot.getHealth(), bot.getFoodData().getFoodLevel(), pos.getX(), pos.getY(), pos.getZ(), bot.actionPack().inputFlags());
	}

	// ---------------------------------------------------------------- permissions

	public static boolean isOperator(ServerPlayer player) {
		return Commands.LEVEL_GAMEMASTERS.check(player.permissions());
	}

	public static boolean canSpawn(ServerPlayer player) {
		MinecraftServer server = player.level().getServer();

		if (!server.isDedicatedServer() || !AiPlayersConfig.get().requireOpOnDedicatedServer) {
			return true;
		}

		return isOperator(player);
	}

	public static boolean canControl(ServerPlayer player, BotPlayer bot) {
		return bot.isOwnedBy(player.getUUID()) || isOperator(player);
	}

	// ---------------------------------------------------------------- operations

	public static Outcome spawn(ServerPlayer owner, String requestedName) {
		MinecraftServer server = owner.level().getServer();
		AiPlayersConfig config = AiPlayersConfig.get();

		if (!canSpawn(owner)) {
			return Outcome.fail("You are not allowed to spawn bots.");
		}

		if (botsOf(server, owner.getUUID()).size() >= config.maxBotsPerOwner) {
			return Outcome.fail("You already own the maximum of " + config.maxBotsPerOwner + " bots.");
		}

		String name = requestedName == null ? "" : requestedName.trim();

		if (name.isEmpty()) {
			name = nextFreeName(server, config.namePrefix);

			if (name == null) {
				return Outcome.fail("Could not find a free bot name.");
			}
		} else if (!name.startsWith(config.namePrefix)) {
			name = config.namePrefix + name;
		}

		if (name.length() > SharedConstants.MAX_PLAYER_NAME_LENGTH || !NAME_PATTERN.matcher(name).matches()) {
			return Outcome.fail("Invalid bot name '" + name + "': use at most " + SharedConstants.MAX_PLAYER_NAME_LENGTH + " letters, digits or underscores (including the prefix '" + config.namePrefix + "').");
		}

		if (!isNameFree(server, name)) {
			return Outcome.fail("A player named " + name + " is already online.");
		}

		GameProfile profile = new GameProfile(UUIDUtil.createOfflinePlayerUUID(name), name);
		ServerLevel level = owner.level();
		BotPlayer bot = BotPlayer.create(server, level, profile, owner.getUUID(), owner.position(), owner.getYRot(), owner.getXRot());
		return Outcome.ok("Spawned " + bot.botName() + ".");
	}

	private static String nextFreeName(MinecraftServer server, String prefix) {
		for (int i = 1; i <= AUTO_NAME_ATTEMPTS; i++) {
			String candidate = prefix + i;

			if (isNameFree(server, candidate)) {
				return candidate;
			}
		}

		return null;
	}

	private static boolean isNameFree(MinecraftServer server, String name) {
		return server.getPlayerList().getPlayerByName(name) == null;
	}

	public static Outcome despawn(ServerPlayer requester, BotPlayer bot) {
		if (!canControl(requester, bot)) {
			return Outcome.fail("You do not control " + bot.botName() + ".");
		}

		bot.kill(Component.literal("Removed by " + requester.getGameProfile().name()));
		return Outcome.ok("Removed " + bot.botName() + ".");
	}

	public static Outcome setMode(ServerPlayer requester, BotPlayer bot, BotMode mode) {
		if (!canControl(requester, bot)) {
			return Outcome.fail("You do not control " + bot.botName() + ".");
		}

		if (!mode.isUserSelectable()) {
			return Outcome.fail("Mode " + mode.commandName() + " cannot be selected directly.");
		}

		bot.setBotMode(mode);
		return Outcome.ok(bot.botName() + " is now in " + mode.commandName() + " mode.");
	}

	public static Outcome bring(ServerPlayer requester, BotPlayer bot) {
		if (!canControl(requester, bot)) {
			return Outcome.fail("You do not control " + bot.botName() + ".");
		}

		bot.moveNear(requester.level(), requester.position());
		return Outcome.ok("Brought " + bot.botName() + " to you.");
	}

	public static Outcome gotoCrosshair(ServerPlayer requester, BotPlayer bot) {
		if (!canControl(requester, bot)) {
			return Outcome.fail("You do not control " + bot.botName() + ".");
		}

		if (bot.level() != requester.level()) {
			return Outcome.fail(bot.botName() + " is in another dimension.");
		}

		BlockHitResult hit = BotTracer.rayTraceBlocks(requester, 1.0F, 128.0D, false);

		if (hit.getType() != HitResult.Type.BLOCK) {
			return Outcome.fail("No block in range at your crosshair.");
		}

		BlockPos destination = hit.getBlockPos().relative(hit.getDirection());
		BlockPos standable = PathFinder.findStandable(bot.level(), destination);
		bot.setBotMode(BotMode.GOTO);
		bot.botBrain().setGotoTarget(standable != null ? standable : destination);
		return Outcome.ok(bot.botName() + " is on its way.");
	}

	public static String describe(BotPlayer bot) {
		BlockPos pos = bot.blockPosition();
		return bot.botName() + " [" + bot.botMode().name().toLowerCase(Locale.ROOT) + "] at " + pos.getX() + " " + pos.getY() + " " + pos.getZ();
	}
}
