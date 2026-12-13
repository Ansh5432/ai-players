package dev.aiplayers.ai;

import java.util.Set;

import dev.aiplayers.bot.BotPlayer;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** Hotbar based item decisions of a bot: what to eat and what to fight with. */
public final class BotItems {
	/** Food that is harmful or too valuable to be eaten automatically (registry paths). */
	private static final Set<String> NOT_AUTO_EATEN = Set.of(
			"rotten_flesh",
			"spider_eye",
			"poisonous_potato",
			"pufferfish",
			"chorus_fruit",
			"suspicious_stew",
			"golden_apple",
			"enchanted_golden_apple"
	);

	private static final int HOTBAR_SIZE = 9;
	private static final int EAT_BELOW_FOOD_LEVEL = 14;

	private BotItems() {
	}

	private static boolean isAutoEdible(ItemStack stack) {
		if (stack.isEmpty() || !stack.has(DataComponents.FOOD)) {
			return false;
		}

		return !NOT_AUTO_EATEN.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath());
	}

	/**
	 * Starts eating if the bot is hungry and has food in its hotbar.
	 *
	 * @return true if the bot started to eat
	 */
	public static boolean startEating(BotPlayer bot) {
		if (bot.isUsingItem() || bot.getFoodData().getFoodLevel() > EAT_BELOW_FOOD_LEVEL) {
			return false;
		}

		Inventory inventory = bot.getInventory();

		for (int slot = 0; slot < HOTBAR_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);

			if (isAutoEdible(stack)) {
				inventory.setSelectedSlot(slot);
				bot.actionPack().resetAttackCooldown();
				InteractionResult result = bot.gameMode.useItem(bot, bot.level(), stack, InteractionHand.MAIN_HAND);
				return result.consumesAction();
			}
		}

		return false;
	}

	private static int weaponScore(ItemStack stack) {
		if (stack.is(ItemTags.SWORDS)) {
			return 30;
		}

		if (stack.is(ItemTags.SPEARS)) {
			return 25;
		}

		if (stack.is(ItemTags.AXES)) {
			return 20;
		}

		return 0;
	}

	/** Switches to the best melee weapon in the hotbar. Returns true if the selected slot changed. */
	public static boolean selectBestWeapon(BotPlayer bot) {
		Inventory inventory = bot.getInventory();
		int current = inventory.getSelectedSlot();
		int bestSlot = current;
		int bestScore = weaponScore(inventory.getItem(current));

		for (int slot = 0; slot < HOTBAR_SIZE; slot++) {
			int score = weaponScore(inventory.getItem(slot));

			if (score > bestScore) {
				bestScore = score;
				bestSlot = slot;
			}
		}

		if (bestSlot == current) {
			return false;
		}

		inventory.setSelectedSlot(bestSlot);
		bot.actionPack().resetAttackCooldown();
		return true;
	}
}
