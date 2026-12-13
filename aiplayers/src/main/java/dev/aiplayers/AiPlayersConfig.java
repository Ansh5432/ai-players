package dev.aiplayers;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Server configuration, stored as {@code config/aiplayers.json}. Values are validated and clamped on load, and the
 * sanitized result is written back so that missing options appear in the file.
 */
public final class AiPlayersConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Pattern PREFIX_PATTERN = Pattern.compile("[A-Za-z0-9_]{0,8}");
	private static AiPlayersConfig instance = new AiPlayersConfig();

	/** Maximum number of bots a single player may own at the same time. */
	public int maxBotsPerOwner = 5;
	/** Prefix prepended to every bot name. Letters, digits and underscore only, at most 8 characters. */
	public String namePrefix = "bot_";
	/** On a dedicated server only operators may spawn bots. Integrated servers (singleplayer, LAN) are not affected. */
	public boolean requireOpOnDedicatedServer = true;
	/** Remove a player's bots when that player disconnects. */
	public boolean removeBotsWhenOwnerLeaves = true;
	/** Let bots eat food from their hotbar when hungry. */
	public boolean autoEat = true;
	/** Distance in blocks at which a following bot stops approaching its owner. */
	public double followStopDistance = 3.0D;
	/** Distance in blocks (or any dimension change) at which a following bot teleports to its owner. */
	public double followTeleportDistance = 48.0D;
	/** Radius in blocks of the area a wandering bot roams in. */
	public int wanderRadius = 12;
	/** Radius in blocks of the area a guarding bot defends. */
	public int guardRadius = 12;
	/** Upper bound of nodes a single path search may expand. */
	public int maxPathSearchNodes = 1500;
	/** Upper bound of path searches that are started per server tick, across all bots. */
	public int pathSearchesPerTick = 1;

	private AiPlayersConfig() {
	}

	public static AiPlayersConfig get() {
		return instance;
	}

	public static void load() {
		Path path = FabricLoader.getInstance().getConfigDir().resolve("aiplayers.json");
		AiPlayersConfig loaded = null;

		if (Files.isRegularFile(path)) {
			try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				loaded = GSON.fromJson(reader, AiPlayersConfig.class);
			} catch (IOException | JsonParseException e) {
				AiPlayersMod.LOGGER.error("Could not read {}, using defaults", path, e);
			}
		}

		if (loaded == null) {
			loaded = new AiPlayersConfig();
		}

		loaded.sanitize();
		instance = loaded;

		try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
			GSON.toJson(loaded, writer);
		} catch (IOException e) {
			AiPlayersMod.LOGGER.error("Could not write {}", path, e);
		}
	}

	private void sanitize() {
		this.maxBotsPerOwner = clamp(this.maxBotsPerOwner, 1, 32);

		if (this.namePrefix == null || !PREFIX_PATTERN.matcher(this.namePrefix).matches()) {
			this.namePrefix = "bot_";
		}

		this.followStopDistance = clamp(this.followStopDistance, 1.5D, 16.0D);
		this.followTeleportDistance = clamp(this.followTeleportDistance, Math.max(16.0D, this.followStopDistance + 4.0D), 256.0D);
		this.wanderRadius = clamp(this.wanderRadius, 2, 64);
		this.guardRadius = clamp(this.guardRadius, 2, 64);
		this.maxPathSearchNodes = clamp(this.maxPathSearchNodes, 200, 10000);
		this.pathSearchesPerTick = clamp(this.pathSearchesPerTick, 1, 8);
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private static double clamp(double value, double min, double max) {
		if (Double.isNaN(value)) {
			return min;
		}

		return Math.max(min, Math.min(max, value));
	}
}
