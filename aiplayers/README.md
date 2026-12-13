# AI Players

A Fabric mod for Minecraft **26.3** that adds server-side, AI-controlled player bots and an in-game GUI to command them.

A bot is a real `ServerPlayer` without a client: it appears in the player list, has an inventory, health and hunger, takes damage, fights, and is driven by an AI on the server. The GUI lets the owner spawn bots, switch their behaviour, send them places, or drive them by hand.

> **Status:** this project has not been compiled or run by its author's tooling (the build environment had no access to Minecraft's or Fabric's Maven repositories). Imports and API calls were checked against real 26.3 sources (Carpet and Fabric API), but you should expect to fix small compile errors on the first build. See [Known limitations](#known-limitations).

## Requirements

| Component | Version |
|---|---|
| Minecraft | 26.3 |
| Java | 25 |
| Fabric Loader | 0.20.1 or newer |
| Fabric API | 0.169.0+26.3 or newer |

The mod must be installed on the **server**. Installing it on the **client** as well is needed for the GUI and key bindings; without it, everything works through commands.

## Build and run

```
./gradlew build        # jar in build/libs/ (use the one without -sources)
./gradlew runClient    # development client
./gradlew runServer    # development server
```

## Usage

### GUI

| Key (rebindable) | Action |
|---|---|
| `U` | Open the bot menu |
| `R` | Send the selected bot to the block under your crosshair |

Press `Esc` to close the menu. The game keeps running while it is open.

- **Left side:** type a name (optional) and press *Spawn*. Your bots are listed below; click one to select it.
- **Right side:** status of the selected bot (health, food, position, mode), mode buttons, and actions (*Bring to me*, *Go to crosshair*, *Look at me*, *Despawn*).
- **Manual mode:** the right side becomes a control pad: forward, back, strafe, jump, sneak, sprint, attack, use (all toggles), turn and look buttons, *Stop all* and *Back to AI*.

### Commands

| Command | Description |
|---|---|
| `/aiplayer spawn [name]` | Spawn a bot at your position |
| `/aiplayer remove <bot>` | Remove a bot |
| `/aiplayer removeall` | Remove all your bots |
| `/aiplayer mode <bot> <idle\|follow\|wander\|guard\|manual>` | Change a bot's mode |
| `/aiplayer bring <bot>` | Teleport a bot to you |
| `/aiplayer list` | List your bots |

Bot names get the configured prefix (default `bot_`). If no name is given, `bot_1`, `bot_2`, ... is used.

### Modes

| Mode | Behaviour |
|---|---|
| Idle | Stands still. |
| Follow | Follows the owner, sprints when far behind, teleports to the owner when too far away or in another dimension. Default after spawning. |
| Wander | Walks to random places within a radius around where the mode was set. |
| Guard | Holds the position where the mode was set and returns to it after fights. |
| Go to | Walks to one target block (set with *Go to crosshair* or `R`), then switches to Idle. |
| Manual | AI off. The bot does only what the GUI sends. |

In every mode except Manual and Go to, a bot attacks hostile mobs within 8 blocks (Guard: within the guard radius), picks the best sword/spear/axe from its hotbar, and eats food from its hotbar when hungry. In Go to mode it only fights mobs within 3 blocks. It never attacks wardens, wither or ender dragon.

## Permissions

- **Spawning:** on a dedicated server, operators only (`requireOpOnDedicatedServer`). On an integrated server (singleplayer or LAN) everyone may spawn bots.
- **Controlling:** the owner, or any operator.
- A player may own at most `maxBotsPerOwner` bots.
- Bots are removed when their owner disconnects (`removeBotsWhenOwnerLeaves`).
- A bot that dies is removed and its death message is sent to the owner. Its inventory follows normal death rules (items drop unless `keepInventory` is on); it is stored in the bot's player data and restored when a bot with the same name is spawned again.

## Configuration

`config/aiplayers.json` is created on first start. Invalid values are clamped and the corrected file is written back.

| Option | Default | Meaning |
|---|---|---|
| `maxBotsPerOwner` | 5 | Bots per player (1 to 32) |
| `namePrefix` | `bot_` | Prefix for every bot name (up to 8 letters, digits, `_`) |
| `requireOpOnDedicatedServer` | true | Only operators may spawn on a dedicated server |
| `removeBotsWhenOwnerLeaves` | true | Remove bots when the owner disconnects |
| `autoEat` | true | Eat hotbar food when food level is 14 or lower |
| `followStopDistance` | 3.0 | Distance at which a following bot stops |
| `followTeleportDistance` | 48.0 | Distance at which a following bot teleports |
| `wanderRadius` | 12 | Wander area radius in blocks |
| `guardRadius` | 12 | Guard area radius in blocks |
| `maxPathSearchNodes` | 1500 | Node limit per path search |
| `pathSearchesPerTick` | 1 | Path searches started per server tick, across all bots |

## How it works

- **Fake players:** `BotPlayer` extends `ServerPlayer` and joins through `PlayerList.placeNewPlayer` with a `BotConnection` (a `Connection` backed by a netty `EmbeddedChannel` that drops all packets) and a `BotPacketListener`. Bots use offline-mode UUIDs derived from their name. This is the technique used by Carpet; see [NOTICE.md](NOTICE.md).
- **Mixins:** `ConnectionAccessor` (set the channel), `PlayerListMixin` (spawn position and packet listener), `EntityMixin` and `ServerPlayerMixin` (server-authoritative movement), `PlayerMixin` (knockback on bots). Wrapping uses MixinExtras `@WrapOperation`/`@ModifyExpressionValue` where Carpet uses `@Redirect`, to reduce conflicts when both mods are installed. This combination has not been tested.
- **AI:** `Brain` runs once per tick per bot. Navigation uses an A* search on integer cells (`PathFinder`): eight-direction walking without corner cutting, one-block step-ups, drops up to three blocks, avoidance of fluids, fire, powder snow and magma, no access to unloaded chunks. Searches are capped by node count and by a global per-tick budget (`PathBudget`). `PathFollower` steers the bot along the result and detects when it is stuck or pushed off course.
- **Input:** both the AI and the GUI write to `ActionPack`, which is the only place that sets movement, jumping, sneaking, sprinting, attacking and item use on the player.
- **Network:** `BotCommandPayload` (client to server) and `BotListPayload` (server to client). Every request is validated on the server (existence, ownership, bounds, manual-mode-only operations).
- **Safety:** an exception in a bot's AI disables that bot's AI and notifies the owner instead of crashing the server.

## Known limitations

- Not compiled or tested in-game by the author (see the note at the top). A few members could not be verified against reference sources:
  - `Screen.isPauseScreen()` is declared without `@Override`; if it was renamed, the menu would pause the game in singleplayer.
  - `Items`/registry names in the food exclusion list are compared by string, so they cannot fail to compile but could miss renamed items.
- The pathfinder does not handle doors, ladders, vines, swimming routes, or placing and breaking blocks. Cobwebs, sweet berry bushes and cacti are not avoided.
- Bots do not use ranged weapons or shields, do not avoid or handle creepers specially, and do not flee at low health.
- Bots only eat and fight with items in their hotbar.
- A bot that leaves the End through the exit portal is removed instead of respawned.
- There is no language-model integration; the AI is rule-based.
- Compatibility with Carpet's own fake players is untested.

## License

MIT. See [LICENSE](LICENSE). Contains code adapted from Carpet (MIT), see [NOTICE.md](NOTICE.md).
