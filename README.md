# DrawCraft

Break a block or defeat a mob and its texture is taken away. Draw it yourself to get it back, and everyone sees your artwork.

For Minecraft Java **26.4 / 26.4.1**, **Fabric**, **Java 25**.

> **Status: early release.** Automated tests pass for a block and a pig challenge in singleplayer and on a
> dedicated server, and a real Fabric 26.4 server starts with the mod.
> Not yet tested: two players together, hardcore/party mode in game, other mobs, and Sound Mimic.

## Build the JAR

**With GitHub (nothing to install):** create a repository, upload the contents of this folder
(including the hidden `.github` folder; if your browser skips it, use "Add file > Create new file",
name it `.github/workflows/build.yml` and paste the contents). Open the **Actions** tab, wait for
`build` to finish, and download `drawcraft-jar`. Use `drawcraft-1.0.0.jar`, not the `-sources` one.

**On your computer:** install JDK 25, then in this folder run `./gradlew build`
(Windows: `gradlew.bat build`). The JAR appears in `build/libs/`. The first build downloads Minecraft.

If the build fails, copy the error lines into the chat where you got this and they can be fixed.

## Install (every player)

1. Install Fabric Loader 0.20.1 or newer for your Minecraft version (fabricmc.net/use).
2. Put these in your `mods` folder: Fabric API, `drawcraft-1.0.0.jar`, and optionally Sound Mimic (Fabric).
3. Launch the Fabric profile.

**Singleplayer / Open to LAN** needs nothing else.

## Dedicated server

1. Install the Fabric server launcher (fabricmc.net/use/server) with Java 25 and run it once; accept the EULA.
2. Put Fabric API, DrawCraft (and Sound Mimic) in the server's `mods` folder. Clients need the same mods.
3. Start it. The server needs the original textures to judge drawings, and server jars do not include
   them. DrawCraft downloads the official client jar from Mojang into `config/drawcraft/client.jar`.
   No internet, or you prefer not to? Set `downloadVanillaAssets=false` and copy the matching
   `versions/<version>/<version>.jar` from your own game folder to that path.
4. The log should say `DrawCraft ready in NORMAL mode`.

## How to play

- Play in **Survival** (Creative does not trigger challenges).
- Breaking a block for the first time locks its textures: they turn into a white checkerboard for you
  and you cannot place that block. Mob challenges are **off by default**; an operator can turn them on with
  `/drawcraft mobs on` (and off again, which frees any locked mob textures).
- The editor opens when no other screen is up. Press **J** to open it any time (rebind in Controls).
- Click the foreground square (bottom left) to open the **Colour Picker**: a colour field and slider, H S B and
  R G B values (click the dot to choose what the slider controls), a hex box and recent colours. Type a value,
  or nudge it with -/+, the scroll wheel or the arrow keys (Shift = 10). OK/Enter keeps it, Cancel/Esc discards.
- **Brush size** slider or `[` `]`. `B` pencil, `E` eraser, `G` fill, `X` swaps foreground and background.
  Right-drag erases, scroll zooms, arrow keys move the zoomed view, Ctrl+Z / Ctrl+Y undo and redo.
- Overlay layers (the grass fringe) are not drawn separately; your drawing of the side replaces them.
- While the editor is open with something to draw, you cannot be hurt and mobs ignore you. The world keeps running.
  Protection ends the moment you close it, and is not given if you were hurt in the last 5 seconds, are falling,
  burning or in lava.
- Grass, leaves and other tinted textures show their real colour in the editor. Draw what you see.
- Only one player is asked to draw each texture. If they leave before finishing, the next player to find it gets it.
- Press **Submit**. **Any drawing is accepted** (just not a blank canvas), and it replaces the texture for everyone.
  Want it harder? Set `validation=relaxed` or `strict` (see Configuration); then pink dots mark wrong pixels.
- **Gallery** shows everyone's drawings of textures you are no longer locked on. **Leaderboard** ranks
  textures drawn, then accuracy, then speed (timed from when you first open a challenge).

Textures are shared between blocks: drawing `dirt` also covers the underside of grass blocks. A grass
block has three textures to draw, a log two.

### Whose art is in the world?

A texture looks the same for everyone who is not locked on it: the **best** drawing so far (or the newest,
with `displayPolicy=latest`). Until you encounter it you see that drawing, or vanilla if nobody has drawn it.

## Modes

| Mode | Passing | Undo / hints | Challenges |
|---|---|---|---|
| normal | 70% of pixels, small colour tolerance | yes | each player's own |
| hardcore | about 60% of pixels, colours only roughly right; mobs at full size | no undo or hints | each player's own |
| party | as normal | yes | one encounter locks it for everyone; each draws their own |

## Configuration

Server: `config/drawcraft.properties` (created on first start; restart after editing).

| Key | Default | Meaning |
|---|---|---|
| mode | normal | normal, hardcore, party |
| validation | auto | any (default), relaxed or strict (hardcore is relaxed) |
| accuracyThreshold | auto (70) | percent needed when relaxed |
| colorTolerance | auto (10) | allowed difference per colour channel when relaxed |
| hints, undo | auto | forced off in hardcore |
| displayPolicy | latest | latest or best (highest accuracy) |
| mobCanvasMax | 32 | larger mob sheets are drawn at half size |
| oneDrawerPerTexture | true | a texture one player is drawing or has drawn is not asked of others (not party mode) |
| protectWhileDrawing | true | no damage and ignored by mobs while the editor is open |
| lockPlacement | true | block placing of undrawn blocks |
| downloadVanillaAssets | true | dedicated server texture download |
| mobChallenges | false | mob challenges on/off; change in game with `/drawcraft mobs on` or `off` (operators) |
| mobs | nine common mobs | add ids such as `husk,wolf` |
| ignoredBlocks | empty | e.g. `short_grass,tall_grass,dandelion` |

Client: `config/drawcraft-client.properties`, `autoOpen=true|false`.

Progress is saved in the world folder under `data/drawcraft/progress.dat`. Delete it to start over.

## Alongside Sound Mimic


**untested with it**: DrawCraft uses no mixins, touches no sounds, starts a challenge only *after* a block
actually breaks or a mob actually dies (so Sound Mimic's lock comes first), and never opens over another screen.
Sound Mimic is listed for 26.4; if it will not load on 26.4.1, play on 26.4.

## Limits

- "Mob texture" means the flat skin sheet (usually 64x64, drawn at 32x32), not a picture of the mob.
- Only the main adult skin of a mob (plus sheep wool) is replaced; baby, cold and warm variants,
  eye glows and armour stay vanilla.
- Animated textures (water, lava, fire) and blocks drawn as entities (chests, signs, beds) are skipped.
- Inventory icons of flat items (saplings, doors) stay vanilla; cube block icons change.
- Resource packs: challenges use the vanilla original. Your pack shows until a texture is locked or drawn.
- Packs or shader mods that replace Minecraft's renderer may not show the changes.
- A locked block cannot be placed by its owner, but other players and dispensers can place it.
  Crafting with it is allowed.
- A modified client could copy the reference image. Scoring is on the server, so it cannot fake a score
  for a drawing it did not send.

## Code layout

| Folder (under `src/`) | Contents |
|---|---|
| client/.../gui | drawing editor |
| client/.../render | texture replacement |
| main/.../assets | original texture capture |
| main/.../validation | pixel comparison |
| main/.../block, mob | game events |
| main/.../network | packets |
| main/.../config | settings |
| main/.../storage | save data |
| main/.../core | game rules (no Minecraft code) |

## First-play checklist

1. Break stone: it turns into a checkerboard and the editor offers it.
2. Submit a good copy: your drawing appears on every stone block, for a second player too.
3. Kill a pig: same, for the pig.
4. Press F3+T (reload resources): drawings come back within a moment.
5. Leave the world and join another: textures are vanilla again.
