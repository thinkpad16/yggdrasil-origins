# Yggdrasil Origins

A standalone, 100% data-driven **Origins, Specialization Paths, Power Engine, and Dota-2-Style 3D Cosmetic Wardrobe** mod for **Minecraft 1.21.1 (Fabric)**.

Neither Origins nor Apoli is required: selection layers, persistent storage, the picker & encyclopedia GUI, the 5-slot cosmetic wardrobe, commands, fluid physics, and the power execution engine are all built in. **Every subsystem can be toggled individually via config or extended/replaced entirely via datapacks and resource packs — no Java required.**

---

## Table of Contents

1. [Dependencies & Compatibility](#dependencies--compatibility)
2. [Feature Overview](#feature-overview)
3. [Controls & Keybindings](#controls--keybindings)
4. [Commands Reference](#commands-reference)
5. [Configuration (`config/yggdrasil_origins.json`)](#configuration-configyggdrasil_originsjson)
6. [Server Deployment & Administration Guide](#server-deployment--administration-guide)
7. [100% Datapack & Resource Pack Guide](#100-datapack--resource-pack-guide)
8. [Java Modder & Addon Developer API Guide](#java-modder--addon-developer-api-guide)
9. [Power Engine Reference](#power-engine-reference)
10. [RPG Series Soft-Dependency Attributes](#rpg-series-soft-dependency-attributes)
11. [Localization & Translation](#localization--translation)
12. [Project Layout, Validation & Release Building](#project-layout-validation--release-building)

---

## Dependencies & Compatibility

| Mod | Requirement | Purpose |
|---|---|---|
| `fabricloader` & `minecraft 1.21.1` | **Required** | Core runtime (Java 21) |
| `fabric-api` | **Required** | Events, networking, resource reload listeners, data attachments |
| RPG Series Stack (`spell_power`, `spell_engine`, `mrpg_lib`, `attributes_ld`, `combat_roll`, `ranged_weapon_api`, `critical_strike`) | **Optional (`suggests`)** | Extended RPG attributes (magic schools, procs, combat rolls, weapon classes, bows, crits). If absent, missing attribute modifiers are skipped cleanly and the mod still boots and runs all vanilla powers. |
| Smooth Player Animations (`spa_packs`) | **Optional (soft compat)** | Menu preview stays still; race parts follow its bent model, arm parts hide while it bends the forearm (`hide_arm_parts_on_bent_model`). See [`docs/compat/smoothplayeranimations.md`](docs/compat/smoothplayeranimations.md). |
| FTB Library / FTB Quests, JEI / REI / EMI | **Optional (soft compat)** | Our menus are plain screens, so sidebars and recipe overlays stay off them; FTB Library is also told through its own blacklist API. |
| `origins` / `apoli` | **Not required** | If Origins is still installed, Yggdrasil Origins ships a built-in datapack (`yggdrasil_origins:disable_vanilla_origins`, enabled by default) to silence vanilla Origins layers so players are not prompted twice. |

All mixins target **vanilla Minecraft classes only**, never third-party mods. Cosmetic client mixins are optional (`require = 0`): a clash with another mod costs that one feature, never a crash. Other mods are only ever detected with `FabricLoader.isModLoaded` and reached by reflection.

---

## Feature Overview

### 1. 25 Built-In Origins & 58 Specialization Paths (83 Total Definitions, 380 Powers)
- **Two layered selection steps** (`yggdrasil_origins:origin` -> `yggdrasil_origins:path`, plus optional Step 3 Wardrobe):
  - **Human** is a pure vanilla baseline (0 powers, 0 hitbox/visual changes).
  - **24 fantasy & folklore origins** spanning Impact Tiers `0` (None), `1` (Low), `2` (Medium), and `3` (High), including **Tiefling** (now with crisp lava walking, 3D lava swimming, lava immunity, and lava sight), **Blazing**, **Elf**, **Dwarf**, **Werewolf**, **Undead**, **Angel-Blooded**, **Vodianyk**, **Mavka**, **Rusalka**, **Horyn**, **Povitrulia**, **Berehynia**, **Zaliznyak**, **Kharakternyk**, **Molfar**, **Orc**, **Halfling**, **Dragonborn**, **Half-Giant**, **Serpentfolk**, **Amberborn**, **Lisovyk**, and **Mara**.
  - **59 specialization paths** tied to their parent origins via `"requires"`, plus neutral **No Path** (`yggdrasil_origins:path_free`). Each path is built around a mechanic of its own: stacking Tempo or Rage bars, runes that flare into a shield, retorts on whoever hits you, ambush strikes, breaths, shields and minions that fire on their own. Every ability is passive: nothing waits for a key, and nothing asks you to stand on a certain block.
  - **Damage reduction instead of armour:** origins and paths give Eden's `eden_ld:damage_reduction` (the server's RPG armour gives up to 80%), never vanilla armour points. An origin and its path together add at most 5%, and a test keeps it that way.
  - **Shield bonuses are capped too:** whatever a shield gives an origin and its path together (the `attributes_ld:shield_bonus` attribute plus anything that only works with a shield in hand) stays at +5% at most, also checked by a test.
- **Automatic Condition Badges in Picker & My Origin (`I`):**
  - Every ability card displays its polarity badge (`+` gain, `-` cost, `~` mixed/trade-off) alongside an automatically detected **condition pill** (e.g., `When: Night`, `When: Sunlight`, `When: In water`, `When: Allies nearby`, `When: Alone`, `When: Low HP`, `When: Offhand shield`, etc.) parsed straight from the power's Apoli condition JSON — working automatically for datapack powers too.
  - In **My Origin (`I`)**, conditional powers currently active on your character also display a live pulsing **`ACTIVE`** badge.

### 2. Crisp Fluid Walking & Full 3D Lava Swimming Physics
- **`apoli:walk_on_fluid` (`LiquidBlockMixin`):** Places collision flush with the true fluid surface height for both source blocks (`~0.907`, strictly above `8/9`) and flowing slopes (`amount 1..7`). Players stand dry on top without half-sinking or lava slowdown, step effortlessly onto solid shore blocks, hold **Shift** to dive cleanly into the fluid, and press **Space** while submerged to pop cleanly back onto the surface.
- **`apoli:lava_born` (`EntityLavaMixin`, `ClientLavaSwimMixin`, `SwimSpeedMixin`, `LavaSightMixin`):**
  - Full water-equivalent 3D swimming in lava: horizontal swimming pose via **Ctrl+W** or double-tap **W**, 3D camera-pitch steering, **Space** to climb, **Shift** to dive, shore-ledge hop-out, configurable `"speed"` multiplier, clear underwater-style lava vision (`"sight": true`), and optional `"lava_immune": true` preventing lava damage and lava ignition.

### 3. Dota-2-Style 5-Slot 3D Cosmetic Wardrobe & Skin Progression
- **266 built-in 3D Blockbench cosmetic sets** across all 25 origins, organized into **5 rarity tiers**: `Common`, `Uncommon`, `Rare`, `Epic`, and **25 bespoke 5-slot emissive `Legendary` sets** (one per origin).
- **5 granular cosmetic slots + Full Sets & Colours:**
  - `Full Sets`, `Head`, `Body (Front)`, `Back`, `Right Arm`, `Left Arm`, and `Colours` (hotkey **`J`**, `/ygg customise`, or Step 3 after choosing an origin).
  - Independent first-person right/left arm rendering (`FirstPersonParts`), armor-aware visibility, live 3D studio preview (drag to orbit, scroll to zoom, `F` flip, `Space` pause, `A` armor/elytra preview, `Tab` compare with saved look, `Ctrl+Z` / `Ctrl+Y` undo/redo).
- **Colours for skins too:** the `Colours` tab paints the standard origin parts and every custom skin you wear, one colour per slot (`Head`, `Body`, `Back`, and both arms together). A skin is recoloured by brightness, glowing details included: its pattern and shading stay, only the hue changes; `×` gives it back its own colours. Any colour can be picked: the palette has three sliders, hue, saturation and brightness, with the colour's `#RRGGBB` code beside them, and the origin's own colours stay one click away above it. The colour belongs to the slot, is saved with the look and is seen by everyone. Whole-Only sets are shown as made.
- **Piece-by-Piece Unlocking (`skin_id@slot`):**
  - Grant or revoke an entire set OR one individual piece at a time (`head`, `torso`, `back`, `right_arm`, `left_arm`, `next`, `random`). Collecting every slot of a set automatically promotes it to a completed Full Set.
- **Indivisible Whole-Only Sets (`whole_set_only`):**
  - Any skin can be flagged as an indivisible **Whole-Only** outfit (in datapack JSON, model JSON, or live via `/ygg skin mode <skin> whole|parts`). Whole-Only sets equip as a complete, unmixable outfit and lock individual slot/tint overrides while worn.
- **Multi-Season External Persistence (`SkinStorage`):**
  - Player unlocks and per-origin 5-slot loadouts are persisted outside `world/` in `<server_root>/yggdrasil_skins/players/<uuid>.json` (with runtime Whole-Only overrides in `yggdrasil_skins/skin_modes.json`, an auto-rotated audit log in `yggdrasil_skins/skins.log`, and one-command atomic ZIP backups in `yggdrasil_skins/backups/`), surviving seasonal world resets automatically.
- **Built-In Solo / Survival Progression & Optional Creative Wardrobe Preview:**
  - In **private Singleplayer**, completing visible vanilla advancements (`Task` → Common/Uncommon piece, `Goal` → Rare/Epic piece, `Challenge` → Legendary piece) and defeating major bosses (`Ender Dragon`, `Wither`, `Warden`, `Elder Guardian` → Legendary piece/set) naturally rewards cosmetic pieces for your origin — no cheats needed! On dedicated servers and LAN/multiplayer worlds this is **OFF by default** (`survival_skin_rewards: "singleplayer"` checks `!isDedicatedServer() && !isPublished()`) so server owners retain 100% control over drops, crates, shops, and events (set `"always"` to enable on servers too, or `"off"` to disable everywhere).
  - Optional **Creative mode preview** (`unlock_skins_in_creative`, default **`false`** for multiplayer safety): when explicitly set to `true`, Creative players can temporarily preview and equip all catalog skins without modifying their real Survival unlock file.

### 4. Synchronized Body Proportions, Visual Parts & Ambient Particles
- **Unified Model & Hitbox Scaling (`VisualSource`, `PlayerDimensionsMixin`, `PlayerScaleMixin`):** Height (capped at `1.11x` = `1.998` blocks so every origin fits under 2-block ceilings) and width scale identically on server and client, preserving boat/mount seat heights.
- **Ambient Elemental Particles (`AmbientParticles`):** Subtle 3rd-person / other-player particles driven by built-in parts, glowing skins, or data-driven `"particle": "minecraft:..."` IDs.
- **No in-world HUD:** nothing is drawn over the game screen. Which conditional powers are in force right now shows as a pulsing `ACTIVE` badge in My Origin (`I`).

### 5. Built-In Items
- **Orb of Origins (`yggdrasil_origins:class_orb`):** Opens the selection screen to choose origin and path again. Nothing changes until "Start Playing" in the last step (the wardrobe; or the last choice when the wardrobe is off): the new choice is written then and the Orb is used up only if something actually changed. Esc at any step, the wardrobe included, keeps the old origin and the Orb. Default recipe: 4 Gold Ingots + 1 Eye of Ender (override or disable via datapack or `enable_class_orb: false`).
- **Wardrobe Scroll (`yggdrasil_origins:skin_scroll`):** Unlocks skins on use; used up only when it unlocked something. What it gives is the `yggdrasil_origins:skin_grant` component, written like the arguments of `/ygg skin give <players> ...`: `/give @p yggdrasil_origins:skin_scroll[yggdrasil_origins:skin_grant="current random_piece"]`. Its name takes the colour of its rarity; a scroll for one set names the set and the piece (`Wardrobe Scroll: Moon Silver — Head`, `... — whole set`, `... — next piece`, `... — random piece`); a `current <n>` scroll names the set of the reader's own origin. The tooltip first says whether it is random (picked when it is read) or always gives the same, then what it gives in detail: for one set `Set: <name>` with its origin and rarity and `Piece: ...` (the whole set with every piece, one piece, the next missing one or the pieces a random one is drawn from); for a random grant or a collection how many sets or pieces it picks from and which, each set with its pieces (Shift shows the whole list), and how many are still new for the reader. Pieces the reader already has are ticked. Then the pool chances, filters, fallback and owner. In loot tables use the `yggdrasil_origins:set_skin_grant` function, see [Skin Rewards in Loot Tables](#6-skin-rewards-in-loot-tables-yggdrasil_originsset_skin_grant).
  - **A random scroll is opened, not read:** using it rolls what it holds and turns it into the scroll of exactly that skin or piece (`The scroll held: ...` in chat, with a **[Show skin]** link). That scroll can be read, kept or traded. A roll that names many skins at once (more than 9) is read at once instead.
  - **Blank scrolls and player scrolls:** a blank scroll (2 paper, an ink sac and a gold nugget, shapeless) opens a writer on right-click: every skin the player owns, by origin, with a search, a turning 3D preview and the choice of the whole set or one piece. The skin **leaves the player's wardrobe** and lives on the scroll, named `Scroll from <player>: <set> — <piece>`, with the author and the date in the tooltip; whoever reads it gets the skin. Survival only; `enable_player_scroll_writing` turns it off.
  - **Preview before reading:** hold **`H`** over a scroll in any inventory or chest, or with one in hand. A skin of your origin opens your wardrobe on it (owned, it is worn there and Done keeps it); any other opens the wardrobe as a look-only showcase of that origin, and Esc goes back to the chest. Unlock messages in chat link to the very skin that was unlocked, not to the wardrobe.
  - **Seals:** every scroll carries a seal (`Seal: A1B2-C3D4`) recorded in the server's scroll ledger, see [Scroll Guard](#scroll-guard-dupe-detection-for-wardrobe-scrolls).
- **Ward Gem (`yggdrasil_origins:ward_gem`)** & **Warding Draught (`yggdrasil_origins:warding_draught`):** Carry the gem or drink the draught (8 min `yggdrasil_origins:warded` effect) to suppress racial environmental curses (sunburn, rust, Nether drying, etc.). Intentionally uncraftable by default so servers control distribution.

### 6. Dedicated Server Production Readiness & Public Java API
- **Built for multiplayer scale:** Per-player phased ticking, shared chunk-safe scans (never loads unloaded chunks), fault-isolated power execution (one throwing power disables only itself instead of crashing the tick), pre-serialized skin catalog sync payloads, safe packet bounds, clean `SERVER_STOPPED` & `DISCONNECT` memory cleanup, one-command ZIP backups (`/ygg skin backup`), and live config hot-reload (`/ygg config reload`).
- **Public Java Modder API (`org.origins_yggdrasil.yggdrasil_origins.api`):** Clean static facade (`YggdrasilOriginsApi`), Fabric event hooks (`YggdrasilEvents` including cancellable `ORIGIN_CHANGING` and `SKIN_UNLOCKED`), and extensible `YggdrasilPowerRegistry` allowing third-party Fabric mods to register custom JSON power types, conditions, and actions.

---

## Controls & Keybindings

| Default Key | Action | Client Command |
|---|---|---|
| **`I`** | Open **My Origin** hub & **Origins Encyclopedia**; press again to close (leaves vanilla's `L` Advancements and Origins' `O` alone) | `/yggclass` |
| **`J`** | Open the **Wardrobe** directly; press again to close | `/yggcustomise` |
| **`\`** | Use an **active ability** (`apoli:active_self`) of a datapack origin. Since 1.9.0 the built-in origins have none: Plague Breath, Frost Breath and Moon Howl fire on a melee hit, Clam Up, Spirit Step and Sanctuary when you are hit at low health, each with its cooldown bar | — |
| *Unbound* (rebindable in Controls) | Toggle 3D origin visual parts on this client | `/yggvisuals [on\|off]` |
| *None* | Which race parts this client draws over armour | `/yggarmorparts [all\|allowed\|none]` |
| Button by the player picture in the inventory | Hide armour on this client: on everyone, on you only, or nobody | `/ygghidearmor [all\|self\|off]` |
| *None* | Toggle client ambient origin/skin particles | `/yggparticles [on\|off]` |
| *None* | Toggle `[When: ...]` ability condition badges in Picker & My Origin | `/yggbadges [on\|off]` |
| *None* | Toggle overhead origin crest icons before player nicknames | `/yggnameplates [on\|off]` |
| *None* | Live-preview any Blockbench `visual_parts/*.json` model (`F3+T` reloads) | `/yggpreview <id\|list\|clear>` |
| **`H`** (hold) | Preview the skin of the Wardrobe Scroll under the mouse (any inventory or chest) or in hand | `/yggpreview skin <id> [piece]` |

Inside **Picker / My Origin**: `↑↓` select, `Home` / `End` first / last, `Enter` / double-click confirm, `Backspace` previous layer, `F` flip 3D portrait, `R` random pick, `Ctrl+F` search, `Esc` close. Typing goes to the search box while it is focused; a click anywhere else hands the keys back to the screen.  
Inside **Wardrobe**: `1`–`7` switch category, `Tab` compare with saved look, `A` cycle armor preview, `F` flip front/back, `Space` pause/spin, `R` reset camera, `Ctrl+Z` / `Ctrl+Y` undo/redo, `Ctrl+F` search (`Enter` finishes it), right-click slot to reset to Standard. With unsaved changes, `Esc` warns first; a second `Esc` discards, `Enter` saves.

---

## Commands Reference

All admin subcommands respect `admin_permission_level` from `config/yggdrasil_origins.json` (default `2`). Wherever `<players>` appears, any player name or selector (`@s`, `@p`, `@a`, `@r`, `@a[team=red]`) is supported, and commands return integer counts usable in `execute store result score`.

### Core Origin & Admin Commands
```text
/ygg help                                   Interactive clickable quick-help summary (extra Admin bar for OPs)
/ygg gui [players]                          Open origin/path selection flow (+ Step 3 Wardrobe if enabled);
                                            a finished choice needs an Orb unless free_origin_change allows it
/ygg customise [players]  (alias /ygg look) Open the standalone Wardrobe
/ygg set <players> <layer> <origin>         Force-set an origin or path in a layer (Admin)
/ygg clear <players>                        Clear choices and reopen picker (Admin)
/ygg get <players>                          Inspect a player's chosen origin and path (Admin)
/ygg has <players> <origin>                 Check if player(s) have a given origin/path (Admin)
/ygg random <players> [layer]               Assign a random available origin/path (Admin)
/ygg powers <players>                       List all powers currently granted to player(s) (Admin)
/ygg give <players>                         Give an Orb of Origins (Admin)
/ygg cooldowns <players> clear              Reset all ability cooldowns and resources (Admin)
/ygg config [show|reload]                   Inspect active server feature toggles or hot-reload config live (Admin)
/ygg reload                                 Reload datapacks + config and refresh all online players (Admin)
/ygg stats                                  Show origin & path distribution across online players (Admin)
/ygg doctor                                 Full health check: RPG attributes, broken powers, config IDs, storage & API (Admin)
/ygg perf [reset]                           Measure average & peak power engine tick time in microseconds (Admin)
/ygg debug <players>                        Inspect live engine modifiers, swim speed, and fire immunity (Admin)
/ygg list                                   List all loaded selection layers and entries
/ygg info                                   Print total loaded origins and layers
```

### Zero-Memorization Skin Commands (`/ygg skin ...`)
```text
/ygg skin gui                               Open your own Wardrobe
/ygg skin list [player]                     View unlocked Full Sets, partial piece progress, and active 5-slot loadout
/ygg skin catalog [origin|all]              Interactive clickable chat catalog with one-click grant & mode buttons (Admin)
/ygg skin info <skin_id | origin variant>   Inspect full metadata (rarity, slots, mode, glow, particle, key) (Admin)
/ygg skin backup                            Create an atomic ZIP backup of yggdrasil_skins/ under backups/ (Admin)
/ygg skin confirm | cancel                  Confirm or cancel a pending bulk skin revoke within 30s (Admin)
/ygg skin undo                              Instantly restore unlocked skins from the last bulk revoke (Admin)

# Grant / Unlock (alias: give | unlock) — Admin
/ygg skin give <players> <origin> <1..11|legendary> [full|next|random|<slot>]
/ygg skin give <players> <skin_id> [full|next|random|<slot>]
/ygg skin give <players> current <1..11|legendary|random_piece|random_set> [full|next|random|<slot>]
/ygg skin give <players> origin <origin>    Unlock all sets for one origin
/ygg skin give <players> rarity <common|uncommon|rare|epic|legendary>
/ygg skin give <players> legendary | all    Unlock all 25 Legendary sets or all catalog skins

# Revoke / Lock (alias: take | lock) — Admin
/ygg skin take <players> <origin> <1..11|legendary> [full|<slot>]
/ygg skin take <players> <skin_id> [full|<slot>]
/ygg skin take <players> current <1..11|legendary> [full|<slot>]
/ygg skin take <players> origin <origin> | legendary | all

# Whole-Only (Indivisible) Mode — Admin (persisted in yggdrasil_skins/skin_modes.json)
/ygg skin mode list                         List all Whole-Only sets with one-click toggle buttons
/ygg skin mode <skin_id> <whole|parts>
/ygg skin mode <origin> <1..11|legendary> <whole|parts>

# Wardrobe Scrolls (alias: token) — Admin
# By the set's name (in quotes) or id; the suggestions list every set with its origin, rarity and pieces
/ygg skin scroll <players> set <set> [full|next|random|<slot>] [count]
    e.g. /ygg skin scroll @p set "Starleaf Sovereign" back 3
         /ygg skin scroll @p set elf_11_starleaf_sovereign
# A random set or piece of one origin (any / current = the reader's own) and one rarity (or any)
/ygg skin scroll <players> random <origin|any|current> [<rarity>|any] [set|piece] [count]
    e.g. /ygg skin scroll @p random elf epic          (a random epic elf set)
         /ygg skin scroll @a random current legendary piece 2
# Any grant, written like the arguments of "give"; suggested set numbers show the set's name
/ygg skin scroll <players> [count] <grant>  e.g. /ygg skin scroll @p 1 current random_piece

# Scroll Guard — Admin (see "Scroll Guard" below); a serial may be the code on the scroll (A1B2-C3D4)
/ygg scrolls                       # stats: batches, readings, alerts, last scan, ledger folder
/ygg scrolls info <serial>         # what a batch gives, who made it, every reading and what it became
/ygg scrolls check [player]        # every scroll in a player's inventory and ender chest, with its state
/ygg scrolls alerts [count]        # the last alerts (also in yggdrasil_skins/scrolls/alerts.log)
/ygg scrolls suspects              # suspicion scores (halve every day)
/ygg scrolls scan                  # count every scroll online right now
/ygg scrolls void <serial> [reason]   /ygg scrolls freeze|unfreeze <serial>
/ygg scrolls template              # the scroll stack in hand loses its seal: for shop, kit and quest templates

# Equip — Admin
/ygg skin equip <players> standard
/ygg skin equip <players> <skin_id> [full|<slot>]
/ygg skin equip <players> <origin> <1..11|legendary> [full|<slot>]

# Offline / Web-Store & Console Automation (works whether player is online or offline!) — Admin
/ygg skin offline give <name_or_uuid> <skin_id | origin variant> [full|<slot>]
/ygg skin offline take <name_or_uuid> <skin_id | origin variant> [full|<slot>]
/ygg skin offline list <name_or_uuid>
```
Valid `<slot>` names: `head`, `torso`, `back`, `right_arm`, `left_arm`.

---

## Configuration (`config/yggdrasil_origins.json`)

Created automatically on first launch with inline documentation. Every server-authoritative option reloads live on `/reload` or `/ygg reload` (only `remove_vanilla_origins` requires a restart because it registers a built-in datapack at startup).

### Core Systems (1-by-1 Feature Toggles)

| Key | Default | Description |
|---|---|---|
| `enable_powers` | `true` | Master toggle for the power engine. Set `false` for cosmetic/roleplay-only origins with zero stat changes. |
| `enable_selection_prompt` | `true` | Automatically open the picker on first join/respawn when a required layer is unset. |
| `enable_paths_layer` | `true` | Enable the `yggdrasil_origins:path` specialization layer. `false` hides and skips paths cleanly. |
| `enable_wardrobe` | `true` | Enable the 5-slot Wardrobe (`J`, `/ygg customise`, `/ygg skin gui`, Step 3 onboarding, style sync). |
| `enable_skins` | `true` | Enable unlockable 3D Blockbench custom skins (equipping, rendering, slot validation). |
| `enable_piece_by_piece_unlocks` | `true` | Allow unlocking and mixing individual cosmetic slot pieces (`skin@slot`). When `false`, skins work as full sets only. |
| `enable_whole_only_sets` | `true` | Enforce indivisible Whole-Only sets (`whole_set_only` / `/ygg skin mode`). When `false`, all sets can be mixed freely. |
| `unlock_all_skins_by_default` | `false` | Treat every skin in the catalog as unlocked for all players (ideal for creative/sandbox servers). |
| `unlock_skins_in_creative` | `false` | Optional: temporarily unlock every catalog skin while a player is in Creative mode without altering saved Survival unlocks (defaults to `false` for multiplayer server safety). |
| `survival_skin_rewards` | `"singleplayer"` | Automatic piece/set rewards from visible Advancements & Boss kills (`"singleplayer"` = private solo worlds only, OFF on dedicated & LAN servers; `"always"` = everywhere; `"off"` = disabled). |
| `enable_external_skin_storage` | `true` | Save player unlocks & per-origin loadouts in `<server_root>/yggdrasil_skins/` so they survive world resets. |
| `enable_skin_audit_log` | `true` | Write skin unlock/equip/mode audit lines to `yggdrasil_skins/skins.log`. |
| `enable_datapack_skins` | `true` | Load and sync custom skins from datapack `data/<ns>/skins_catalog.json` and `data/<ns>/skins/*.json`. |
| `require_confirm_for_bulk_skin_revoke` | `true` | Require `/ygg skin confirm` (30s) before mass/all skin revokes, and capture an automatic `pre-wipe` ZIP backup + `/ygg skin undo` snapshot. |

### Physics & Power Subsystems

| Key | Default | Description |
|---|---|---|
| `enable_lava_walking` | `true` | Crisp surface collision for `apoli:walk_on_fluid` (lava & water). |
| `enable_lava_swimming` | `true` | 3D water-equivalent lava swimming & lava immunity for `apoli:lava_born`. |
| `enable_lava_sight` | `true` | Clear underwater-style vision inside lava (`apoli:lava_born.sight`). |
| `enable_night_vision_dimming` | `true` | Partial night vision brightness scaling (`apoli:night_vision.strength`). |
| `enable_wounded_glow` | `true` | Wounded-target outline highlight (`apoli:entity_glow`). |
| `enable_ambient_particles_server` | `true` | Server switch allowing ambient origin and skin particles. |
| `enable_skin_particles` | `true` | Allow ambient particles emitted by equipped 3D skins (including Legendary sets; respects both server and client config). |

### Visuals, Scaling & Client UI

| Key | Default | Description |
|---|---|---|
| `enable_visuals` | `true` | Server master switch for origin visuals & hitboxes (`false` = vanilla Steve for all players). |
| `enable_body_scaling` | `true` | Scale player model & matching hitbox height/width (`false` keeps vanilla hitbox while keeping 3D parts/skins). |
| `enable_visual_parts` | `true` | Render built-in origin 3D parts (ears, horns, tails, wings, etc.). |
| `enable_first_person_parts` | `true` | Render arm cosmetics and claws on first-person hands. |
| `enable_nameplate_icons` | `true` | Server switch allowing each player's origin crest icon before their overhead nickname (visible only when the nickname itself is visible). |
| `show_visuals` | `true` | Personal client switch (`/yggvisuals`); never alters server hitboxes. |
| `show_nameplate_icons` | `true` | Personal client switch (`/yggnameplates`) for overhead origin icons before player nicknames. |
| `enable_particles` | `true` | Personal client switch for ambient particles (`/yggparticles`). |
| `show_condition_badges` | `true` | Show `[When: ...]` condition badges on conditional power cards in the Picker & My Origin screen. |
| `parts_over_armor` | `"allowed"` | Personal client setting (`/yggarmorparts`): `all` draws every race part over armour, `allowed` only the parts that stick out (horns, ears, tails, wings, fins, halos), `none` hides each part under the armour covering it. |
| `hide_armor` | `"off"` | Personal client setting (the small button in the bottom-right corner of the player picture in the inventory and the creative inventory tab, or `/ygghidearmor`): `all` hides armour on every player, you included; `self` only on you; `off` shows it. Only this client draws differently. Only armour pieces go, including 3D armour of the RPG series, GeckoLib, AzureLib and Fabric armour renderers and Create's backtank: origin parts and skins, elytras, heads and pumpkins stay. Only players in the world are affected: armour stands, target dummies, mannequins, NPCs, mobs and GUI previews keep their armour. |
| `hide_arm_parts_on_bent_model` | `true` | With Smooth Player Animations: hide race parts on the arms while its bent model is drawn (its forearm bends where no part can follow). |

### Items, Onboarding & Compatibility

| Key | Default | Description |
|---|---|---|
| `remove_vanilla_origins` | `true` | Silence the default Origins mod layer if Origins is installed (requires restart). |
| `enable_class_orb` | `true` | Allow right-clicking `yggdrasil_origins:class_orb` to choose origin & path again (the Orb is used up only when a change is confirmed). |
| `free_origin_change` | `"singleplayer"` | Where players may change an origin/path they already chose through `/ygg gui` without an Orb of Origins: `"singleplayer"` = private solo worlds only, `"always"` = everywhere, `"off"` = Orb or admin only. A missing choice can always be made, and admins can always change theirs. |
| `enable_ward_items` | `true` | Allow drinking `yggdrasil_origins:warding_draught` for temporary curse suppression. |
| `grace_seconds` | `30` | Temporary `warded` grace duration (`0`..`600` seconds) after choosing an origin or respawning (`0` = off). |
| `auto_assign_origin` | `""` | Optional origin ID (e.g., `"yggdrasil_origins:human"`) quietly assigned on first join. |
| `admin_permission_level` | `2` | OP permission level (`0`..`4`) required for admin `/ygg` and `/ygg skin` commands. |
| `enable_player_scroll_writing` | `true` | Players may write their own skins onto blank Wardrobe Scrolls (needs `scroll_guard`). |
| `scroll_guard` | `true` | Seal every Wardrobe Scroll and keep the scroll ledger: no batch is read more often than it was made, copies are reported. |
| `scroll_guard_scan_seconds` | `10` | How often every scroll online is counted (`2`..`600`; `0` = only on inventory changes and `/ygg scrolls scan`). |
| `scroll_guard_freeze_duplicates` | `false` | Freeze a whole batch when more copies of it exist than can be read, until an admin looks. |
| `scroll_guard_notify_admins` | `true` | Tell online admins about dupes and forged seals in chat. |

### Modder & Modpack Author Controls

| Key | Default | Description |
|---|---|---|
| `disable_built_in_origins` | `false` | Hide all built-in `yggdrasil_origins:*` origins/paths (for total-conversion datapacks). |
| `disable_built_in_skins` | `false` | Skip built-in `yggdrasil_origins` skins and load datapack skins only. |
| `disabled_layers` | `[]` | Layer IDs to disable, e.g. `["yggdrasil_origins:path"]`. |
| `disabled_origins` | `[]` | Origin or path IDs to hide from the picker, e.g. `["yggdrasil_origins:orc"]`. |
| `disabled_powers` | `[]` | Power IDs to disable globally, e.g. `["yggdrasil_origins:tiefling_lava_walker"]`. |
| `disabled_skins` | `[]` | Skin IDs to hide from catalog & wardrobe, e.g. `["elf_11_crown"]`. Players keep their unlocks of a hidden skin; it comes back when it leaves the list. |
| `debug_logging` | `false` | Emit verbose datapack/power loading diagnostics to the server log. |

---

## Server Deployment & Administration Guide

Yggdrasil Origins is engineered for long-running dedicated Fabric 1.21.1 servers, seasonal SMP wipes, and large modpacks.

### Performance & Reliability Guarantees
- **Low tick overhead:** Prepared per-player power caches, phased per-player timers (so once-a-second checks never spike on the same tick), shared chunk-safe radius scans that never load unloaded chunks, and deduplicated HUD/sync packets keep typical tick cost to ~5 µs per server tick. Measure live overhead anytime with `/ygg perf` (reset counters with `/ygg perf reset`).
- **Pre-serialized & bounded network sync:** The datapack skin catalog (`YggPackets.Skins`) is serialized once per reload instead of once per joining player, and picker layer snapshots are cached per unique choice set. Both `Sync` and `Skins` packets support up to 2,000,000 UTF-8 characters with safe overflow logging instead of disconnecting players.
- **Fault isolation:** Any built-in or third-party addon power that throws an uncaught exception during ticking, hit reactions, or block breaks disables only that single power loudly in the log and surfaces in `/ygg doctor` until `/reload`, rather than crashing the server.
- **Attribute guard:** Max health is read through a guard. If another mod damaged a player's attribute (by changing its modifiers from a thread other than the server's, which leaves empty entries in Minecraft's modifier maps), the attribute is rebuilt from its intact modifiers and the server keeps running instead of crashing on the next health check. Any change to a player's attribute from a foreign thread is logged once per code location with a stack trace that names the mod responsible.
- **Zero-leak server lifecycle:** Every player cache (powers, scans, movement history, combat timestamps, visuals, HUD, packet debouncers) is purged on disconnect, and all server-scoped runtime maps clear cleanly on `SERVER_STOPPED` (safe for restarts and singleplayer world switching).
- **Graceful vanilla & fake-player handling:** Players joining without the client mod or fake automation players (`player.connection == null`) are skipped cleanly without throwing packet exceptions.

### Multi-Season Skin Persistence & Backups (`<server_root>/yggdrasil_skins/`)
Player cosmetic progression is stored outside `world/` so seasonal map resets never wipe earned or purchased skins:
```text
<server_root>/yggdrasil_skins/
  players/<uuid>.json               # Unlocked full sets, partial pieces (skin@slot), and per-origin 5-slot loadouts
  skin_modes.json                   # Runtime Whole-Only vs Parts overrides set via /ygg skin mode
  skins.log                         # Concise, auto-rotated (2 MB -> skins.log.old) audit log
  backups/skins-backup-YYYYMMDD-HHmmss.zip   # Atomic ZIP snapshots created by /ygg skin backup
```
- **Seasonal Wipe Procedure:**
  1. Run `/ygg skin backup` to save a timestamped ZIP archive in `yggdrasil_skins/backups/`.
  2. Stop the server and replace or delete `world/` (leave `yggdrasil_skins/` untouched).
  3. Start the server — every player's unlocks and per-origin loadouts restore automatically on join (`RESTORE` event logged in `skins.log`).
- **Live Config Reload vs Full Datapack Reload:**
  - Edit `config/yggdrasil_origins.json` and run `/ygg config reload` to hot-reload feature flags and immediately sync all online players without paying a full datapack reload.
  - Run `/ygg config` (or `/ygg config show`) to verify active toggles in chat.
  - Run `/ygg reload` after modifying datapack JSON files (`powers/`, `origins/`, `selection/`, `skins/`).
- **Web-Store / Tebex / Discord Bot Offline Grants:** Use `/ygg skin offline give <username_or_uuid> <skin_id> [full|<slot>]` from the server console. If the player is online, it unlocks and notifies them immediately; if offline, it writes atomically to `yggdrasil_skins/players/<uuid>.json` and restores automatically when they next log in.
- **Pre-Launch Health Check:** Run `/ygg doctor` after every modpack update. It validates missing soft-dependency attributes, unrecognized power types, runtime-broken powers, typos in `disabled_origins` / `disabled_layers` / `disabled_powers` / `auto_assign_origin`, skin catalog counts, `yggdrasil_skins/` profile health, and loaded third-party Java API extensions.

### Scroll Guard (dupe detection for Wardrobe Scrolls)
Every Wardrobe Scroll the server makes - loot, commands, the wardrobe, a random scroll opened, a player writing one - gets a **seal**: a serial, the size of its batch and a signature (HMAC-SHA256 with `secret.key`, never sent to anyone). The **ledger** (`yggdrasil_skins/scrolls/`, or `<world>/data/yggdrasil_scrolls/` without external skin storage) records every batch and every reading.
```text
yggdrasil_skins/scrolls/
  ledger.json       # snapshot: every batch, its readings and what they became
  journal.log       # every change since the snapshot, one JSON line each (folded in at stop and when > 4 MB)
  secret.key        # the signing key: back it up with the rest, never share it
  running.lock      # exists while the server runs: found at start = the last run crashed
  alerts.log        # every alert, merge, adoption and admin action (2 MB -> alerts.log.old)
```
- **The hard rule:** a batch of N scrolls gives a skin at most N times, whatever copies exist. A copy beyond that says *already read*, shows its seal code for the player to give an admin, and is not used up; admins see who read the batch before (`OVERREAD`).
- **Copies are seen before they are read:** whenever a scroll lands in an inventory, and every `scroll_guard_scan_seconds` for everything online (inventories, ender chests, open chests, shulker boxes and bundles inside them, the cursor, items on the ground), copies of a batch are counted against what it has left (`DUPLICATE`). Merged stacks are checked together with the stacks they came from. Shop and auction menus of other mods and display items that never despawn are not counted.
- **Forged seals** (changed grant, size or author, or a made-up serial) cannot be read (`FORGED`). A real seal the ledger lost (a deleted ledger) is taken back by its signature (`RECOVERED`). A seal made before the `secret.key` in use (the key was lost or replaced) cannot be checked and is taken back in as well, so losing the folder never locks honest scrolls.
- **Stacking:** scrolls of one batch stack as usual. Stacks of the same scroll from different batches in one survival inventory are merged into one stack with a new seal; the ledger moves their units to it, so the old copies cannot read them again.
- **Trading and storage (the price of the seal):** to Minecraft and every other mod, scrolls of different batches are different items. They do not stack together in chests, hoppers or storage mods until a player carries them (then they merge), and shops that compare items exactly (e.g. Economy_LD) take only the same batch for one listing or buy order; a merge gives a new seal, so restock a listing from the stack you listed. Moving scrolls - trades, chests, auctions, mail - is never a problem.
- **Crashes:** with external skin storage a reading is final at once; if the server dies before the world is saved, the scroll comes back with the world but only says it was read (`GHOST`; a random scroll gives back the very scroll it turned into). A scroll written just before a crash gives the skin back to its author on the next start; if the scroll survived, reading it takes the skin from the author again. Without external storage the ledger goes back to the last world save with everything else.
- **Old scrolls** (from before 1.8.0, `/give`, creative, shop or quest mods) have no seal: they are sealed as a new batch the first time a survival player holds or reads them.
- **Templates:** a quest, kit or shop that hands out copies of one item (FTB Quests rewards, an admin shop with unlimited stock) must be given an **unsealed** scroll, or every copy it gives shares one serial: the first reader gets the skin and everyone after is refused. Hold the scroll and run `/ygg scrolls template` before you save it as a reward (scrolls from the creative tab or `/give` are unsealed already); creative middle-click copies are sealed copies too.
- Alerts go to the log, `alerts.log`, `/ygg scrolls alerts` and to online admins (the same alert at most once per 5 minutes, with a `[details]` link). Each alert adds suspicion points to the players in it (`/ygg scrolls suspects`). Nothing is taken from anyone automatically; `scroll_guard_freeze_duplicates` only stops a batch from being read until `/ygg scrolls unfreeze`.

### Updating Skins on a Live Server (texture & model fixes)
- **Where a skin lives:** the server knows a skin by its **id**, origin, slots and rarity (`skins_catalog.json`); its look - the Blockbench model in `assets/yggdrasil_origins/visual_parts/<id>.json` and its textures - comes from each **player's own copy of the mod**. A fixed texture therefore reaches a player only once they update the jar too. Anyone still on the old jar simply sees the old texture; nothing breaks.
- **Keep the id.** Unlocks and loadouts are stored by skin id. Fix the model and texture under the same file names; `./gradlew build` fails if a catalog skin has no model or a model points at a texture that does not exist.
- **Hide a broken skin while you fix it** with `disabled_skins` in `config/yggdrasil_origins.json` and `/ygg reload` (the skin catalog is rebuilt on a datapack reload; `/ygg config reload` alone does not touch it). Every player's unlock of it is **kept** while it is hidden and comes back when you take it off the list; anyone wearing it sees Standard until they put it on again.
- **Renamed or re-slotted a set anyway?** The old unlocks stay in each player's file, dormant: they grant nothing under the new id or slot, and they become live again if the old id or slot ever returns. Grant the new id with `/ygg skin give` (or `offline give`) to carry players over.
- **Before every deploy:** `/ygg skin backup`. A profile that cannot be read is moved aside to `players/<uuid>.json.corrupt-<time>` instead of being overwritten.

---

## 100% Datapack & Resource Pack Guide

Literally every feature of Yggdrasil Origins — origins, specialization paths, custom selection layers, powers, fluid/lava mechanics, unlockable skins, piece-by-piece slots, indivisible Whole-Only sets, 3D Blockbench models, ambient particles, and translations — can be added, patched, or replaced via datapacks (`data/`) and resource packs (`assets/`), reloading live with `/reload` and `F3+T`.

### Directory Map
```text
data/<your_namespace>/
  powers/<power_id>.json          # Apoli / Yggdrasil power JSON
  origins/<origin_id>.json        # New origin/path, OR patch existing with "replace": false
  selection/<layer_id>.json       # Custom layer, OR merge into yggdrasil_origins/selection/origin.json
  skins_catalog.json              # Batch skin catalog ("replace", "skins", "remove")
  skins/<skin_id>.json            # Individual skin definition, patch, or removal ("remove": true)

assets/<your_namespace>/
  visual_parts/<skin_id>.json     # 3D Blockbench geometry, slots, animations, "whole_set_only", "particle"
  textures/visual_parts/<id>.png  # Skin texture (plus optional _glow.png emissive overlay)
  lang/en_us.json                 # Translations for your namespace (plus uk_ua.json or any locale)
```

### 1. Adding or Patching Selection Layers (`data/<ns>/selection/*.json`)
Selection layers **merge across datapacks by default** (`"replace": false`). To add a custom origin to the built-in Origin picker without overwriting the 25 shipped origins, place this at `data/yggdrasil_origins/selection/origin.json`:
```json
{
  "replace": false,
  "entries": [
    "my_pack:vampire",
    { "id": "my_pack:blood_lord", "requires": "my_pack:vampire" }
  ],
  "remove": [
    "yggdrasil_origins:human"
  ]
}
```
Set `"replace": true` to wipe lower-priority entries and supply a completely custom roster. You can also define brand-new selection layers (e.g. `data/my_pack/selection/zodiac.json` with `"order": 2`, `"required": true`).

### 2. Adding or Patching Origins & Paths (`data/<ns>/origins/*.json`)
New origin (`data/my_pack/origins/vampire.json`):
```json
{
  "icon": { "id": "minecraft:crimson_fungus" },
  "order": 30,
  "impact": 2,
  "powers": [
    "my_pack:vampire_blood_swim",
    "my_pack:vampire_sunburn"
  ],
  "visual": {
    "height": 1.03,
    "width": 0.96,
    "tint": "#9E1B32",
    "parts": ["fangs"],
    "particle": "minecraft:crimson_spore",
    "palette": ["#9E1B32", "#2C1628", "#D9C3B0"]
  }
}
```
Patch an existing origin without copying it (`data/yggdrasil_origins/origins/tiefling.json`):
```json
{
  "replace": false,
  "powers": ["my_pack:extra_demon_power"],
  "remove_powers": ["yggdrasil_origins:tiefling_no_shield"],
  "visual": {
    "particle": "minecraft:soul_fire_flame"
  }
}
```

### 3. Adding Powers (`data/<ns>/powers/*.json`)
Lava walking + 3D lava swimming with immunity & custom speed:
```json
{
  "type": "apoli:lava_born",
  "swim": true,
  "sight": true,
  "lava_immune": true,
  "speed": 1.15
}
```
```json
{
  "type": "apoli:walk_on_fluid",
  "fluid": "minecraft:lava",
  "condition": { "type": "apoli:sneaking", "inverted": true }
}
```
Optional custom condition badge override on any power JSON: `"condition_tag": "night"` (otherwise inferred automatically from the `"condition"` block).

### 4. Adding, Patching, or Removing Skins & Whole-Only Sets (`data/<ns>/skins/*.json`)
Individual custom skin (`data/my_pack/skins/vampire_crimson_lord.json`) — automatically synced live to every client via `YggPackets.Skins` on join and `/reload`:
```json
{
  "id": "vampire_crimson_lord",
  "origin": "vampire",
  "index": 1,
  "rarity": "legendary",
  "glow": true,
  "whole_set_only": true,
  "slots": ["head", "torso", "back", "right_arm", "left_arm"],
  "particle": "minecraft:crimson_spore",
  "name_key": "skin.my_pack.vampire_crimson_lord"
}
```
Patch an existing built-in skin into a Whole-Only set or add a custom particle (`data/my_pack/skins/elf_11_crown.json`):
```json
{
  "id": "elf_11_crown",
  "whole_set_only": true,
  "particle": "minecraft:cherry_leaves"
}
```
Remove a skin via datapack: `{"id": "elf_01_classic", "remove": true}`.

### 5. Custom 3D Blockbench Models (`assets/<ns>/visual_parts/<skin_id>.json`)
```json
{
  "id": "vampire_crimson_lord",
  "anchor": "body",
  "glow": true,
  "whole_set_only": true,
  "particle": "minecraft:crimson_spore",
  "texture": "my_pack:textures/visual_parts/vampire_crimson_lord.png",
  "glow_texture": "my_pack:textures/visual_parts/vampire_crimson_lord_glow.png",
  "texture_width": 64,
  "texture_height": 64,
  "groups": [
    {
      "name": "crown",
      "anchor": "head",
      "slot": "head",
      "hidden_by": "helmet",
      "over_armor": true,
      "animation": "bob",
      "pivot": [0, 0, 0],
      "rotation": [0, 0, 0],
      "cubes": []
    }
  ]
}
```
Supported animations: `none`, `bob`, `breathe`, `sway`, `spin`, `spin_z`, `orbit`, `flame`, `ear_flick`, `wing_flap`, `tail_wag`, `tail_whip`, `tail_slither`, `cape_swing`, `stride_swing`.  
Supported `slot` values: `head`, `torso`, `back`, `right_arm`, `left_arm`.  
Supported `hidden_by` values: `none`, `helmet`, `chest`, `elytra`.  
`over_armor` (per group, inherited by child groups): `true` draws the group over the armour piece named by `hidden_by`, for parts that stick out of it (horns, ears, tails, wings); `false` keeps it under. Without it, the group name decides: `horn`, `antler`, `ear`, `tail`, `wing`, `fin`, `crest`, `halo`, `spine`, `claw` and similar stick out, while `hair`, `headband`, `sash`, `ring`, `veil`, `cape` do not. Each player's `parts_over_armor` setting has the last word.

### 6. Skin Rewards in Loot Tables (`yggdrasil_origins:set_skin_grant`)
The function turns the rolled item into a Wardrobe Scroll, or gives the skin directly. A `grant` is written like the arguments of `/ygg skin give <players> ...` (`dwarf_01_classic_bronze`, `elf 3 next`, `current random_piece`, `legendary random_set`, `rarity epic`, `all`). The old name `yggdrasil_origins:skin_grant` and its `"direct"` field still load.

| Field | Default | Meaning |
|---|---|---|
| `grant` | — | One grant. Use either this or `pool`. |
| `pool` | — | Weighted choice: `[{"grant": "random_set", "weight": 3}, "legendary random_piece"]` (a bare string weighs 1). Choices with nothing left to give are skipped. |
| `rarity` / `min_rarity` / `max_rarity` | — | Only skins of that rarity, or in that range (`common` … `legendary`). |
| `origins` / `exclude` | — | Only skins of these origins / never these origins or skin ids. |
| `slots` | — | Only pieces for these slots (`head`, `torso`, `back`, `right_arm`, `left_arm`). |
| `whole_only` | — | `true`: only sets given whole; `false`: only sets given by the piece. |
| `only_missing` | `true` | Pick only what the player does not own yet. |
| `fallback` | — | Grant given when nothing new is left (for example `"random_piece"`). |
| `resolve` | `"on_use"` | `on_use` picks when the scroll is read; `on_drop` picks when the loot is rolled, and the tooltip names the skin. |
| `bind_to_player` | `false` | Only the player the loot was for may read the scroll. |
| `name`, `lore` | — | Text components for the scroll's name and lore lines. |
| `direct_grant` | `false` | Nothing drops: the looter gets the skin at once. A scroll still drops when nobody can take it. |
| `all_nearby_players` | `0` | With `direct_grant`: everyone within this many blocks (up to 512) gets it. |
| `conditions` | — | Vanilla loot conditions, as on any function. |

```json
{
  "type": "minecraft:entity",
  "pools": [{
    "rolls": 1,
    "conditions": [{ "condition": "minecraft:killed_by_player" },
                   { "condition": "minecraft:random_chance", "chance": 0.25 }],
    "entries": [{
      "type": "minecraft:item",
      "name": "yggdrasil_origins:skin_scroll",
      "functions": [{
        "function": "yggdrasil_origins:set_skin_grant",
        "pool": [{ "grant": "current random_piece", "weight": 4 }, "current random_set"],
        "min_rarity": "rare",
        "fallback": "random_piece",
        "resolve": "on_drop",
        "bind_to_player": true,
        "name": { "text": "Hoard Scroll", "color": "gold" },
        "lore": [{ "text": "Found in the lair", "color": "gray", "italic": true }]
      }]
    }]
  }]
}
```

The same fields work on `/give`, in SNBT: `/give @p yggdrasil_origins:skin_scroll[yggdrasil_origins:skin_grant={pool:[{grant:"random_set",weight:3},{grant:"legendary random_piece"}],min_rarity:"rare",fallback:"random_piece"}]`. In SNBT every entry of a list must be the same type, so a pool written for `/give` uses `{grant:"..."}` for each entry; the bare-string form works only in JSON.

Adding a reward to vanilla tables from Java (Fabric API), here for the Ender Dragon and the Wither. The dragon gives a legendary set to everyone within 128 blocks; the Wither drops a scroll for its killer:
```java
LootTableEvents.MODIFY.register((key, tableBuilder, source, registries) -> {
    if (!source.isBuiltin()) return;
    if (key.equals(EntityType.ENDER_DRAGON.getDefaultLootTable())) {
        tableBuilder.withPool(LootPool.lootPool()
            .add(LootItem.lootTableItem(YggItems.SKIN_SCROLL)
                .apply(SkinGrantFunction.direct("legendary random_set", 128.0))));
    } else if (key.equals(EntityType.WITHER.getDefaultLootTable())) {
        tableBuilder.withPool(LootPool.lootPool()
            .when(LootItemKilledByPlayerCondition.killedByPlayer())
            .add(LootItem.lootTableItem(YggItems.SKIN_SCROLL)
                .apply(SkinGrantFunction.scroll("rarity epic random_set"))));
    }
});
```
`SkinGrantFunction.scroll(SkinGrantData, resolveOnDrop, bindToPlayer)` takes the full set of options. Every drop and every use is logged to `yggdrasil_skins/skins.log`, and `/ygg doctor` lists grants in loot tables that name skins or origins the catalog does not know.

---

## Java Modder & Addon Developer API Guide

Third-party Fabric mods (RPG integrations, quests, shops, economy plugins, Discord webhooks, custom origin addons) can integrate directly with the stable `org.origins_yggdrasil.yggdrasil_origins.api` package — no mixins or internal classes required.

### 1. Adding Yggdrasil Origins as a Gradle Dependency
The build publishes both the remapped jar and a `-sources.jar` via `maven-publish`. For local development, publish once from this repo:
```bash
./gradlew publishToMavenLocal
```
Then add it to your addon mod's `build.gradle`:
```groovy
repositories {
    mavenLocal()
    // Or via JitPack: maven { url "https://jitpack.io" }
}

dependencies {
    modImplementation "org.origins_yggdrasil:yggdrasil-origins:1.7.1"
    // Or soft-depend with modCompileOnly if Yggdrasil Origins is optional
}
```
And declare it in your `fabric.mod.json` under `"depends"` (required) or `"suggests"` (optional) as `"yggdrasil_origins": ">=1.3.0"`.

### 2. Querying & Modifying Origins, Powers, and Skins (`YggdrasilOriginsApi`)
```java
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilOriginsApi;
import org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot;

// Read player origin & specialization path
Optional<ResourceLocation> origin = YggdrasilOriginsApi.getOrigin(player);
Optional<ResourceLocation> path   = YggdrasilOriginsApi.getPath(player);
boolean isElf = YggdrasilOriginsApi.hasOrigin(player, ResourceLocation.parse("yggdrasil_origins:elf"));

// Force-assign an origin (fires ORIGIN_CHANGING & ORIGIN_CHANGED, re-applies powers, syncs client)
YggdrasilOriginsApi.setOrigin(player, YggdrasilOriginsApi.ORIGIN_LAYER,
    ResourceLocation.parse("yggdrasil_origins:tiefling"));

// Check active power engine state, cooldowns & resources
boolean hasLavaWalk = YggdrasilOriginsApi.walksOnFluid(player, true);
int stacks = YggdrasilOriginsApi.getResource(player, ResourceLocation.parse("my_addon:fury_stacks"));
YggdrasilOriginsApi.changeResource(player, ResourceLocation.parse("my_addon:fury_stacks"), 1);

// Grant a full cosmetic set or a single piece (persists to yggdrasil_skins/ and fires SKIN_UNLOCKED)
YggdrasilOriginsApi.unlockSkin(player, "elf_11_crown");
var pieceResult = YggdrasilOriginsApi.unlockSkinPiece(player, "tiefling_11_abyssal_archfiend", CosmeticSlot.HEAD);
if (pieceResult.completedFullSet()) {
    // Player just collected the final piece of the set!
}

// Online-or-offline UUID grant (ideal for web stores, Discord bots, or economy plugins)
YggdrasilOriginsApi.unlockSkinOffline(server, playerUuid, "PlayerName", "elf_11_crown");

// Open the Origin Picker or 5-Slot Wardrobe programmatically
YggdrasilOriginsApi.openOriginPicker(player);
YggdrasilOriginsApi.openWardrobe(player);
```

### 3. Listening to Lifecycle & Gameplay Events (`YggdrasilEvents`)
Register callbacks in your `ModInitializer#onInitialize()`:
```java
import org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilEvents;

// Veto an origin change (e.g. prevent switching during a boss fight or without a quest flag)
YggdrasilEvents.ORIGIN_CHANGING.register((player, layerId, newOriginId, previousOriginId) -> {
    if (player.isInCombat()) {
        return false; // cancels the choice cleanly
    }
    return true;
});

// React after a player picks or switches origin/path
YggdrasilEvents.ORIGIN_CHANGED.register((player, layerId, newOriginId, previousOriginId) -> {
    // Grant starter items, update RPG guild roles, sync scoreboards, etc.
});

// React whenever powers are rebuilt for a player
YggdrasilEvents.POWERS_APPLIED.register((player, grantedPowers) -> {
    // Attach addon-specific perks based on grantedPowers
});

// React when a full skin set or piece is unlocked (slot == null for direct full-set grants)
YggdrasilEvents.SKIN_UNLOCKED.register((player, entry, slot, completedFullSet) -> {
    if (completedFullSet && entry.isLegendary()) {
        // Broadcast server announcement or award an advancement
    }
});

// React when a player's equipped wardrobe look changes, or after /reload finishes
YggdrasilEvents.SKIN_EQUIPPED.register((player, prevStyle, newStyle) -> { /* ... */ });
YggdrasilEvents.DATA_RELOADED.register((origins, layers, powers, skins) -> { /* ... */ });
```

### 4. Registering Custom JSON Power Types, Conditions & Actions (`YggdrasilPowerRegistry`)
Register extensions during `ModInitializer#onInitialize()` (before datapacks load). Datapack authors can then use your custom IDs inside any `data/<ns>/powers/*.json` file, and `/ygg doctor` will automatically count your active API extensions:
```java
import net.minecraft.resources.ResourceLocation;
import org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilPowerRegistry;

// 1. Custom Entity Condition: { "type": "my_addon:min_xp_level", "level": 30 }
YggdrasilPowerRegistry.registerEntityCondition(
    ResourceLocation.fromNamespaceAndPath("my_addon", "min_xp_level"),
    json -> {
        int minLevel = json.has("level") ? json.get("level").getAsInt() : 1;
        return player -> player.experienceLevel >= minLevel;
    }
);

// 2. Custom Entity Action: { "type": "my_addon:grant_xp", "points": 25 }
YggdrasilPowerRegistry.registerEntityAction(
    ResourceLocation.fromNamespaceAndPath("my_addon", "grant_xp"),
    json -> {
        int points = json.has("points") ? json.get("points").getAsInt() : 10;
        return (owner, target) -> owner.giveExperiencePoints(points);
    }
);

// 3. Custom Ticking / Grant / Revoke Power Type: { "type": "my_addon:mana_aura", "interval": 20 }
YggdrasilPowerRegistry.registerPowerType(
    ResourceLocation.fromNamespaceAndPath("my_addon", "mana_aura"),
    json -> {
        int interval = json.has("interval") ? json.get("interval").getAsInt() : 20;
        return new YggdrasilPowerRegistry.CustomPower() {
            @Override public int tickInterval() { return interval; }
            @Override public void onGrant(ServerPlayer player) { /* initialize state */ }
            @Override public void onRevoke(ServerPlayer player) { /* clean up state */ }
            @Override public void onTick(ServerPlayer player) { /* periodic server logic */ }
        };
    }
);
```
Also available: `registerLivingCondition`, `registerItemCondition`, `registerBlockCondition`, and `registerDamageCondition`. All custom power callbacks run inside the engine's fault-isolation guard so a throwing addon power never crashes the server tick.

---

## Power Engine Reference

### Supported Power Types
| Category | Power Types |
|---|---|
| Attributes | `apoli:attribute`, `apoli:conditioned_attribute`, `apoli:multiple` |
| Passives & Fluid Physics | `apoli:night_vision` (`strength`), `apoli:invisibility`, `apoli:effect_immunity`, `apoli:fire_immunity`, `apoli:walk_on_fluid`, `apoli:lava_born` (`swim`, `sight`, `lava_immune`, `speed`), `apoli:ignore_water`, `apoli:entity_glow`, `apoli:disable_regen`, `yggdrasil_origins:nature` (`notice`) |
| Periodic & State | `apoli:action_over_time`, `apoli:burn`, `apoli:damage_over_time`, `apoli:cooldown`, `apoli:resource` |
| Active (ability key, `\`) | `apoli:active_self` (`entity_action`, `cooldown`, `condition`, `hud_render`): the key only asks, the server checks the condition and cooldown and runs the action. For datapacks: the built-in origins use none. |
| Combat & Damage | `apoli:action_when_hit`, `apoli:attacker_action_when_hit`, `apoli:target_action_on_hit`, `apoli:self_action_on_hit` (`entity_action` on the attacker, `damage_condition`, `target_condition`, `cooldown`, `hud_render`; a hit reaction with `hud_render` and a `cooldown` shows its bar like an ability, and `target_action_on_hit` takes a `chance` rolled before the cooldown), `apoli:prevent_death`, `apoli:invulnerability`, `apoli:modify_damage_taken`, `apoli:modify_damage_dealt`, `apoli:modify_projectile_damage` |
| Items, Food & World | `apoli:restrict_armor`, `apoli:prevent_item_use`, `apoli:modify_food`, `apoli:modify_status_effect_duration`, `apoli:modify_status_effect_amplifier`, `apoli:modify_exhaustion`, `apoli:modify_harvest`, `apoli:action_on_block_break` |

### Supported Actions & Conditions
- **Entity Actions:** `sequence`, `random_chance`, `if_else` (`condition` on the one the action runs on, `if_action`, `else_action`), `target_action`, `heal` (supports `fraction_of_damage` and `fraction_of_max_health`), `damage` (supports `fraction_of_max_health` & `fraction_of_owner_max_health`, `max_mob_health`), `absorb` (`fraction_of_max_health`; the shield makes room for itself in Max Absorption, which vanilla keeps at 0 without the Absorption effect, and the room goes as the shield is used up), `apply_effect`, `clear_effect`, `play_sound`, `gain_air`, `give`, `random_teleport`, `spawn_entity`, `trigger_cooldown`, `change_resource`, `set_resource`, `exhaust` (hunger cost), `yggdrasil_origins:area_of_effect` (`radius` up to 16, `bientity_action` on everyone around the target the owner may hurt; `hostile_only`, true by default, spares animals and villagers), `yggdrasil_origins:raise_minion` (`entity_type`, `health_fraction` of the owner's max health, `damage_fraction` of the owner's stronger damage, physical or spell power, `lifetime`, `speed_bonus`; a minion fights only what its owner may hurt, never its owner or their allies, and crumbles when its time, foe or owner is gone, and on load if a chunk kept it), `yggdrasil_origins:breath` (a cone of fire: `range`, `angle`, `damage`, `fire_seconds`, `exhaustion`, `damage_type`, `ignite_blocks`, `particle`, `secondary_particle`, `sound`, and `modifiers` that add to those under a `condition`; it never hits the user, their pets, teammates or players they may not hurt, and lights blocks only with `ignite_blocks` and `mobGriefing`).
- **Entity Conditions (all support `"inverted": true`):** `all_of`, `any_of`, `constant`, `brightness`, `daytime`, `time_of_day`, `exposed_to_sky`, `exposed_to_sun`, `in_rain`, `in_snow`, `in_thunderstorm`, `submerged_in`, `fluid_height`, `on_fire`, `invisible`, `sneaking`, `sprinting`, `swimming`, `moving`, `fall_distance`, `health`, `relative_health`, `status_effect`, `dimension`, `on_block`, `block_in_radius`, `entity_in_radius`, `class_in_radius`, `equipped_item`, `inventory_item`, `combat_recently`, `power_active`, `power` (holds a given power), `food_level`, `resource`.
- **Item / Block / Damage / Living Conditions:** `ingredient`, `empty`, `armor_value`, `in_tag`, `type`, `projectile`, `fire`, `explosive`, `from_falling`, `bypasses_armor`, `attacker` (someone dealt the hit), `yggdrasil_origins:attacker_enchantment`, `yggdrasil_origins:attacker_item`, `yggdrasil_origins:entity_tag`, `entity_type`, `living`, `target_condition`.

Every power shipped with the mod is checked by the tests against this engine, so none of them needs Origins or Apoli.

---

## RPG Series Soft-Dependency Attributes

| Mod ID | Attribute Namespace | Attributes Used |
|---|---|---|
| `spell_power` | `spell_power:` | `fire`, `frost`, `water`, `earth`, `air`, `arcane`, `healing`, `haste`, `critical_chance`, `critical_damage`, `generic`, `resistance.generic` (soul, nature and lightning have almost no spells in the RPG Series, so the built-in origins do not use them) |
| `spell_engine` | `spell_engine:` | `damage_taken`, `healing_taken`, `evasion_chance` |
| `mrpg_lib` | `mrpg_lib:` | `lifesteal_modifier`, `spell_vampire`, `tenacity`, `poison_chance`, `burning_chance`, `armor_piercing`, `damage_reflect_modifier`, etc. |
| `eden_ld` | `eden_ld:` | `damage_reduction` (percent points; without Eden installed these lines are skipped with a warning) |
| `attributes_ld` | `attributes_ld:` | `claymore_damage`, `hammer_damage`, `mace_damage`, `axe_damage`, `dagger_damage`, `glaive_damage`, `spear_damage`, `sickle_damage`, `knuckles_damage`, `stave_damage`, `wand_damage`, `warrior_weapon_damage`, `rogue_weapon_damage`, `paladin_weapon_damage`, `archer_melee_damage`, `shield_bonus` |
| `combat_roll` | `combat_roll:` | `distance`, `count`, `recharge` |
| `ranged_weapon_api` | `ranged_weapon:` | `damage`, `haste`, `pull_time`, `velocity` |
| `critical_strike` | `critical_strike:` | `chance`, `damage` |
| `yggdrasil_origins` (built-in) | `yggdrasil_origins:` | `swim_speed` (virtual multiplier handled directly by `SwimSpeedMixin`) |

**Operation Guidelines:**
- `spell_power:<school>` and `ranged_weapon:damage` / `velocity` / `pull_time`: use **`add_multiplied_total`**.
- `spell_power:generic`, `haste`, `critical_chance`, `spell_engine:*`, `mrpg_lib:*`, `critical_strike:*`, `attributes_ld:*`: use **`add_multiplied_base`**.
- `max_health`: always a percentage, **`add_multiplied_base`** (it scales the gear's health too, and the percentages add up). An origin and its path take at most 30% of it together; the tests check both.
- Vanilla flat stats (`knockback_resistance`, `safe_fall_distance`, `step_height`, `attack_knockback`, `oxygen_bonus`) and `eden_ld:damage_reduction`: use **`add_value`**.

---

## Localization & Translation

Every player-facing string is a translation key in `assets/yggdrasil_origins/lang/`:
- Ships complete **English (`en_us.json`)** and **Ukrainian (`uk_ua.json`)** translations (**2,062 keys each**, enforced at 100% parity by `checkOrigins`).
- Custom datapack namespaces resolve automatically:
  - `origin.<namespace>.<id>.name` / `.description` / `.gives` / `.pays`
  - `power.<namespace>.<id>.name` / `.description`
  - `layer.<namespace>.<id>.name`
  - `skin.<namespace>.<skin_id>` (or explicit `"name_key"` in skin JSON)
  - `gui.yggdrasil_origins.cond.<tag>` (condition pill badges)
- All Java code, comments, logs, config docs, and documentation are maintained in **English**.

---

## Project Layout, Validation & Release Building

```text
src/main/java/org/origins_yggdrasil/yggdrasil_origins/
  YggdrasilOrigins.java               Entrypoint, commands, reload/shutdown lifecycle, damage hooks
  YggdrasilOriginsConfig.java         Complete 39-option feature-toggle & modpack-author config
  api/YggdrasilOriginsApi.java        Public Java facade for third-party Fabric mods
  api/YggdrasilEvents.java            Fabric Event hooks (origin, power, skin & reload lifecycle)
  api/YggdrasilPowerRegistry.java     Custom JSON power type, condition & action registries
  clazz/ClassRegistry.java            Stack-merging loader for powers, origins, layers & skins
  clazz/ClassManager.java             Selection state, syncing, onboarding flow & grace ward
  clazz/PowerSense.java               Automatic gain/cost polarity & condition badge classifier
  power/{PowerEngine,Actions,Conditions,DamageConditions,PowerState,HudSync,ClientFlags}.java
  visual/{CosmeticSlot,SkinCatalog,SkinCommands,SkinStorage,SkinUnlocks,StyleManager,Visual*}.java
  item/{YggItems,ClassOrbItem,SkinScrollItem,SkinGrantFunction,WardItems}.java
  net/YggPackets.java                 S2C (Sync, Skins, Visuals, Hud, Open, Customise) & C2S packets
  mixin/*.java                        Vanilla-only physics, fluid, combat, food & hitbox mixins

src/client/java/org/origins_yggdrasil/yggdrasil_origins/
  client/{YggdrasilOriginsClient,ClientClasses,ClientHud,ClientVisuals,ClassScreenKey,VisualToggle,PreviewCommands}.java
  client/gui/{ClassSelectScreen,CustomiseScreen,GuiIcons,UiSounds,YggButton}.java
  client/render/{CustomVisualModels,VisualParts*,FirstPersonParts,AmbientParticles}.java
  mixin/client/*.java                 Client-side lava swim/sight, night vision, glow, scale & hand mixins
```

### Build, Content Scaffolding & Release Checklist
```bash
# Full release build + automated data, skin catalog & translation verification (checkOrigins)
# Produces remapped mod jar + sources jar in build/libs/
./gradlew build

# Publish mod jar + sources jar to ~/.m2 for local addon development
./gradlew publishToMavenLocal

# Launch development client or dedicated server
./gradlew runClient
./gradlew runServer

# Content scaffolding & attribute scanning
./gradlew newOrigin    -Pid=paladin -Picon=minecraft:shield -Pimpact=2 -Ppowers=oath,bulwark
./gradlew newPower     -Pid=paladin_smite -Porigin=paladin
./gradlew removeOrigin -Pid=paladin
./gradlew scanAttributes -PmodsDir=/path/to/mods
```

`./gradlew checkOrigins` and `./gradlew test` (JUnit 5) run automatically during `build` and validate:
1. Strict JSON syntax across all resources in `src/main/resources/`.
2. Selection layer ↔ origin ↔ power cross-references and `"requires"` targets.
3. Attribute IDs against `gradle/known_attributes.txt` and mod-owned tags.
4. `skins_catalog.json` integrity (duplicate IDs, origin links, rarity tiers, valid slots, skin translation keys, matching `assets/yggdrasil_origins/visual_parts/<id>.json` models, and every referenced texture & glow texture file).
5. **100% translation key parity** across every shipped language file (`en_us.json`, `uk_ua.json`, etc.).
6. Automated JUnit 5 core tests (`src/test/java/.../YggdrasilCoreTest.java`) covering `SkinCatalog`, `SkinUnlocks`, `VisualStyle`, `PowerSense`, `YggdrasilPowerRegistry`, offline `SkinStorage`, and ZIP backups.
7. Java compiles strictly with `-Xlint:all -Xlint:-processing -Xlint:-serial` (zero warnings tolerated).
