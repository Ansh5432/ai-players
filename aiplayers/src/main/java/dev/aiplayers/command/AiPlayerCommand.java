package dev.aiplayers.command;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

import java.util.ArrayList;
import java.util.List;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import dev.aiplayers.bot.BotManager;
import dev.aiplayers.bot.BotMode;
import dev.aiplayers.bot.BotPlayer;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;

/**
 * {@code /aiplayer} commands. Available to everyone; each sub-command checks permissions itself so that bot owners
 * can control their own bots without being operators.
 */
public final class AiPlayerCommand {
	private static final SuggestionProvider<CommandSourceStack> BOT_NAMES = (context, builder) -> {
		List<String> names = new ArrayList<>();
		ServerPlayer player = context.getSource().getPlayer();

		if (player != null) {
			for (BotPlayer bot : BotManager.controllableBy(player)) {
				names.add(bot.botName());
			}
		}

		return SharedSuggestionProvider.suggest(names, builder);
	};

	private static final SuggestionProvider<CommandSourceStack> MODE_NAMES = (context, builder) -> {
		List<String> names = new ArrayList<>();

		for (BotMode mode : BotMode.values()) {
			if (mode.isUserSelectable()) {
				names.add(mode.commandName());
			}
		}

		return SharedSuggestionProvider.suggest(names, builder);
	};

	private AiPlayerCommand() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> dispatcher.register(build()));
	}

	private static LiteralArgumentBuilder<CommandSourceStack> build() {
		return literal("aiplayer")
				.then(literal("spawn")
						.executes(context -> spawn(context, ""))
						.then(argument("name", StringArgumentType.word())
								.executes(context -> spawn(context, StringArgumentType.getString(context, "name")))))
				.then(literal("remove")
						.then(argument("bot", StringArgumentType.word()).suggests(BOT_NAMES)
								.executes(AiPlayerCommand::remove)))
				.then(literal("removeall")
						.executes(AiPlayerCommand::removeAll))
				.then(literal("mode")
						.then(argument("bot", StringArgumentType.word()).suggests(BOT_NAMES)
								.then(argument("mode", StringArgumentType.word()).suggests(MODE_NAMES)
										.executes(AiPlayerCommand::mode))))
				.then(literal("bring")
						.then(argument("bot", StringArgumentType.word()).suggests(BOT_NAMES)
								.executes(AiPlayerCommand::bring)))
				.then(literal("list")
						.executes(AiPlayerCommand::list));
	}

	// ---------------------------------------------------------------- helpers

	private static ServerPlayer requirePlayer(CommandContext<CommandSourceStack> context) {
		ServerPlayer player = context.getSource().getPlayer();

		if (player == null) {
			context.getSource().sendFailure(Component.literal("This command can only be used by a player."));
		}

		return player;
	}

	private static BotPlayer requireBot(CommandContext<CommandSourceStack> context, ServerPlayer player) {
		String name = StringArgumentType.getString(context, "bot");
		BotPlayer bot = BotManager.findByName(player, name);

		if (bot == null) {
			context.getSource().sendFailure(Component.literal("You do not control a bot named " + name + "."));
		}

		return bot;
	}

	private static int report(CommandContext<CommandSourceStack> context, BotManager.Outcome outcome) {
		if (outcome.success()) {
			context.getSource().sendSuccess(outcome::message, false);
			return 1;
		}

		context.getSource().sendFailure(outcome.message());
		return 0;
	}

	// ---------------------------------------------------------------- sub-commands

	private static int spawn(CommandContext<CommandSourceStack> context, String name) {
		ServerPlayer player = requirePlayer(context);
		return player == null ? 0 : report(context, BotManager.spawn(player, name));
	}

	private static int remove(CommandContext<CommandSourceStack> context) {
		ServerPlayer player = requirePlayer(context);

		if (player == null) {
			return 0;
		}

		BotPlayer bot = requireBot(context, player);
		return bot == null ? 0 : report(context, BotManager.despawn(player, bot));
	}

	private static int removeAll(CommandContext<CommandSourceStack> context) {
		ServerPlayer player = requirePlayer(context);

		if (player == null) {
			return 0;
		}

		List<BotPlayer> bots = BotManager.controllableBy(player);

		if (bots.isEmpty()) {
			context.getSource().sendFailure(Component.literal("You have no bots."));
			return 0;
		}

		for (BotPlayer bot : bots) {
			BotManager.despawn(player, bot);
		}

		int count = bots.size();
		context.getSource().sendSuccess(() -> Component.literal("Removed " + count + " bot(s)."), false);
		return count;
	}

	private static int mode(CommandContext<CommandSourceStack> context) {
		ServerPlayer player = requirePlayer(context);

		if (player == null) {
			return 0;
		}

		BotPlayer bot = requireBot(context, player);

		if (bot == null) {
			return 0;
		}

		String modeName = StringArgumentType.getString(context, "mode");

		for (BotMode mode : BotMode.values()) {
			if (mode.commandName().equalsIgnoreCase(modeName)) {
				return report(context, BotManager.setMode(player, bot, mode));
			}
		}

		context.getSource().sendFailure(Component.literal("Unknown mode '" + modeName + "'. Use idle, follow, wander, guard or manual."));
		return 0;
	}

	private static int bring(CommandContext<CommandSourceStack> context) {
		ServerPlayer player = requirePlayer(context);

		if (player == null) {
			return 0;
		}

		BotPlayer bot = requireBot(context, player);
		return bot == null ? 0 : report(context, BotManager.bring(player, bot));
	}

	private static int list(CommandContext<CommandSourceStack> context) {
		ServerPlayer player = requirePlayer(context);

		if (player == null) {
			return 0;
		}

		List<BotPlayer> bots = BotManager.controllableBy(player);

		if (bots.isEmpty()) {
			context.getSource().sendSuccess(() -> Component.literal("You have no bots."), false);
			return 0;
		}

		for (BotPlayer bot : bots) {
			String line = BotManager.describe(bot);
			context.getSource().sendSuccess(() -> Component.literal(line), false);
		}

		return bots.size();
	}
}
