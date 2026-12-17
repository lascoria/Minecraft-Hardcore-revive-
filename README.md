# ReviveTotem

A hardcore revive plugin for **Paper 26.x** . When a player dies they are put in spectator mode, and another player can bring them back with a craftable **Totem of Revival**.

## How it works

1. A player dies and is put in **spectator** mode. This is saved, so it survives relogging and server restarts.
2. Another player crafts the **Totem of Revival** (enchanted-glint Totem of Undying).
3. **Right-click** the totem to open a GUI listing the dead players who are online.
4. Click the head of the player you want to revive.
5. **Drop the totem into water.** The totem is consumed, and the player is revived at that spot in **survival** mode, struck by lightning.

If you picked the wrong player, right-click the totem again and choose someone else before dropping it.

## Crafting recipe (default)

```
D G D     D = Diamond Block
N T N     G = Gold Block
D G D     N = Netherite Ingot, T = Totem of Undying
```

The recipe is fully configurable in `plugins/ReviveTotem/config.yml`.

## Commands and permissions

| Command | Description | Permission |
|---|---|---|
| `/revivetotem give [player]` | Give a Totem of Revival | `revivetotem.give` (op by default) |
| `/revivetotem recipe` | Show the recipe the server is using | none |

## Configuration

`plugins/ReviveTotem/config.yml`:

```yaml
recipe:
  shape:
    - "DGD"
    - "NTN"
    - "DGD"
  ingredients:
    D: DIAMOND_BLOCK
    G: GOLD_BLOCK
    N: NETHERITE_INGOT
    T: TOTEM_OF_UNDYING

# true  = real lightning (can burn/damage the revived player and set fire)
# false = visual + sound only (safe)
real-lightning: false
```

- Every letter in `shape` must have an entry under `ingredients` (use Bukkit material names in capitals).
- Use a space for an empty slot.
- Restart the server after editing.

## Installation

1. Download `ReviveTotem-1.0.0.jar` (see below if you need to build it).
2. Put it in your server's `plugins` folder (on Aternos: **Files** > **plugins**).
3. Make sure the server software is **Paper** and restart.

## Building the jar

**With GitHub Actions (no Java needed):** every push to this repo runs the "Build plugin" workflow. Open the **Actions** tab, click the latest green run, and download **ReviveTotem-jar** from Artifacts.

**Locally:** requires JDK 25 and Maven.

```
mvn package
```

The jar is created at `target/ReviveTotem-1.0.0.jar`.

## Notes

- Only **online** dead players appear in the GUI.
- The Totem of Revival cannot be consumed as a normal totem when you die.
- The plugin is not affiliated with Mojang or PaperMC.
