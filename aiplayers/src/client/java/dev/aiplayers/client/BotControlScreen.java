package dev.aiplayers.client;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import dev.aiplayers.bot.BotInput;
import dev.aiplayers.bot.BotMode;
import dev.aiplayers.net.BotCommandPayload;
import dev.aiplayers.net.BotCommandPayload.Op;
import dev.aiplayers.net.BotInfo;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Control menu for bots. Left: spawn field and list of bots. Right: status of the selected bot, mode buttons and
 * actions; in manual mode the right side shows a pad of toggles that drive the bot.
 *
 * <p>The layout is a fixed 300x190 panel, which fits the smallest GUI size Minecraft allows (320x240).
 */
public final class BotControlScreen extends Screen {
	private static final int PANEL_WIDTH = 300;
	private static final int PANEL_HEIGHT = 190;
	private static final int LEFT_WIDTH = 120;
	private static final int RIGHT_OFFSET = 132;
	private static final int RIGHT_WIDTH = 168;
	private static final int ROWS_PER_PAGE = 6;
	private static final int LIST_REQUEST_INTERVAL_TICKS = 10;
	private static final int MAX_NAME_LENGTH = 32;
	private static final float TURN_STEP_DEGREES = 15.0F;

	private static final int COLOR_TEXT = 0xFFFFFFFF;
	private static final int COLOR_MUTED = 0xFFAAAAAA;

	private EditBox nameBox;
	private String nameText = "";
	private int page;
	private int ticks;
	private int signature;
	private int left;
	private int top;

	/** Manual input state as last sent for {@link #manualBotId}; the server confirms it through the bot list. */
	private int manualFlags;
	private UUID manualBotId;

	public BotControlScreen() {
		super(Component.translatable("gui.aiplayers.title"));
	}

	// The game must keep running while the menu is open, otherwise a manually controlled bot would freeze.
	// Not annotated with @Override on purpose: if a Minecraft update renames this method, the menu still works.
	public boolean isPauseScreen() {
		return false;
	}

	// ---------------------------------------------------------------- lifecycle

	@Override
	protected void init() {
		this.left = (this.width - PANEL_WIDTH) / 2;
		this.top = Math.max(2, (this.height - PANEL_HEIGHT) / 2);

		BotInfo selected = ClientBotState.selected();
		this.syncManualState(selected);
		this.clampPage();

		if (ClientBotState.serverHasMod()) {
			this.buildLeftColumn(selected);
			this.buildRightColumn(selected);
		}

		this.signature = this.computeSignature();
	}

	/** Called once per client tick while this screen is open. */
	public void clientTick() {
		if (this.ticks++ % LIST_REQUEST_INTERVAL_TICKS == 0) {
			ClientBotState.send(BotCommandPayload.of(Op.LIST));
		}

		if (this.computeSignature() != this.signature) {
			this.rebuildWidgets();
		}
	}

	/** Hash of everything that decides which widgets exist and how they look. */
	private int computeSignature() {
		int hash = Objects.hash(ClientBotState.selectedId(), this.page, this.manualFlags, ClientBotState.canSpawn(), ClientBotState.maxBots(), ClientBotState.serverHasMod());

		for (BotInfo bot : ClientBotState.bots()) {
			hash = 31 * hash + Objects.hash(bot.id(), bot.name(), bot.mode());
		}

		return hash;
	}

	private void clampPage() {
		int pages = Math.max(1, (ClientBotState.bots().size() + ROWS_PER_PAGE - 1) / ROWS_PER_PAGE);
		this.page = Math.max(0, Math.min(this.page, pages - 1));
	}

	private void syncManualState(BotInfo selected) {
		if (selected == null) {
			this.manualBotId = null;
			this.manualFlags = 0;
		} else if (!selected.id().equals(this.manualBotId)) {
			this.manualBotId = selected.id();
			this.manualFlags = selected.mode() == BotMode.MANUAL ? selected.inputFlags() : 0;
		} else if (selected.mode() != BotMode.MANUAL) {
			this.manualFlags = 0;
		}
	}

	// ---------------------------------------------------------------- layout

	private Button placeButton(Component label, int x, int y, int width, int height, Button.OnPress action) {
		return this.addRenderableWidget(Button.builder(label, action).pos(x, y).size(width, height).build());
	}

	private void buildLeftColumn(BotInfo selected) {
		List<BotInfo> bots = ClientBotState.bots();

		this.nameBox = new EditBox(this.font, this.left, this.top + 14, 72, 18, Component.translatable("gui.aiplayers.name_hint"));
		this.nameBox.setValue(this.nameText);
		this.nameBox.setResponder(value -> this.nameText = value);
		this.addRenderableWidget(this.nameBox);

		Button spawn = this.placeButton(Component.translatable("gui.aiplayers.spawn"), this.left + 74, this.top + 14, 46, 18, button -> this.spawn());
		spawn.active = ClientBotState.canSpawn() && bots.size() < ClientBotState.maxBots();

		int start = this.page * ROWS_PER_PAGE;

		for (int row = 0; row < ROWS_PER_PAGE && start + row < bots.size(); row++) {
			BotInfo info = bots.get(start + row);
			boolean isSelected = selected != null && selected.id().equals(info.id());
			Component label = Component.literal((isSelected ? "> " : "") + info.name());
			this.placeButton(label, this.left, this.top + 38 + row * 22, LEFT_WIDTH, 20, button -> {
				ClientBotState.select(info.id());
				this.rebuildWidgets();
			});
		}

		int pages = Math.max(1, (bots.size() + ROWS_PER_PAGE - 1) / ROWS_PER_PAGE);

		if (pages > 1) {
			int y = this.top + 38 + ROWS_PER_PAGE * 22;
			Button previous = this.placeButton(Component.translatable("gui.aiplayers.prev"), this.left, y, 28, 16, button -> {
				this.page--;
				this.rebuildWidgets();
			});
			previous.active = this.page > 0;
			Button next = this.placeButton(Component.translatable("gui.aiplayers.next"), this.left + LEFT_WIDTH - 28, y, 28, 16, button -> {
				this.page++;
				this.rebuildWidgets();
			});
			next.active = this.page < pages - 1;
		}
	}

	private void buildRightColumn(BotInfo selected) {
		if (selected == null) {
			return;
		}

		if (selected.mode() == BotMode.MANUAL) {
			this.buildManualPad(selected);
		} else {
			this.buildAiPanel(selected);
		}
	}

	private void buildAiPanel(BotInfo selected) {
		int x = this.left + RIGHT_OFFSET;
		int rowOneY = this.top + 56;
		int rowTwoY = this.top + 76;
		int width = 54;
		BotMode[] rowOne = {BotMode.IDLE, BotMode.FOLLOW, BotMode.WANDER};
		BotMode[] rowTwo = {BotMode.GUARD, BotMode.MANUAL};

		for (int i = 0; i < rowOne.length; i++) {
			this.addModeButton(rowOne[i], selected, x + i * (width + 3), rowOneY, width);
		}

		for (int i = 0; i < rowTwo.length; i++) {
			this.addModeButton(rowTwo[i], selected, x + i * (width + 3), rowTwoY, width);
		}

		UUID id = selected.id();
		this.placeButton(Component.translatable("gui.aiplayers.bring"), x, this.top + 100, RIGHT_WIDTH, 18, button -> this.send(BotCommandPayload.of(Op.BRING, id)));
		this.placeButton(Component.translatable("gui.aiplayers.goto"), x, this.top + 120, RIGHT_WIDTH, 18, button -> this.send(BotCommandPayload.of(Op.GOTO_CROSSHAIR, id)));
		this.placeButton(Component.translatable("gui.aiplayers.look_at_me"), x, this.top + 140, RIGHT_WIDTH, 18, button -> this.send(BotCommandPayload.of(Op.LOOK_AT_ME, id)));
		this.placeButton(Component.translatable("gui.aiplayers.despawn"), x, this.top + 160, RIGHT_WIDTH, 18, button -> this.send(BotCommandPayload.of(Op.DESPAWN, id)));
	}

	private void addModeButton(BotMode mode, BotInfo selected, int x, int y, int width) {
		UUID id = selected.id();
		Button button = this.placeButton(Component.translatable(mode.translationKey()), x, y, width, 18, pressed -> this.send(BotCommandPayload.ofValue(Op.SET_MODE, id, mode.ordinal())));
		button.active = selected.mode() != mode;
	}

	private void buildManualPad(BotInfo selected) {
		int x = this.left + RIGHT_OFFSET;
		int width = 54;
		int step = width + 3;
		int firstRow = this.top + 56;
		UUID id = selected.id();

		// Row 0: strafe left, forward, strafe right
		this.addToggle(0, 0, BotInput.LEFT, "gui.aiplayers.manual.left", x, firstRow, width, step);
		this.addToggle(0, 1, BotInput.FORWARD, "gui.aiplayers.manual.forward", x, firstRow, width, step);
		this.addToggle(0, 2, BotInput.RIGHT, "gui.aiplayers.manual.right", x, firstRow, width, step);
		// Row 1: jump, back, sneak
		this.addToggle(1, 0, BotInput.JUMP, "gui.aiplayers.manual.jump", x, firstRow, width, step);
		this.addToggle(1, 1, BotInput.BACKWARD, "gui.aiplayers.manual.backward", x, firstRow, width, step);
		this.addToggle(1, 2, BotInput.SNEAK, "gui.aiplayers.manual.sneak", x, firstRow, width, step);
		// Row 2: sprint, attack, use
		this.addToggle(2, 0, BotInput.SPRINT, "gui.aiplayers.manual.sprint", x, firstRow, width, step);
		this.addToggle(2, 1, BotInput.ATTACK, "gui.aiplayers.manual.attack", x, firstRow, width, step);
		this.addToggle(2, 2, BotInput.USE, "gui.aiplayers.manual.use", x, firstRow, width, step);

		// Row 3: turn left, look up, turn right
		this.placeButton(Component.translatable("gui.aiplayers.manual.turn_left"), x, firstRow + 60, width, 18, button -> this.send(BotCommandPayload.look(id, -TURN_STEP_DEGREES, 0.0F)));
		this.placeButton(Component.translatable("gui.aiplayers.manual.look_up"), x + step, firstRow + 60, width, 18, button -> this.send(BotCommandPayload.look(id, 0.0F, -TURN_STEP_DEGREES)));
		this.placeButton(Component.translatable("gui.aiplayers.manual.turn_right"), x + 2 * step, firstRow + 60, width, 18, button -> this.send(BotCommandPayload.look(id, TURN_STEP_DEGREES, 0.0F)));

		// Row 4: stop all, look down, look at me
		this.placeButton(Component.translatable("gui.aiplayers.manual.stop"), x, firstRow + 80, width, 18, button -> this.setManualFlags(id, 0));
		this.placeButton(Component.translatable("gui.aiplayers.manual.look_down"), x + step, firstRow + 80, width, 18, button -> this.send(BotCommandPayload.look(id, 0.0F, TURN_STEP_DEGREES)));
		this.placeButton(Component.translatable("gui.aiplayers.look_at_me"), x + 2 * step, firstRow + 80, width, 18, button -> this.send(BotCommandPayload.of(Op.LOOK_AT_ME, id)));

		this.placeButton(Component.translatable("gui.aiplayers.back_to_ai"), x, this.top + 156, RIGHT_WIDTH, 16, button -> this.send(BotCommandPayload.ofValue(Op.SET_MODE, id, BotMode.FOLLOW.ordinal())));
		this.placeButton(Component.translatable("gui.aiplayers.despawn"), x, this.top + 174, RIGHT_WIDTH, 16, button -> this.send(BotCommandPayload.of(Op.DESPAWN, id)));
	}

	private void addToggle(int row, int column, int bit, String translationKey, int x, int firstRow, int width, int step) {
		boolean on = BotInput.has(this.manualFlags, bit);
		Component label = on ? Component.translatable(translationKey).withStyle(ChatFormatting.GREEN) : Component.translatable(translationKey);
		UUID id = this.manualBotId;
		this.placeButton(label, x + column * step, firstRow + row * 20, width, 18, button -> this.setManualFlags(id, this.toggledFlags(bit)));
	}

	/** Toggles one input and resolves the pairs that cannot be active together. */
	private int toggledFlags(int bit) {
		int flags = BotInput.toggle(this.manualFlags, bit);

		if (BotInput.has(flags, bit)) {
			switch (bit) {
				case BotInput.FORWARD -> flags = BotInput.with(flags, BotInput.BACKWARD, false);
				case BotInput.BACKWARD -> flags = BotInput.with(flags, BotInput.FORWARD, false);
				case BotInput.LEFT -> flags = BotInput.with(flags, BotInput.RIGHT, false);
				case BotInput.RIGHT -> flags = BotInput.with(flags, BotInput.LEFT, false);
				case BotInput.SNEAK -> flags = BotInput.with(flags, BotInput.SPRINT, false);
				case BotInput.SPRINT -> flags = BotInput.with(flags, BotInput.SNEAK, false);
				default -> {
				}
			}
		}

		return flags;
	}

	// ---------------------------------------------------------------- actions

	private void send(BotCommandPayload payload) {
		ClientBotState.send(payload);
	}

	private void setManualFlags(UUID botId, int flags) {
		if (botId == null) {
			return;
		}

		this.manualFlags = flags;
		this.send(BotCommandPayload.ofValue(Op.INPUT, botId, flags));
		this.rebuildWidgets();
	}

	private void spawn() {
		String name = this.nameText.trim();

		if (name.length() > MAX_NAME_LENGTH) {
			name = name.substring(0, MAX_NAME_LENGTH);
		}

		this.send(BotCommandPayload.spawn(name));
		this.nameText = "";
		this.rebuildWidgets();
	}

	// ---------------------------------------------------------------- rendering

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		this.extractBackground(graphics, mouseX, mouseY, delta);
		super.extractRenderState(graphics, mouseX, mouseY, delta);

		int rightX = this.left + RIGHT_OFFSET;
		graphics.text(this.font, this.title.getString(), this.left, this.top + 2, COLOR_TEXT);

		if (!ClientBotState.serverHasMod()) {
			graphics.text(this.font, Component.translatable("gui.aiplayers.no_server_1").getString(), rightX, this.top + 30, COLOR_TEXT);
			graphics.text(this.font, Component.translatable("gui.aiplayers.no_server_2").getString(), rightX, this.top + 42, COLOR_TEXT);
			return;
		}

		List<BotInfo> bots = ClientBotState.bots();
		String count = Component.translatable("gui.aiplayers.bots_count", bots.size(), ClientBotState.maxBots()).getString();
		graphics.text(this.font, count, rightX, this.top + 2, COLOR_MUTED);

		if (this.nameText.isEmpty()) {
			graphics.text(this.font, Component.translatable("gui.aiplayers.name_hint").getString(), this.left + 4, this.top + 20, COLOR_MUTED);
		}

		if (bots.isEmpty()) {
			graphics.text(this.font, Component.translatable("gui.aiplayers.no_bots").getString(), this.left, this.top + 44, COLOR_MUTED);
		}

		BotInfo selected = ClientBotState.selected();

		if (selected == null) {
			graphics.text(this.font, Component.translatable("gui.aiplayers.no_selection").getString(), rightX, this.top + 30, COLOR_MUTED);
			return;
		}

		String status = Component.translatable("gui.aiplayers.status", String.format("%.1f", selected.health()), selected.food()).getString();
		String position = Component.translatable("gui.aiplayers.position", selected.x(), selected.y(), selected.z()).getString();
		String mode = Component.translatable("gui.aiplayers.mode", Component.translatable(selected.mode().translationKey()).getString()).getString();
		graphics.text(this.font, selected.name(), rightX, this.top + 16, COLOR_TEXT);
		graphics.text(this.font, status, rightX, this.top + 28, COLOR_MUTED);
		graphics.text(this.font, position, rightX, this.top + 38, COLOR_MUTED);
		graphics.text(this.font, mode, rightX, this.top + 48, COLOR_MUTED);
	}
}
