# Changelog

All notable changes to Yggdrasil Origins. Dates are the release date, newest first.

## 1.9.0 — 2026-12-07

### Origins rebalanced: health in percent, every ability passive, the Lich

- **Health is a percentage now.** Every origin's and path's health bonus or cost scales the
  player's own health, gear included (+40%, -15%, ...), instead of a flat few points that meant
  nothing next to RPG armour. An origin and its path together never take more than 30%. Heals and
  shields from powers are shares of max health too.
- **No more active abilities.** Plague Breath, Frost Breath and Moon Howl now burst out on a melee
  hit; Sanctuary, Clam Up and Spirit Step rise on their own when you are hit at low health. Each
  keeps its cooldown bar.
- **Nothing asks you to stand on a block.** The Lisovyk's quiet step, Green Whisper, Rootbound and
  the Stonecaller work everywhere. Green Whisper gained a regeneration when badly hurt, Rootbound
  roots that slow melee attackers.
- **New Undead path: the Lich.** Spell vampirism +18% and all spell power +5%, for no weapon
  lifesteal, -20% healing received and -10% movement speed.
- **The Undead minion** has 10% of its owner's health and hits for half the owner's damage,
  physical or spell power, whichever is stronger. It fights only the owner's foes, never the owner
  or their allies, and crumbles when its foe or owner is gone.
- **Paths reworked:** Fireblood burns everyone around the attacker (mobs up to 1300 HP);
  Pyromancer and Emberguard work without being on fire (the Blazing are fire-immune and never
  were); Levy needs another Human nearby, and its alone penalty is halved; Adept's opening spell
  is twice as strong, for -10% speed and -50% warrior weapon damage; Survivor regenerates 3% a
  second when fed; the Runesmith's runes count every third hit reliably and give 14% of max
  health as a shield; Venomstring pays in speed; Woodwise gained speed out of combat and stronger
  arrows. Reaper heals for 7% of the damage.
- **Lighter tuning** of the Orc, Dragonborn, Tiefling, Werewolf pack, Sylph storm (now any rain)
  and Undine pearl (rain counts as water) paths.
- **The Gnome is called the Dwarf** in Ukrainian too.
- **Wardrobe showcase:** arrows on the stage turn to the previous or next origin's skins.

### Fixes

- **Absorption shields from powers work again.** Since Minecraft 1.20.2 absorption is capped by
  Max Absorption, which is 0 without the Absorption effect, so the Half-Giant's Second Wind,
  the Runesmith's runes and Sanctuary gave nothing. A shield now makes room for itself and gives
  it back as it is used up.
- A power whose flat bonus became a percentage is updated on players already online.

## 1.8.0 — 2026-12-06

### Wardrobe Scrolls: opened, written, previewed, guarded

- **A random scroll is opened, not read.** Using it rolls what it holds and turns it into the
  scroll of exactly that skin or piece, which can be read, kept or traded. Chat says what it held,
  with a **[Show skin]** link.
- **Players write their own skins onto scrolls.** A blank scroll (2 paper, an ink sac, a gold
  nugget) opens a writer: every skin you own, by origin, with a search, a turning preview and the
  choice of the whole set or one piece. The skin leaves your wardrobe and lives on the scroll,
  which says who wrote it and when. Pressing Write twice is needed; survival only.
- **Preview before reading:** hold `H` over a scroll in any inventory or chest, or with one in
  hand. A skin of your origin opens your wardrobe on it; any other opens a look-only showcase of
  that origin's wardrobe, and Esc goes back to the chest.
- **Unlock messages link to the skin**, not to the wardrobe: the link opens the wardrobe on the
  set or piece that was just unlocked.
- **Scroll Guard.** Every scroll gets a signed seal and the server keeps a ledger of them
  (`yggdrasil_skins/scrolls/`): a batch never gives a skin more often than it was made, copies are
  counted while they sit in inventories, forged seals cannot be read, and crashes neither repeat a
  reading nor eat a written skin. Stacks of the same scroll from different batches merge into one.
  Admins get alerts in chat and `/ygg scrolls` (info, check, alerts, suspects, scan, void, freeze,
  template). A refused scroll shows its seal code for the player to give an admin, and losing
  `secret.key` never locks honest scrolls. See the README, "Scroll Guard".
- **Mind the seal when trading:** scrolls of different batches are different items to other mods:
  they do not stack in chests or storage until a player carries them, and exact-matching shops
  (Economy_LD) take one batch per listing. Quest rewards and unlimited admin-shop offers need an
  unsealed scroll (`/ygg scrolls template`).
- **Shoulder Roots and Deer Antlers (Lisovyk):** the roots sat inside the body and could hardly be
  seen. They now lie over the shoulders, hang down the chest and back and curl over the arms.

## 1.7.1 — 2026-12-06

### Shield bonuses at +5% at most

- **A shield now gives an origin and its path +5% at most, together.** That counts the Shield
  Bonus attribute (extra damage while a shield is held) and everything that only works with a
  shield in hand. Before this, a Berehynia Shieldguard got +50% from a shield, a Zaliznyak +45%
  and an Amberborn of the Wall +43%. A new test fails the build if any pair goes over.
- The big shield bonuses on base powers are gone: Zaliznyak's Iron Hide (+35%), Berehynia's Oath
  (+24%), Amberborn's Amber Plate (+20%) and Vodianyk's Polearms (+15%). Their other bonuses
  stay.
- **Shield Wall** gives +5% weapon damage with a shield to Orc, Dwarf, Horyn, Half-Giant,
  Zaliznyak and Dragonborn (was +5–10%). Berehynia, Amberborn and Vodianyk get +3% from it,
  because their shield paths add the other +2%.
- Shield paths: The Wall, Deep Shell and Guard's Shield give shield bonus +2% (was +15%, +15%
  and +10%). Guard's Shield keeps its tenacity +8% as a new power of its own, **Unyielding**,
  which works without a shield too.

## 1.7.0 — 2026-12-06

### Damage reduction instead of armour

- **The server has no vanilla armour.** RPG armour gives Eden's damage reduction: up to 80% for
  the best set, 90% with everything a player can stack. Origins and paths now give
  `eden_ld:damage_reduction` as well, never vanilla armour points.
- **An origin and its path add at most 5% together**, counted as if every condition held at
  once. A new test fails the build if any pair goes over, and another if a power still gives
  vanilla armour.
- Origins: Orc 4% (was armour +5), Dragonborn 4%, Amberborn 3%, Zaliznyak 3%, Lisovyk 3%,
  Dwarf 2%, Horyn 2% (+1% crouched), Angel-Blooded 1%. Penalties: Undead, Molfar, Rusalka and
  Vodianyk -2%; Elf, Halfling and Mavka -1%; Berehynia -3% in darkness.
- Paths: The Wall +2%, Bulwark +2% standing still, Forgehand +2%, Oreseeker +2% underground,
  Rootbound +2% on soil, Emberguard +3% while burning, Deep Shell +3%, Pearl Shell +3% under
  water, Levy and Bond +2% with another player near. Penalties: Stonecaller -3%, Furnace -2%,
  Green Whisper -2% in the open, Current -2%, Molt -1%.

### Spells

- Soul, nature and lightning have almost no spells in the RPG Series, so bonuses there did
  close to nothing. They move to schools with real spells:
  - **Undead**: frost +12% (was soul), and at night frost +6%.
  - **Mara**: arcane +18% (was arcane and soul +15%).
  - **Lisovyk**: earth +16% and healing +8% (was earth +14%, nature +12%).
  - **Horyn**: Verdant gives healing received +8% (was nature +5%).
  - **Povitrulia**: Spark gives spell critical chance +5% (was lightning +13%). Windlens and
    Heart of the Storm give spell crit +2% and +3% instead of lightning.
  - **Angel-Blooded** loses its soul +5%.
  - **Berehynia**: Alien Dark costs arcane -35%. Its soul -55% cost nothing.

### Paths: each one with a mechanic of its own

Paths that were only numbers are rebuilt. Ids stay the same, so every chosen path stays chosen.
Six paths now have an ability on the active key (`\`); nobody has more than one.

- **Undead / Reaper**: creatures below 50% health also glow for him through walls.
- **Undead / Plaguebearer**: **Plague Breath** on the key: a 70° cone, 2 magic damage,
  Poison II, Weakness and Hunger for 6 s, every 20 s. The rogue and axe penalty is -12% (was -18%).
- **Elf / Woodwise**: +18% damage to undead and arthropods, arrows included. Costs 4 HP and
  10% tenacity.
- **Elf / Venomstring**: arrows deal +15% to poisoned targets; poison chance +10%. Costs 3 HP.
- **Blazing / Crown of Flame**: +15% damage to burning targets, and burning chance +12%.
- **Blazing / Pyromancer**: costs 6 HP (was 8).
- **Horyn / Stonecaller**: standing on stone, earth +14% and spell haste +10%.
- **Kharakternyk / Momentum**: hits fill a Tempo bar (0–5) that drains out of combat. At 2:
  attack speed +6%, movement +5%. At 5: another +6% attack speed, knuckles +8%, evasion +4%.
  Costs 3 HP (was 5).
- **Dwarf / Forgehand**: hammer and mace hits have a 25% chance to stagger (Slowness III and
  Weakness, 1.5 s).
- **Berehynia / Lightbearer**: with a lantern in the off hand, healing +18%, healing received
  +10%, movement +4%, and darkness no longer weakens her.
- **Berehynia / Guard's Shield**: with a shield, whoever hits her gets Weakness for 4 s.
- **Serpentfolk / Molt**: hit below 40% health, he sheds his skin: harmful effects cleared,
  4 HP back, Speed II for 4 s. Once every 90 s.
- **Serpentfolk / Venom Glands**: a 20% chance on hit to poison and slow.
- **Half-Giant / Giant's Stride**: walks up full blocks; at a sprint, more attack knockback,
  knockback resistance and warrior weapon damage +6%.
- **Molfar / Spirit Walk** (was Tide): **Spirit Step** on the key: a jump to a nearby spot with
  Invisibility and Speed for 4 s, every 40 s. Costs 2 HP and 8% magic resistance.
- **Angel-Blooded / Warden**: **Sanctuary** on the key: clears curses, 6 absorption,
  Regeneration II for 4 s, every 60 s. Healing +8%; costs 4 HP (was 6).
- **Mavka / Second Voice**: 15% of hits and spells ring again for 35% of their damage as magic.
  Arcane +5%; costs 4 HP and 10% wand damage.
- **Halfling / Slinger**: +25% projectile damage to targets at 95% health or more.
- **Vodianyk / Deep Shell**: **Clam Up** on the key: Resistance II and Slowness II for 4 s,
  every 45 s.
- **Vodianyk / Ice Wake**: **Frost Breath** on the key: a 50° cone, 3 freezing damage,
  Slowness II for 3 s, every 16 s. Frost +4%, tenacity +8%.
- **Rusalka / Current**: a hit gives Speed II for 2.5 s. Costs 6 HP (was 8).
- **Amberborn / Amber Trap** (was Resin Set): whoever hits him gets Slowness II for 2.5 s.
- **Lisovyk / Rootbound**: on grass, dirt, moss or mud, damage reduction +2% and knockback
  resistance; out of combat there, 1 HP every 3 s.
- **Mara / The Shroud**: +35% damage while invisible — the first strike from the dark.

### New paths

- **Orc / Berserker**: Rage (0–6) grows with every hit dealt and taken. At 3: attack speed +6%,
  movement +5%, but damage taken +8%. At 6: warrior weapon damage +10%, lifesteal +6%.
- **Zaliznyak / Juggernaut**: at a sprint, damage taken -12%, knockback resistance +30%, attack
  knockback +0.8 and warrior weapon damage +8%. Gets hungry 30% faster.
- **Mara / Nightmare**: a 20% chance on hit to fill the target with dread: Weakness, Slowness
  and Darkness for 3 s. Gets hungry 25% faster.
- **Human / Adept**: after 8 s out of combat, all spell power +12% for the opening spell; spell
  haste +5%. Costs 2 HP and 10% warrior weapon damage.
- **Human / Survivor**: food feeds 20% more; well fed, healing received +12% and tenacity +10%;
  starving, slower steps and swings.
- **Werewolf / Lone Wolf**: **Moon Howl** on the key, at night only: Strength and Speed for 8 s,
  every 90 s. With no other player within 24 blocks, crit chance +4% and rogue weapon damage +6%.
  Costs 2 HP and 10% healing received.
- **Dwarf / Runesmith**: each hit taken lights a rune; the third makes them flare into 5
  absorption. Earth +10%. Digs 15% slower.

### Fixes

- **Levy** counted the player himself as the player nearby: its bonus was always on and its
  penalty never applied. It now counts other players only.

## 1.6.0 — 2026-12-06

### Balance

- **One weapon, one bonus.** An origin and its path no longer give the same weapon two
  different damage bonuses, or two penalties, that multiply each other. The Orc's warrior
  weapon and axe bonuses both landed on double axes; the Zaliznyak's claymore bonus stacked on
  its warrior bonus; the Half-Giant's claymores and maces took three at once. Now each weapon
  takes at most one class or weapon-type bonus from an origin and its path together.
  - A new test fails the build if two of them ever meet on one weapon again.
- **Every origin is measured against the RPG Series gear in the pack**, where one armour piece
  gives +5–15% to a class weapon or a spell school. The strongest melee origins come down; the
  weakest casters, healers and rogues come up. Three origins get a new conditional power.

#### Heavy melee

- **Orc**: warrior weapon damage +25% (was +37%, and the +12% to axes is gone). Bloodlust
  starts below 35% health (was 20%) and gives +12% warrior weapon damage (was +10%).
- **Zaliznyak**: warrior weapon damage +22% (was +29%, plus +29% claymores and +19% axes,
  both gone). Armor piercing +20% (was +16%).
- **Half-Giant**: warrior weapon and hammer damage +20%, spears +12%. These replace eight
  overlapping bonuses of +11–13%.
- **Dwarf**: axe and hammer damage +20% (was axes +18%, warrior weapons and hammers +15%).
  - The Forgehand path gives maces +12% and hammers +8% (was +12% each).
- **Horyn**: hammers +20% (was +23%), warrior weapons +16% (was +19%).
- **Amberborn**: paladin weapon damage +20% (was +16%, plus +14% to maces). With a shield it
  gives +8% (was +10%).
- **Berehynia**: paladin weapon damage +18% (was +17%, plus +17% maces and +13% claymores).
  With a shield it gives +8% (was +9%). Healing spell power +15% (was +13%).
  - The Lightbearer path costs 12% paladin weapon damage instead of 20% warrior weapon damage.
- **Dragonborn**: fire spell power +12% (was +5%), plus a new +8% to warrior weapon damage;
  +8 HP (was +11).

#### Rogues

- **Werewolf**: Claws give +15% rogue weapon and knuckles damage (was +3% daggers).
  - At night it gets +8% rogue weapon damage (was +5%); in direct sun it loses 12% (was 23%).
  - Healing received -15% (was -23%).
- **Undead**: rogue weapon damage +15% and axes +8% (was sickles +6.5%, rogue weapons +5%,
  axes +4.5%). Soul spell power +12% (was +5%). Healing received -35% (was -49%); armor -2
  (was -3).
  - New, **Hour of the Dead**: at night, +8% rogue weapon damage, +6% soul spell power and
    +5% movement speed.
  - The Plaguebearer path no longer takes a separate sickle penalty on top of the rogue one.
- **Serpentfolk**: rogue weapon damage +14% (was +5%, plus +5% daggers); -8 HP (was -12).
  - New, **Sun-Warmed**: in direct sunlight, +6% attack speed and spell haste.
  - The Venom Glands path gives +5% rogue weapon damage instead of daggers.
- **Mara**: arcane and soul spell power +15% (was +8% and +5%), daggers +8% (was +5%).
  - Out of the sun she gets arcane +6% (was +2%); in direct sun she loses 25% (was 50%).

#### Ranged

- **Elf**: ranged damage +15% (was +12%), ranged haste +7% (was +6%); -6 HP (was -9).
  - The heavy-weapon penalty is warrior weapons -30% and hammers -35%. It was four
    overlapping penalties of up to -45%.
- **Halfling**: ranged damage +12% (was +7%), daggers +10% (was +5%); tenacity +15% (was +23%).
  - The big-weapon penalty is warrior weapons -27% and hammers -30%.
- **Povitrulia**: air and lightning spell power +13% (was +5%), ranged damage +10% (was +6%).
  - The heavy-iron penalty is warrior weapons -30% and hammers -36%.
- **Vodianyk**: spears +18% (was +10%), glaives +15% (was +8%), frost +12% (was +8%), water
  +10% (was +5%). -2 HP (was -4); on land movement speed -12% (was -18%).
  - New, **Tidal Strike**: in water or in the rain, +10% spear and glaive damage and +6%
    frost spell power.

#### Casters and healers

- **Blazing**: fire spell power +15% (was +4%).
  - The Pyromancer path gives +10% while burning or in the Nether (was +5%).
- **Tiefling**: arcane +12% (was +6%), fire +10% (was +5%), knuckles +18% (was +20%).
- **Kharakternyk**: knuckles +25% (was +30%).
- **Mavka**: healing spell power +18% (was +14%), arcane +8% (was +3%).
  - The steel penalty is warrior weapons -25% and hammers -30%.
- **Lisovyk**: earth +14% (was +8%), nature +12% (was +5%), axes +16% (was +14%).
  - The separate claymore penalty is gone; the paladin weapon penalty already covers claymores.
- **Molfar**: healing spell power +20% (was +16%); in direct sun it loses 35% (was 65%).
  -4 HP and armor -2 (was -6 and -3).
- **Rusalka**: water spell power +15% (was +8%). Out of water, spell haste -10% and healing
  -8% (was -18% and -15%).
- **Angel-Blooded**: healing spell power +28% (was +31%), spell haste -15% (was -25%).
  - The weapon penalty of -21% now hits warrior weapons, hammers, rogue weapons, axes and
    spears once each.
  - The Warden path gives healing +15% (was +20%).

## 1.5.0 — 2026-12-05

### Wardrobe

- **A palette instead of a fixed set of colours.** The Colours tab now has three sliders, hue,
  saturation and brightness, so any colour can be picked for origin parts and skins; each bar
  shows what it would give with the other two as they stand. The colour worn is shown with its
  `#RRGGBB` code, `×` still gives back the default colours, and the origin's own colours stay
  above the palette.
  - The preview follows the slider while it is pulled, and one pull is one undo step.
  - The dice pick from any colour too, not only from the old set.

## 1.4.0 — 2026-12-04

### Balance

- **No more extra rolls.** Every origin rolls once between recharges now; the +1 roll is gone
  from Halfling (Nimble), Sylph (Elusive), Vortan (Flow) and Cantharis (Tempo).
  - Vortan's Ironshirt path loses its -1 roll with it, so an Ironshirt Vortan keeps the one
    roll he had; the path still costs 6% movement speed. Amberborn's Wall path still has no
    rolls at all.
- **Roll distance bonuses are a third of what they were**, rounded down; roll distance
  penalties and roll cooldowns stay as they were.
  - Sylph (Elusive) +7% (was +21%), Vortan (Flow) +7% (was +21%), Halfling (Nimble) +6%
    (was +19%), Angel (Grace) +5% (was +15%), Undine's Current path +4% (was +14%), Elf's
    Woodwise path +4% (was +12%), Elf (Agile Roll) +3% (was +11%).

## 1.3.1 — 2026-12-04

### Fixes

- **The hide-armour button no longer shows through tooltips.** Its little chestplate and red
  cross next to the player picture were drawn above the item tooltip layer, so they showed
  through any tooltip that covered them. They now sit under tooltips and under the item held
  on the cursor.

## 1.3.0 — 2026-12-04

### Balance

- **Archers hit softer.** Every archery bonus is divided by 1.5, rounded down; archery
  penalties stay as they were.
  - Elf: Marksman ranged damage +12% (was +19%), ranged haste +6% (was +10%); Finesse archer
    melee damage +9% (was +14%, rogue weapon damage stays +14%).
  - Cold Head (elf): Steady Aim ranged damage +13% (was +20%), ranged haste +6% (was +10%).
  - Woodwise (elf): Forest Step ranged damage +6% (was +9%).
  - Halfling: Sling ranged damage +7% (was +11%). Slinger: True Sling ranged damage +6% (was
    +10%), critical chance +3% (was +5%).
  - Sylph: Storm Magic ranged damage +6% (was +10%), arrow velocity +8% (was +13%). Windlens:
    Aloft arrow velocity +9% (was +14%). Storm Heart: Storm Surge arrow velocity +10% (was +15%).
  - Momentum (vortan): Tempo bow haste +5% (was +8%).

### Wardrobe

- **Random scrolls for admins.** A **Scrolls** button beside the filters opens a menu with a
  random whole skin or a random piece of your origin, of any origin, of Legendary and of each
  rarity. Hover a button to see what that scroll gives.
- **Right-click** a card's scroll button for a random piece of that skin; a left click still
  gives the whole skin, or the slot's piece.
- The **Wardrobe Scrolls** creative tab adds random skins and random pieces for each origin,
  Legendary and each rarity, and a random-piece scroll after every skin that comes in pieces.

## 1.2.0 — 2026-12-04

### Wardrobe

- **A picked colour is the colour you get.** Painting a standard part no longer mixes the colour
  into the part's own (a cyan earring painted red used to turn almost black): every pixel keeps
  its brightness and takes the chosen colour, and each part is measured on its own, so light
  parts and dark ones alike come out in that colour.
- **Take a slot off.** Every slot (head, torso, back, each arm) has a **Take off** card: that
  slot shows your own skin, without your origin's parts, while the other slots stay as they
  are. Full Sets has **Take all off**. Your origin's body size stays.
- **Scrolls for admins.** Players at `admin_permission_level` see a scroll button at the end of
  each skin card: a click puts that skin's Wardrobe Scroll in their inventory — the whole skin
  in Full Sets, that piece in a slot. The server checks the rights itself.
- **A creative tab of Wardrobe Scrolls**: the random scrolls, then for every origin a random
  skin of it and each of its skins whole, datapack skins included.

## 1.1.0 — 2026-12-04

Everything since 1.0.0. Minecraft 1.21.1, Fabric.

### Content

- **25 origins and 51 paths**, 335 abilities. Umbral (Nichnytsia) was removed outright, with
  its three paths and every ability behind them.
- **Tiefling lava mastery**: Tiefling now walks cleanly on lava (`tiefling_lava_walker`, hold Shift to dive) and swims in full 3D through lava with lava immunity and clear lava vision (`tiefling_lava_born`).
- **The Beaten Track** (human) is no longer tied to the block underfoot: trodden ground around
  the player stacks three times — a trail, a road, a paved street — up to +9% movement speed
  and +12% roll distance. Raw stone and andesite left the road tag, so a cave is not a road.
- **The pack** (werewolf) reads at a glance: the leader gains +3% rogue and +4% warrior weapon
  damage per pack member within 20 blocks, three at most; a follower sees their leader out to
  30 blocks. The leader's lone-beast penalty is half what it was.
- **The mara**: Waking Dread gives +5% dagger damage, down from +12%. Unseen works in dusk as well as darkness (light 7 or lower, was 3 or lower, which open night never reaches), and after she hits or is hit she cannot vanish for 30 seconds.
- **Trodden Road** (human path) is gone; Levy is the human's only path.
- **Mermaid Ring** (mara path) is gone; Veil is the mara's only path.
- **The serpentfolk**: Serpent Blood gives +5% rogue weapon and dagger damage, down from +11%.
- **The werewolf**: Night Hunter works by night only (wherever he stands) and is small: +10% movement speed, +3% crit chance, +5% rogue weapon damage, no warrior bonus. Claws give +3% dagger damage, down from +32%. By day in shade neither Night Hunter nor Sun-Weary applies.
- **The dragonborn**: Dragon Scales give +4 armor, down from +8.
- **The halfling**: Sling gives +5% dagger damage, down from +14%.
- **Shieldbreaker** (orc path) is gone; Bloodscent is the orc's only path.
- **Bloodscent** (orc) has no visual at all: instead of making the wounded glow through walls,
  a wounded creature within 10 blocks gives the orc +5% movement speed and +6% warrior weapon
  damage.
- **The vortan fights with Forcemaster knuckles.** Knuckles count as swords in that mod, so Dead Steel used to cut his damage by 46% with them; knuckles are now exempt. Empty Palm became Fist in Iron (+10% movement speed with knuckles in hand; the flat +4.5 unarmed damage is gone), Fists became Knuckles, and Iron Shirt holds with knuckles as well as with empty hands.
- **Bloodscent** (orc): the scent and Finish the Bloodied trigger below 10% health instead of 50%, and Finish the Bloodied gives +5% damage, down from +15%.
- **The orc**: Bloodlust starts below 20% health instead of 50% and gives +10% lifesteal and +10% warrior weapon damage, down from +49% and +37%.
- **Moon paths** (lunaris): Alone (Bond) is -1.5 hearts and Low Water (Tide) -0.5 hearts instead of +18% and +8% damage taken.
- **The vortan**: Fists give +5% attack speed, down from +13%, and the description now shows the real +30% knuckles damage. No attack-speed bonus goes above +8%.
- **Iron Burden** (ferrine path) is gone; Retribution is the ferrine's only path.
- **Retribution** (ferrine): Anvil is -4 hearts, up from -0.5; Retribution Spikes now deal 3% of his own max health per hit instead of 3% of the damage taken.
- **The sylph**: No Sky Above slows her by 10% instead of cutting air spell power by 25%.
- **Stonecaller** (geonite): Heart of the Rock gives +8% earth spell power, up from +5%.
- **The geonite** no longer sees through lava (Glow of the Rock is gone), and Unyielding reflects 5% of damage, down from 13%.
- **The dwarf** no longer sees through lava; Eyes for the Deep is gone. **Forgehand** now costs
  -10% movement speed, up from -8%.
- **Oreseeker** (dwarf) no longer stacks more digging on a race that already digs fast. Under
  stone he gets +8% movement speed, +15% axe damage and +2 armor, mirroring what the open sky
  takes from him; the new Ore Sense gives +25% block break speed with ore within 5 blocks.
- **The elf's Finesse** no longer boosts daggers; rogue weapon and archer melee damage stay +14%.
- **Fragility costs hearts, not damage taken.** The 25 always-on penalties that raised damage
  taken now lower max health instead, by the same effective amount: +X% damage taken became
  20 × X / (1 + X) health, rounded to the half heart, at least half a heart. Penalties that only
  apply under a condition (sun, snow, sprinting, the Nether, after a hit) still raise damage taken,
  so a condition switching on does not strip hearts.
- **One heart penalty per origin.** Elf, halfling and tiefling each had two abilities taking hearts;
  each now has one. Bodily Vulnerability is folded into the elf's Frail Frame (-4.5 hearts),
  Easily Thrown gives its hearts to Small Stature (-2.5) and Cursed Flesh to Demonic Blood (-1.5).
- **Venomstring** (elf) now has a cost: Thin String, -8% ranged damage. Light Hand is +3% rogue
  weapon damage, down from +6%.
- **Second Voice** (cantharis): Strained Voice is -3 hearts, up from -1.5.
- **Swarm Sense** (cantharis): Alone no longer cuts warrior damage; it slows by 10% instead of 5%.
- **Current** (undine): Thin Blood is -4 hearts and -2 armor, up from -2 hearts.
- **Potions answer conditional debuffs.** A potion now switches off a debuff that hangs on the surroundings, without granting the matching bonus: Water Breathing for undine Out of Element, Drying Out (renamed from the second "Evaporation") and Pearl Out of Water, and for the blazing, dwarf and ferrine water weaknesses; Invisibility for the sun debuffs of lunaris, mara, werewolf and Tide; Night Vision for aurelite Light Starved and Dawnsong After Dark; Slow Falling for sylph No Sky Above.
- **The aurelite**: Light Starved slows by 10% and cuts paladin damage by 6% (the data had -95% on paladin damage and -6% on speed, the reverse of its description). Sun-Weary's description now lists the numbers the data uses.
- **Pyromancer** (blazing): Kindling is -4 hearts and no longer takes armor.
- **Second Wind** (half-giant) no longer takes the roll away: Heavy Roll gives -15% roll distance
  and +30% roll recharge instead.
- **The undead**: Scythe and Guard is gone, Grave Reaper is halved (sickle +6.5%, rogue weapon +5%,
  axe +4.5%), and the new Stale Blood halves how long beneficial potions last on him, Fire
  Resistance included. Fire Resistance still switches Sunburn off entirely while it lasts.
- **Reaper** (undead): Harvest heals 10% of the damage the hit dealt instead of half a heart,
  and Dull Scythe became Withered, -3 hearts instead of -15% damage to healthy targets. The
  `heal` action takes `fraction_of_damage` for this.
- **No ability undoes another.** The angel gave +2 hearts and took 2.5; the orc gave 3.5 and took 2.
  Each now has one value, and it is a gain: the angel's Blessing is +2 hearts and the orc's Deep
  Reserves +4, while Mortal Frame and No Retreat no longer take hearts at all.

### Localization

- **One word for one thing, in both languages.** The skin screen is the **Wardrobe** / **Гардероб**
  everywhere (no more "Customisation" / "Кастомізація" beside it); a skin is a **set** / **сет**
  made of **pieces** / **частини**, and what you wear is your **look** / **образ** - a set was
  also called an outfit, a look or a "повний образ" before. Admin messages **grant** and
  **revoke** (видати / забрати): in Ukrainian "зняти" meant both taking a set off and taking it
  away from a player. "Раси" became "походження", "Довідник" became "Енциклопедія".
- **Ukrainian skin names are names.** 150 of them were descriptions ("Класичні серафимські крила
  й золотий німб" for "Classic Seraph") that ran out of their cards; they now match the English
  names ("Класичний серафим").
- **Ward items say what they do**: the gem and the draught now point at the weaknesses that
  mention a ward, instead of a "racial curse" that "weakens".
- **English reads as en_us**: American spelling throughout (armor, color, gray, traveler - 72
  descriptions already said "armor"), real dashes, no French quotes; Ukrainian uses one
  apostrophe (ʼ) and the informal "ти" everywhere, as the rest of the file does.
- **Search ignores apostrophes**: "здоров'я" typed on a keyboard now finds "здоровʼя", in the
  picker and in the Wardrobe alike.
- **The Wardrobe Scroll's tooltip reads plainly.** A random scroll says you get one of the
  pieces or skins listed below and how many there are, instead of "pieces to pick from" (you
  pick nothing: it is random). Its filters say what they do ("Only these origins", "Never
  gives"), Ukrainian calls rarity "рідкість" as the Wardrobe does, and the advanced tooltip
  (F3+H) shows the filters as the scroll's data names them (`rarity=epic`) instead of a raw dump.
- **The last "ви" is gone**: the hide-armor button, the dragonborn's breath and the
  no-active-ability message say "ти" like everything else, and every Ukrainian apostrophe is ʼ.
- Numbers in every ability and origin text are untouched; the pass checked each changed line.

### Controls

- **The active ability key moved from `R` to `\`.** Nothing of the mod is bound to `R` any
  more. The binding was renamed with it (`key.yggdrasil_origins.active_ability`), so a player who
  had it on `R` gets `\` too instead of keeping the old key; it can be changed in Controls.

### Picker

- **The encyclopedia lists the paths of one origin.** Its paths page used to list every path of
  every origin; it now lists the paths of the origin selected among the origins (and the paths
  any origin can take), and its heading names that origin. It opens on the player's own
  origin, and going back to the origins selects the one whose paths were shown. Choosing a
  path in the picker is unchanged.
- **"My Origin" opens with `I`, not `L`.** `L` is vanilla's Advancements key, and vanilla hands a
  key to one mapping only: depending on the modpack, either the advancements or this screen
  silently never opened. Players who already saved `L` keep it until they change it in Controls.
  `/ygg help` and the "already chosen" message now name the key each player actually bound.
- **The key that opens a screen closes it again**, as the inventory key does: `I` closes My
  Origin and the encyclopedia, `K` the wardrobe opened on its own (never the onboarding step).
- **A click outside the search box hands the keys back to the screen**: with the box still
  focused, `F`, `R`, `Space` and `K` went on typing into it instead of turning the portrait,
  rolling a random pick or opening the wardrobe. `Home` and `End` jump to the first and last row.
- **The key hint under the panels is cut cleanly** on a narrow window instead of running off the
  edge of the screen.
- **The path step names the origin plainly**: the header reads "Path for the origin Ferrine" instead of "Path · Ferrine", which looked like the path was called Ferrine.
- **Ability texts read like a card.** The effect comes first with every number drawn bright, and
  the flavour line follows it in italics and quotes, a size smaller and in a muted shade of the
  ability's colour - on the same line when it fits, wrapping below when it does not. In the lang
  files the flavour is whatever follows the last `\n` of a description; 246 abilities have one.

### Looks

- **Hide armour, for your eyes only.** A small button in the bottom-right corner of the player
  picture in the inventory (and in the creative inventory tab) cycles three modes on click:
  armour hidden on every player, you included; hidden on you only; shown again. The tooltip
  says which mode is on and what the next click does; `/ygghidearmor all|self|off` does the
  same, and the choice is kept in the client config (`hide_armor`).
  - Only this client draws differently: nothing is sent to the server or to other players.
  - Only armour goes: origin parts and skins, elytras, heads and pumpkins stay, and race parts
    a helmet or chestplate would cover show again while it is hidden.
  - Modded armour goes too: the 3D armour of the RPG series (armour model API), GeckoLib,
    AzureLib Armor and Fabric armour renderers is drawn inside the vanilla armour layer that is
    skipped, and armour layers of their own (Create's backtank) are skipped as well.
  - Only players in the world lose their armour: armour stands, target dummies, mannequins,
    NPCs and mobs keep theirs, and so do the wardrobe mannequin and the player previews of
    other mods.
- **Race parts over armour.** Horns, ears, tails, wings, fins, crests, halos and other parts that
  stick out are drawn over a helmet, a chestplate, a carved pumpkin or a skull; hair, headbands and
  small details stay hidden under them. They are drawn after the armour layer, so what lies inside
  the helmet stays hidden.
  - Blockbench parts take `"over_armor": true|false` per group, next to `hidden_by`. Without it,
    the group name decides (`horn_left`, `tail`, `elf_ear_right` stick out; `hair_tuft`,
    `headband_tails` do not).
  - Each player picks with the client setting `partsOverArmor`: `all`, `allowed` (default) or
    `none`, or with `/yggarmorparts all|allowed|none`.
  - The same rule applies in first person and in the wardrobe preview with iron armour on.
- **Customisation is colours only.** Players pick the colour of each element they wear and
  nothing else. The full editor is kept in the tree, behind `VisualStyle.TRIM_ENABLED`, and
  every other setting is dropped wherever a look is read — so a look saved while it was on,
  or sent by a changed client, cannot move an element.
- **Elements sit on the body.** Nine of them hovered a fraction above the skin, which read in
  game as a plate floating off a shoulder; all of them now reach into it. Elements armour does
  not take off stand clear of the armour shell, and worn pieces — bracer, armband, shoulder
  plates — are taken off by it instead.
- **Nothing is washed out by clouds.** The lit passes wrote colour but no depth, so clouds,
  drawn after the entities, were painted over those pixels. They are drawn as a solid cutout
  at full brightness now.
- **Element size is reined in** to 0.80-1.10 of the original, because growing one was what
  pushed it off the body in the first place.
- Amberborn lost its vest, its back slab and the shards behind the shoulders: what is left is
  the amber that broke through the collarbone and the forearms.
  Mara's braid, the orc's war paint, the dragonborn's crest and the human's headband are
  elements an origin offers rather than wears.
- **Every element is painted its own way.** The atlas used to hand one pattern to a dozen
  regions: eleven marks were "plain cloth", seven were "strands", seven were "scales". Each
  element now has a pattern written for it and for the origin that wears it - an orc's ivory
  is chipped, a werewolf's enamel is clean, a dwarf's beard is caught in metal bands, a
  viper's back runs in diamonds while a dragon's is rounds, a halfling knits and a Cossack
  embroiders. Three marks that borrowed another origin's texture - a half-giant's brow, a
  halfling's hair, a werewolf's fangs - were given regions of their own, so nothing a class
  wears looks like anything another class wears.
- **Every element moves its own way too.** Four tails used to share one wave with different
  numbers; now a wolf wags on its own clock and lifts the tail as the stride lengthens, a
  devil's whip hangs still and snaps from root to tip, a serpent's never stops and rolls as
  each bend passes, and a dragon's answers the stride late and heavy. The three rings of
  light were one orbit; now fire climbs where it stands, aurelite's dust drifts on its own
  ellipses and ice holds a rigid formation that turns as one. A halfling's curls bounce on
  the stride and a cantharis lifts its shell when it runs. No two elements share an idle
  rhythm any more, so two origins standing together never sway in time.
- **More to look at**: a half-giant's brow grew a boss over each eye, a serpentfolk hood a
  stiff rib and a scalloped edge, an undead spur two smaller breaks beside it, and a
  ferrine's studs now sit on a strap that runs the length of the spine.
- Every element belongs to exactly one origin family.

### Wardrobe, Cosmetics & Physics

- **Custom skins can be recoloured.** The Colours tab used to paint only the standard origin
  parts: a slot wearing a custom skin only offered "switch to Standard". Now every worn skin
  has its own tab (Head, Body, Back, Arms) next to the visible standard parts. The skin is
  recoloured by brightness, its glowing details too, so the pattern and shading stay and only
  the hue changes; `×` gives it back its own colours. "Colour all", Random and Reset include
  the skins. The colour belongs to the slot, is checked by the server, saved with the look
  (world and external storage) and seen by every player. Whole-Only sets stay as made.
- **Wardrobe Scroll and loot tables.** `yggdrasil_origins:skin_scroll` unlocks whatever its grant
  says, written exactly like `/ygg skin give <players> ...` (a set, one piece, the next or a random
  piece, a random set of the player's origin, every set of an origin or rarity, all). The scroll,
  the loot function and the command share one service, so a scroll gives exactly what the
  command would. A scroll is used up only when it unlocked something.
- **`yggdrasil_origins:set_skin_grant` loot function** (the old name `skin_grant` still loads):
  - `grant` or a weighted `pool` (`[{"grant": "random_set", "weight": 3}, "legendary random_piece"]`).
  - Filters: `rarity`, `min_rarity` / `max_rarity`, `origins`, `exclude`, `slots`, `whole_only`.
  - `only_missing` (default on) with a `fallback` grant when nothing new is left.
  - `resolve`: `on_use` (default) picks when the scroll is read; `on_drop` picks when the loot is
    rolled, and the tooltip names the skin.
  - `bind_to_player`; a custom `name` and `lore`.
  - `direct_grant` gives the skin at once, to the looter or, with `all_nearby_players: <radius>`, to
    everyone near; a scroll still drops when nobody can take it.
  - Vanilla `conditions` work.
  - Errors name the field and the value. Every drop and every use is written to
    `yggdrasil_skins/skins.log`, and `/ygg doctor` lists grants in loot tables that the catalog
    does not know.
- **The scroll tells what it holds.** Its name takes the colour of its rarity, and the tooltip
  lists the pool with each chance, the filters, the fallback and who it is bound to.
- **The scroll says whether it is random, and what exactly it gives.** The first line reads
  "Random: picked when you read it" or "Not random: always gives exactly this". Under each grant:
  - one set: "Set: <name>" with its origin and rarity, then "Piece: ..." - the whole set with
    every piece, the one piece, the next piece the reader is missing, or the pieces a random one
    is drawn from - and whether it comes only whole. The scroll's name says it too:
    "Wardrobe Scroll: Moon Silver — Head" (or "— whole set", "— next piece", "— random piece").
    A `current <n>` scroll names the reader's own set and says another origin would get its own;
  - a random grant or a collection: how many whole sets or pieces it picks from, each set by name
    with origin, rarity and its pieces (Shift shows the whole list), and how many are still new
    for the reader;
  - pieces the reader already has are ticked everywhere;
  - a "current" grant: the reader's origin, or that an origin has to be chosen first;
  - a skin that is unknown, filtered out or sold only whole is named in red, and a pool choice
    that can give nothing is marked as skipped (the other choices share its chance).
  Filters name origins, pieces and excluded skins in the game's language instead of raw ids.
  `/give @p yggdrasil_origins:skin_scroll[yggdrasil_origins:skin_grant={pool:[...],min_rarity:"rare"}]`
  takes the same fields as the loot function, and `/ygg skin token ...` is another name for
  `/ygg skin scroll ...`.
- **Scrolls by the set's name.** `/ygg skin scroll <players> set <set> [full|next|random|<slot>] [count]`
  takes the set's name in quotes (`"Starleaf Sovereign"`, in the server's language) or its id.
  The suggestions list every set with its origin, rarity and pieces, and after the set only the
  pieces it has; a name that fits several sets lists them. In the old form
  (`/ygg skin scroll @p elf 11 back`) a suggested set number, id or piece now shows what it means.
- **Random scrolls for one origin and one rarity.**
  `/ygg skin scroll <players> random <origin|any|current> [<rarity>|any] [set|piece] [count]`
  makes a scroll with a random set (or piece) of that origin and rarity, for example
  `random elf epic`. The suggestions say how many sets each origin and rarity has; a choice with
  nothing in it is refused instead of giving a scroll that never works. A random scroll or a
  collection names whose and which rarity: "Wardrobe Scroll: Random Skin (Elf, Epic)".
- **Unsaved changes are no longer lost to one Esc.** With a changed look, the first Esc (or ✕)
  shows a short note instead of closing; a second press within four seconds discards the changes,
  Enter saves them. Trying on locked skins never asks - there is nothing to save.
- **Enter in the skin search finishes the search** and gives the keys back to the studio; the
  query stays.
- **The ability bars HUD is gone.** Nothing is drawn over the game screen any more: the cooldown
  and resource bars beside the hotbar, their "ready" ping, `/ygghud`, the HUD button in My Origin
  and the `enable_hud` setting are all removed (an old config that still has the key loads fine).
  The pulsing `ACTIVE` badge in My Origin stays, and the server packet is unchanged.
- **Dota-2-style 5-slot 3D Cosmetic Wardrobe** (`K` key, `/ygg customise`, Step 3 onboarding): 266 built-in 3D Blockbench sets across 5 rarity tiers (`Common` through `Legendary`), including 25 bespoke 5-slot emissive Legendary sets (one per origin), split across `Head`, `Body (Front)`, `Back`, `Right Arm`, and `Left Arm` with independent first-person hand rendering, undo/redo, live compare (`Tab`), and armor preview (`A`).
- **Piece-by-piece unlocking & indivisible Whole-Only sets**: unlock individual cosmetic pieces (`skin@slot`, `next`, `random`) that automatically complete into Full Sets once all slots are collected, or flag any set as an indivisible Whole-Only outfit via datapack JSON or live via `/ygg skin mode <skin> whole|parts`.
- **Multi-season external skin storage & ZIP backups**: unlocks, per-origin loadouts, runtime modes, and an auto-rotated audit log live outside `world/` in `<server_root>/yggdrasil_skins/` and survive seasonal world wipes automatically. Create one-command atomic ZIP snapshots via `/ygg skin backup`, and grant/revoke/inspect offline players seamlessly via `/ygg skin offline give|take|list` (for web stores, Discord bots, and console automation).
- **Solo survival progression & optional Creative wardrobe preview**: visible vanilla Advancements (`Task`, `Goal`, `Challenge`) and major Boss kills (`Ender Dragon`, `Wither`, `Warden`, `Elder Guardian`) organically unlock cosmetic pieces and Legendary sets in private singleplayer worlds (`survival_skin_rewards: "singleplayer"` — strictly OFF on dedicated and LAN servers by default; configurable to `"always"` or `"off"`). Optional `unlock_skins_in_creative` (defaults to `false` for multiplayer safety) lets Creative players preview all catalog skins without altering saved Survival unlocks (`GameModeSyncMixin`).
- **Multiplayer anti-exploit & accidental-wipe safeguards**: added 200 ms rate-limiting on C2S `YggPackets.Style` packets plus `REJECT_EQUIP` audit logging, and added a zero-overhead two-step confirmation guard (`require_confirm_for_bulk_skin_revoke`, `/ygg skin confirm|cancel`) with automatic `pre-wipe` ZIP backup and instant `/ygg skin undo` recovery for mass/all skin revokes.
- **Overhead origin crest before player nicknames**: players' chosen origin item icons now appear cleanly framed in front of their overhead nameplate (`PlayerNameplateMixin` + `NameplateOriginBadge`), strictly obeying every vanilla nameplate visibility rule (hidden when invisible, behind walls, F1, team rules, or out of range) and toggleable independently on server (`enable_nameplate_icons`) and client (`show_nameplate_icons` / `/yggnameplates`).
- **Cleaner Legendary skin particles & dedicated toggle**: removed white particles (`END_ROD`, `WAX_OFF`, `WHITE_ASH`, `SNOWFLAKE`) from Legendary skins in favor of themed elemental particles, and added `enable_skin_particles` to toggle skin particles independently in `config/yggdrasil_origins.json`.
- **Origin menu polish**: synchronized ability card frames and text fade transitions in `ClassSelectScreen` so green/red/yellow borders never linger without their text while switching origins.
- **Player & item QoL**: added `/ygg help` (with clickable commands for players and admins), `/yggbadges [on|off]`, and `/yggnameplates [on|off]`; Orb of Origins no longer consumes itself when no origin is chosen yet, has a 1-second anti-double-use cooldown, and both Orb of Origins and Warding Draught show clear action-bar feedback when disabled by server config.
- **Crisp fluid walking & 3D lava swimming**: `apoli:walk_on_fluid` places exact fluid-surface collision across source blocks and flowing slopes (Shift to dive, Space to pop back out), and `apoli:lava_born` delivers full water-equivalent 3D lava swimming (`swim`, `sight`, `lava_immune`, `speed`) with sprint-swim pose and shore hop-out.
- **Automatic condition badges & HUD cleanup**: conditional powers automatically display themed `[When: ...]` condition badges in the Picker and My Origin (`I`) screen; floating HUD status mark pills were removed.
- **Localization audit**: audited and synchronized all English (`en_us.json`) and pure Ukrainian (`uk_ua.json`) keys with exact power-number accuracy and clear conditional/OR wording.

### Datapack Extensibility, Config & Public Modder Java API

- **100% datapack extensibility**: stack-merging selection layers (`"replace": false` / `"remove"`), additive origin patching (`"remove_powers"`), datapack skin catalogs (`data/<ns>/skins_catalog.json` and `data/<ns>/skins/*.json`) synced live via `YggPackets.Skins`, and data-driven `"particle"` IDs on origins, skins, and Blockbench models.
- **43-option feature-toggle configuration (`config/yggdrasil_origins.json`)**: toggle every core system, physics mechanic, solo/creative skin policy, bulk-revoke safeguard, skin particles, overhead nameplate icons, visual feature, and modpack filter individually, with live inspection and hot-reloading via `/ygg config [show|reload]`.
- **Public Java API (`org.origins_yggdrasil.yggdrasil_origins.api`)**:
  - `YggdrasilOriginsApi` facade for querying/setting origins, powers, cooldowns/resources, skins, pieces, Whole-Only modes, sync, and UI triggers.
  - `YggdrasilEvents` Fabric events (`ORIGIN_CHANGING` cancellable veto, `ORIGIN_CHANGED`, `ORIGINS_CLEARED`, `POWERS_APPLIED`, `SKIN_UNLOCKED`, `SKIN_EQUIPPED`, `DATA_RELOADED`).
  - `YggdrasilPowerRegistry` for registering custom JSON-driven `CustomPower` types, entity/living/item/block/damage conditions, and entity actions with full engine fault isolation.

### Server cost and stability

- **Clean server shutdown & disconnect hygiene**: `SERVER_STOPPED` clears all runtime power, scan, visual, HUD, and movement caches (preventing leaks across restarts or singleplayer world switches); `DISCONNECT` purges per-player movement and combat timestamps.
- **Cached skin catalog packet & safe packet bounds**: `SkinCatalog.toSyncJson()` is pre-serialized once per datapack reload instead of per joining player; `Sync` and `Skins` payloads support up to 2M chars with clean overflow logging.
- **Server admin tooling**: added `/ygg config [show|reload]`, `/ygg skin info <skin>`, `/ygg skin backup`, and upgraded `/ygg doctor` to validate `disabled_layers`, `disabled_powers`, `auto_assign_origin`, runtime-broken powers, skin catalog/storage health, and registered third-party API extensions.

- **One look instead of three.** Powers that ask the same question about the ground, the
  creatures or the players around them now share one answer: it is kept per player while they
  stand on the same block, and it is a count, so the tiers of one path read a single scan.
  Counting stops at the largest number any power asks about.
- **Block scans walk chunk by chunk** - one chunk lookup instead of one per block - and never
  load a chunk that is not in memory: a bonus is not worth generating terrain for.
- **Counting the pack reads the level's player list** rather than querying entities in a box,
  and asks whether a player wears a class without copying their choices first.
- **A power that throws is switched off**, loudly, instead of costing the server its tick -
  while ticking, on a hit, on a kill saved from death and on a broken block. `/ygg perf` says
  how many were put aside, and what looking around costs.
- **The bar packet goes out once per tick** per player, however many powers moved together -
  a cooldown or resource change now waits for the end of the tick too.
- **Every player ticks on their own phase**: once-a-second work, scans included, no longer
  lands on the same tick for the whole server.
- **A class is granted in one go**, and the picker's class list is written once per set of
  choices, not for every player on every join, respawn and reload. A player's looks packet is
  written once, not for every pair of eyes that sees them.
- **No modifier trace that grows forever**: a conditional attribute switching on again no longer
  records itself a second time.

### Fixes

- **Vortan and Cantharis may wear rogue armour again.** Their "no heavy armour" power forbade
  everything in `rpg_series:armor_type/melee`, but RPG Series tags the light rogue and assassin
  sets "melee" too, so those came off at once. Light melee armour now has its own tag,
  `yggdrasil_origins:light_melee_armor` (Rogues & Warriors' rogue, assassin and netherite assassin
  sets, Armory's Deathmantle and Slayer), and is always allowed; the warrior, berserker, paladin,
  crusader and other plate sets, and vanilla iron, diamond and netherite, stay forbidden. Packs can
  add their own light sets to the tag.
- **A damaged max health no longer stops the server.** When a mod changed a player's attribute
  modifiers from a thread other than the server's, Minecraft's modifier map could keep an empty
  entry, and the end-of-tick health check (`clampHealth`) crashed the server on it with a
  `NullPointerException`. Max health is now read through a guard: a damaged attribute is rebuilt
  from its whole modifiers (permanent ones stay permanent), the log says once whose attribute it
  was and what it held, and the server keeps running. Powers read max health only after that
  check, and one player's power tick can no longer stop the server tick whatever throws in it.
- **The mod that changes attributes off-thread is named in the log.** A change to a player's
  attribute from any thread but the server's is logged as a warning with a stack trace, once per
  place in the code: the crash report alone never said which mod it was.

- **The origin changes only at the very end.** The wardrobe is the last step of a selection: the
  new origin and path are written (and the Orb taken) only on "Start Playing" there. Esc on any
  step, the wardrobe included, keeps the old origin and the Orb; the wardrobe's first Esc warns
  that the selection will be cancelled. The wardrobe step already shows the origin being picked
  and starts from the look saved for it. Its Back button no longer reopens a finished selection
  for free.
- **The cursor stays put between steps.** The server closed the old screen before opening the
  next one, so the client dropped to the world for a moment and put the cursor back in the middle
  of the window. Steps (origin, path, wardrobe, My Origin) now replace each other directly. Where
  one of our screens still follows another, the cursor goes back to where it was, but only
  within half a second, so opening a menu from the game still centres it.
- **Other mods' buttons are gone from our screens.** FTB Library's sidebar (FTB Quests, game mode,
  time and weather toggles), recipe viewers (JEI, REI, EMI) and inventory sorters attach to container
  screens; ours are plain screens now, so none of them is drawn over the picker or the wardrobe.
  FTB Library is also told through its own blacklist API, when it is installed.
- **Dragonborn breathe fire when they strike.** A melee hit that lands sets off a 5.5-block,
  40-degree cone of dragon fire in the direction you look (the old 25% chance of 4 extra damage is
  gone). It costs hunger, needs 6 food, does not work under water, and has a 10-second cooldown.
  Arrows and the breath's own fire do not set it off.
  - It hits what you can see in the cone, never yourself, your pets, your team or players you may
    not hurt. Damage and burning go through the fire rules: fire resistance and fire-immune mobs
    ignore it.
  - Kills are credited to you. Every player sees the particles and hears it.
  - Blocks catch fire only when the power's `ignite_blocks` is on (off in the shipped data) and
    `mobGriefing` allows it.
  - The Furnace path breathes hotter and further; Scaled Will widens the cone and makes it
    cheaper; in snow the flame is weaker.
- **Smooth Player Animations.** The menu preview no longer twitches while the player flies, falls
  or stands on an edge: it is drawn on a stand-in that never moves. In the world, race parts follow
  the head, body and upper arms of its bent model. Parts on the arms are hidden while that model
  is drawn, because its forearm bends where no part can follow (`hideArmPartsOnBentModel`, on by
  default). See `docs/compat/smoothplayeranimations.md`.
- **No crash from a mixin clash.** Cosmetic client mixins (first-person arm parts, scale,
  nameplate, glow, night vision, lava sight, lava swim) are optional now: if another mod takes the
  same spot, that one feature is lost, not the game.
- **Warded has an icon.** The effect from the Ward Gem, the Warding Draught and the respawn grace
  showed the purple-and-black missing texture in the inventory and the effect list; it now shows
  a gold shield.
- **Powers, looks and body parts survive death.** Fabric copies a player's saved origin onto the
  new body in its own respawn listener, and ours could run first: the new body had no origin yet,
  so every power was taken away until the next relog, the client was sent an empty origin, other
  players saw the body parts vanish, and the picker flashed open for a moment. Our respawn
  handling now runs strictly after the copy.
- **A picker open at death or on a change of dimension ends cleanly.** Nothing picked in it is
  kept, the Orb stays, the player is told so once, and the half-made choice never shows up
  outside the picker (wardrobe, nameplate, My Origin): the client only ever sees an unfinished
  selection while its picker is open. A selection is no longer dropped while its picker stays
  open, however long the player reads.
- **No packet can disconnect a player any more.** The origin snapshot and the skin catalog are
  checked against the real 1 MiB packet limit (not a character count that a multi-byte name could
  slip past), an oversized visuals or status packet is skipped with an error in the log instead of
  throwing while it is encoded, and the ids a client sends for a pick are capped at 512 characters.
- **The origin changes only at the end of the picker, and Esc changes nothing.** Every click in
  the picker used to be written onto the player at once: picking an origin and pressing Esc on the
  path step kept the new origin, and the Orb of Origins was spent the moment it was used. The
  picker now collects origin and path in a selection of its own and writes them in one go when the
  last step is confirmed; closing it anywhere before that (Esc, the X, death, another screen,
  leaving the game) keeps exactly what the player had. Back and the breadcrumbs of the onboarding
  wardrobe still return to the picker inside the same selection.
- **The Orb of Origins is used up only when a change is confirmed.** Using it opens the picker;
  the Orb is taken on the last confirmation, and only if the origin or path really changes.
  Closing the picker, or confirming the same origin and path, keeps it. With no Orb left in the
  inventory by then, nothing changes and the player is told why.
- **The path step lists the paths of the origin just picked.** The client handled the new choices
  after it had already built the next screen, so the first time through it showed the paths (and
  the portrait parts) of the origin the player was leaving; stepping back and picking again "fixed"
  it. Packets are now handled in the order they arrive, and an open picker refreshes its list when
  the options under it change.
- **The server handles picker clicks in the order they were sent.** The same queueing existed on
  the server: a confirmation sent just before Esc was handled after the picker had closed. A
  closed picker now also tells the player what they were left with (nothing changed and the Orb
  kept, or a choice still to make), a selection whose picker could not open is dropped at once,
  and a datapack reload no longer throws away a selection that is still in progress.
- **A skin is drawn only on the origin it belongs to.** The in-world check that kept one origin's
  skin off another origin's body covered only your own character; it now covers every player, by
  the origin the server reports for them.
- **`/ygg gui` is no longer a free Orb of Origins on servers.** Any player could run it, pick a
  different origin in the picker it opened, and keep it - a modified client did not even need the
  command. A finished choice now changes through the picker only inside a selection flow the
  server opened (a missing choice, the Orb, `/ygg clear`, an admin's `/ygg gui <player>`), for an
  admin, or where the new `free_origin_change` setting allows it. Its default, `"singleplayer"`,
  leaves private solo worlds exactly as they were; `"always"` brings the old behaviour back
  everywhere, `"off"` locks solo worlds too. A missing choice can always be made.
- **Unlocks of a skin that is away are kept.** A skin hidden with `disabled_skins`, held back by a
  datapack that failed to load, or renamed or re-slotted while its textures were being fixed
  used to vanish from every player's unlocks on their next save - for good, even after the skin
  came back. Such unlocks now stay in the player's file, grant nothing while the skin is away, and
  work again the moment it returns.
- **A broken skin profile is kept, not overwritten.** An unreadable
  `yggdrasil_skins/players/<uuid>.json` (a write cut short by a crash, a hand edit with a stray
  comma) used to be replaced by an empty profile on that player's next save, and every unlock it
  held was gone. It is now moved aside to `<uuid>.json.corrupt-<time>` with an error in the log:
  fix it and rename it back to restore it. `skin_modes.json` is treated the same way.
- **The config file is written atomically**: a crash or a second writer mid-save (in
  singleplayer the client and the integrated server share it) can no longer leave a half-written
  `yggdrasil_origins.json` that the next start reads as broken and runs on defaults.
- **A `damage` action naming a damage type no installed mod registers** (Origins' own types, for
  one) now deals plain damage with a single warning, as `damage_over_time` already did, instead of
  throwing and switching the whole power off.
- **Conditional `yggdrasil_origins:swim_speed` now honours its `"condition"`**: Water Breathing, Warding Draught, Ward Gem, and post-respawn grace now cleanly cancel the swim-speed penalties on Dwarf, Blazing, Ferrine, and Undead and sync the updated swim speed to the client automatically.
- **`apoli:ignore_water` now runs identically on client and server**: synced `ignore_water` state to `ClientFlags` so flowing water currents no longer push Undead players client-side while standing still server-side.
- **Dimension travel & End-portal respawn polish**: added `AFTER_PLAYER_CHANGE_WORLD` sync (refreshing visuals, hitbox, attributes, and flags across Nether/End portals), forced full visual/attribute resync on `AFTER_RESPAWN`, and restricted post-death grace ward to actual deaths (`!alive`) rather than peaceful End-portal returns.
- **Lava sight & fluid-config parity**: Fire Resistance no longer reduces `lava_born`'s clear `8.0F` lava sight down to vanilla's `3.0F`; `FluidWalkMixin` and `ALLOW_DAMAGE` now strictly respect `enable_lava_walking` and `enable_lava_swimming` server toggles.
- **Resilient datapack parsing & live hitbox toggle**: malformed datapack item icons or entry IDs fall back cleanly with a warning instead of aborting the whole sync packet or layer; toggling `enable_body_scaling` via `/ygg config reload` refreshes player dimensions on clients immediately.
- **`/yggvisuals off` now hides custom 3D skins too** (in both third-person and first-person hands) while still allowing live previews inside the Picker and Wardrobe; `FirstPersonParts` and `AmbientParticles` also strictly respect `enable_visual_parts` and `enable_skins`.
- **Thread-safe resource reload publication**: marked reloaded registry maps (`ClassRegistry`, `PowerEngine`, `CustomVisualModels`) `volatile` for safe visibility across reload worker and render/server threads.
- **`moving` works on the server.** It read the player's delta movement, which stays near zero server-side, so "standing still" was always true: Unseen ignored steps, and the stand-still buffs (Resin Set, Bulwark Rooted, Rootbound Hold) never switched off. It now compares positions between checks.
- Six ability descriptions showed old heart counts after hearts were merged into one penalty per origin: Small and Easily Thrown (halfling), Frail (elf), Demon Blood and Cursed Flesh (tiefling), Hollow Frame (cantharis).
- Two Temptation descriptions carried a raw line break inside the lang string; it is an escaped \n now.
- **`modify_food` changes nutrition and saturation for players.** The hunger bar was fed before
  the change reached the food, so only `prevent_effects` worked. A stew still leaves its bowl.
- **Scans stop counting early again**: the numbers they count to were wiped right after loading.
  They now stop one past the largest number asked about, which answers every comparison.
- **Milk does not wash off an origin.** The endless effects a class gives pass through milk,
  `/effect clear` and a `clear_effect` action untouched, with no flicker; a potion of the same
  effect still washes off. The method is wrapped rather than cancelled, so other mods that keep
  their own effects through milk (Potions_LD's potion sickness) keep working beside it. Anything
  that removes one of them by name gets it back within a second.
- **Attribute powers with Apoli's wildcard or missing modifier id run.** `"id": "*:*"` threw
  while reading, so the whole power was reported as an unknown type - 71 of the Fallen Eden
  RPG pack's stat powers among them. Such a modifier now gets an id of our own.
- **`modify_harvest` with `"allow": false` forbids harvesting**, and wins over a power that
  allows it.
- **Marks that did not read.** Every origin was drawn with its real texture colours over a
  grey body and looked at one by one. Six came out too faint to tell apart from the skin at
  playing distance and were strengthened: blazing's embers are coals rather than specks and
  come in four sizes, a cantharis antenna is a stalk with a club at the tip and a knuckle
  midway instead of a hairline, an orc's tusks are half again as large, a dragonborn's crest
  stands a pixel taller, a half-giant's brow is a heavier shelf, and geonite's crystal is
  lighter and less gritty so it stops reading as mud.

- **Arm marks sit on slim arms.** A slim skin's arm is three pixels wide, not four, and the
  whole missing pixel comes off its outer side - so every piece cut for the wide arm hung a
  pixel off the sleeve. Geonite's stone fists, the dwarf's vambrace, the dragonborn's claws,
  the human's armband and amberborn's spurs are brought the full pixel in now (they were only
  brought half of it), in the third-person body and in the hand its owner sees. The ferrine's
  shoulder plates and the angel's pauldrons rest on the arms rather than the body, so they
  follow it in too.
- **The brow and the hair tuft are painted from the player's own skin again.** Giving them
  regions in the atlas sent their UVs off a 64x64 skin, which is why they came out
  see-through. `check_uv` now fails the build on any skin-mesh piece whose UV leaves the
  skin, or any prop whose UV leaves the atlas.
- The werewolf's teeth are gone; it keeps its ears and its tail. 56 elements.
- **The brow and the hair tuft read the right part of the skin.** At UV (0,0) their faces
  landed in the skin's unused corner - black on a downloaded skin, empty on a default one.
  The brow now takes the forehead and hairline, the tuft the top of the head.
- **The picker portrait is a whole figure in any game mode.** It shared the player's
  profile, so a spectator's portrait was a floating head with no class looks. It also wears
  the outer skin layer now, faces the viewer square-on, and keeps its wings folded.
- **Your own looks and hitbox survive death and a change of dimension.** The old body's
  unload made the client forget its own profile, which the server sends only on join.
- **A seated player sits in the seat**: the scaled hitbox dropped the vanilla riding point,
  so every scaled player rode half a block above a boat, cart or horse.
- **An elytra is not a chestplate**: it hides what is on the back, no longer the gorget,
  the sash or the arm pieces. Anything on the head (a pumpkin, a skull) covers head parts.
- **Parts flash red with the body when hurt**, and show on an invisible teammate whose
  body you can see.
- **Mirrored pairs mirror**: a roll, a variant tilt or a sideways nudge turns both ears,
  horns, wings or arm pieces outward together instead of one in and one out. The
  first-person hand no longer adds the chestplate's pixel to a bare arm.
- **Wings open at the same speed at any frame rate**, and a second draw in one frame (the
  shader shadow pass) no longer pushes them along.
- **Night-vision strength dims only the class's own night vision**, never a potion; lava
  sight is the vanilla fire-resistance view and never worse than what a spectator or a
  fire-resistant player already has; fluid walking agrees between client and server
  (sneaking sinks on both, and only water-tagged fluids count as water).
- **Leaving a server forgets its powers on the client**: lava walking, dimmed night vision
  and lava sight no longer follow the player to the next world.
- **The visuals key is the player's own.** It wrote the shared config, so in singleplayer
  and LAN it switched looks and hitboxes off on the server for everyone. It now has a
  setting of its own, `showVisuals`.

- **The picker stays open between steps.** Choosing an origin used to close the screen and
  open a new one for the path, so it blinked and the cursor jumped to the middle. The next step
  now arrives in the same screen, and it closes by itself when nothing is left to choose.
- **Search finds a name in English or Ukrainian**, whatever language the game is in.
- **Scroll bars can be clicked and dragged**, and the details bar no longer slips out of its frame
  when scrolled past the end.
- **The portrait turns when dragged** instead of spinning on its own, without the cape, and
  its elements move: the portrait never ticks, so shards, flames and ears used to stand still.
- **A mane is the colour of the player's hair**, read off their skin, instead of one brown for
  everybody.

- **The picker's heading follows the step**: the path step was still headed "Origin". It now
  reads "Path · <origin>", naming the origin the path is for.
- **Geonite's Stonecaller path is amethyst**: its stone shards and fists take a violet tint.

- **The portrait turns on its own again**, and holds still for five seconds after it was turned
  by hand.
- **Lightbearer's motes orbit clear of the body**: at 7 pixels out (5 front to back) they passed
  through the chest and shoulders; now 11.
- **The halfling scarf moves like a cape**: its ends hang from the nape and follow vanilla's cape
  motion - streaming back at speed, lifting in a fall, swinging on a turn, bobbing with the stride
  and lifting over a sneak - while the wrap and the knot stay on the neck.

### Engine

- **`active_self`** power: runs its `entity_action` when the player presses the ability key (`\`), with
  `cooldown`, `condition` and `hud_render`. The server checks everything; the key only asks.
- **`self_action_on_hit`** power: runs its `entity_action` on the attacker when their hit lands,
  with `damage_condition`, `target_condition`, `condition`, `cooldown` and `hud_render`. The
  cooldown starts before the action runs, so damage the action deals cannot set it off again.
- **`breath`** action: a cone (`range`, `angle`, `damage`, `fire_seconds`, `exhaustion`,
  `damage_type`, `ignite_blocks`, particles and sound), with `modifiers` that add to it under a
  condition. **`exhaust`** action: hunger cost.
- **`power`** condition: the player holds a given power. **`food_level`** condition.
- New damage type `yggdrasil_origins:dragon_fire`, tagged `minecraft:is_fire`.
- **`combat_recently`** condition: the player hit or was hit by something living within the last `seconds`.
- **`daytime`** condition: true while the world has day, wherever the player stands.
- **`damage` action** takes `fraction_of_owner_max_health`: a share of the power owner's max health.
- **`fluid_height`** condition: how deep the player stands in water or lava.
- **`invulnerability`** power: damage matching its `damage_condition` does not land at all.
- **`damage_over_time`** power: `interval`, `onset_delay`, `damage` and `damage_easy`. A
  `damage_type` that is not registered (Origins' own leave with Origins) falls back to plain
  damage; `protection_enchantment` is not read.

### Checks

- Every shipped power is parsed by our own engine in the tests (none may be unknown without
  Origins), and every power an origin names must exist.
- Tests for the skin grant data (short and long form, filters, pools) and for every option of
  `set_skin_grant`.
- Fixed `gradle/origins-tools.gradle` scaffolder tasks (`newOrigin`, `newPower`, `removeOrigin`) to use the current `origins/` directory, `selection/origin.json` `entries` schema, and required `.gives`/`.pays` translation keys.
- `checkOrigins` now also validates `skins_catalog.json` (duplicates, origin refs, rarities, slots, skin translation keys, matching `visual_parts/*.json` models, and referenced texture/glow files) and enforces 100% key parity across every shipped language file.
- Added automated JUnit 5 core test suite (`YggdrasilCoreTest`) running automatically as part of `./gradlew build`.
- The element check now counts `CubeDeformation`, and fails the build on an element that does
  not touch the body, a piece that can never be seen under the second skin layer, an element
  armour would swallow, two marks of one origin inside each other, an element named in the data
  but gone from the code, and an atlas region nothing draws from.
- `check_symmetry` runs as part of `checkData`.

## 1.0.0 — 2026-11-05

First public release. Minecraft 1.21.1, Fabric.

### Content

- **50 origins** in two layers: 22 races plus Human in the class layer, 27 paths in the path
  layer. Human is a true vanilla baseline — no abilities, no attribute changes, no visual parts.
- **249 abilities** as plain JSON data, covering attributes, passives, periodic actions, combat
  reactions, damage modifiers, food, effects, blocks and item restrictions.
- **Impact tiers match the numbers.** Every origin was measured: the tier reflects the actual
  sum of its modifiers, and no origin has a positive net — risks outweigh the gain everywhere.
  4 low, 6 medium, 12 high, 1 neutral.

### Systems

- **Own power engine.** No Origins, no Apoli: the only hard dependencies are Fabric Loader,
  Minecraft and Fabric API. The engine keeps a prepared per-player layout, so a server tick
  costs about 5 microseconds on average — 0.01% of the tick budget.
- **Class looks with matching hitboxes.** Height, build, tint and up to 27 visual parts, driven
  from a single source so the model and the collision box can never drift apart. Every class
  fits a two-block gap in both width and height.
- **Picker screen** with search, impact filter, a live portrait and a read-only "My Class"
  reference on the L key.
- **Ability bars** for cooldowns and resources, animated and toggleable per player.
- **Admin tooling**: `/ygg doctor` (health report), `/ygg stats` (class spread), `/ygg perf`
  (engine cost), `/ygg debug` (per-player engine state). Every `/ygg` subcommand accepts any
  selector and returns a count usable in `execute store result score`.

### Compatibility

- The RPG Series stack (`spell_power`, `spell_engine`, `mrpg_lib`, `attributes_ld`,
  `combat_roll`, `ranged_weapon_api`, `critical_strike`) is a **soft** dependency. Without it
  the mod boots on plain Fabric, keeps 143 of 249 abilities working, and says so plainly at
  startup and in `/ygg doctor` — missing attributes are reported as "install the mod", never as
  a broken install.
- If Origins is installed alongside, a built-in datapack silences its default origins so players
  are not asked twice. The "My Class" key is L, because Origins already owns O.
- All mixins target vanilla only, never another mod.

### Localisation

- Every player-facing string is a translation key; the mod ships `en_us` and `uk_ua`.
- Anyone can reword the mod or add a language with a resource pack, without touching the jar.
  The build fails if a class or ability is missing a key in any shipped language.
