# Player's guide

[README](../../README.en.md) · [日本語の文書案内](../README.md)

This guide covers how to play with Japanese Hot Springs, from the first spring to the hot spring towns. With Create installed, hold **W** over an item to open its Ponder scene. Recipes below are read row by row, `–` being an empty slot; a recipe viewer shows them all.

![A Ponder scene about bathing](../images/en/ponder-bathing.png)

The effects here exist only in the game. They say nothing about the medical effects of real hot springs.

- [Finding a spring](#finding-a-spring)
- [Wells](#wells)
- [Flumes](#flumes)
- [Baths](#baths)
- [Keeping the water](#keeping-the-water)
- [Bathing](#bathing)
- [Spring types](#spring-types)
- [Analysis sheets and boards](#analysis-sheets-and-boards)
- [Yunohana](#yunohana)
- [Special baths](#special-baths)
- [Sauna](#sauna)
- [After the bath](#after-the-bath)
- [Food and drink](#food-and-drink)
- [Hot springs in the wild](#hot-springs-in-the-wild)
- [Hot spring towns](#hot-spring-towns)
- [Building materials](#building-materials)
- [Settings and commands](#settings-and-commands)

## Finding a spring

Each chunk may hold one spring, decided by the world seed and the biome.

| Region | Chance per chunk | Source temperature |
| --- | --- | --- |
| Jagged, frozen and stony peaks | 20% | 38–98 °C |
| Mountain slopes, meadows, groves, cherry groves, windswept hills | 14% | 35–75 °C |
| Badlands | 6% | 40–80 °C |
| Beaches and stony shores | 6% | 30–80 °C |
| Snowy plains and taiga | 5% | 35–75 °C |
| Swamps | 4% | 25–45 °C |
| Deserts and savannas | 3% | 30–60 °C |
| Plains, forests and other land | 3% | 25–50 °C |

Springs of 60 °C or more send up steam that you can see from the surface.

| Tool | Recipe | Use |
| --- | --- | --- |
| Geothermal Meter | – redstone – / copper, compass, copper / – copper – | Use on the ground. It reads this chunk, points to the hottest spring within two chunks, and names the way to the nearest cold spring. By a river it also points to hot ground |
| Thermometer | – glass pane – / – glass pane, redstone / – copper – | Use on water to read its temperature |
| Spring Analyzer | – glass pane – / copper, redstone, copper / – iron – | Use on water to read its minerals and get an analysis sheet |

## Wells

1. Dig to bedrock in a chunk with a spring.
2. Stack upright Lightning Rods from the block above bedrock. Straight Create fluid pipes work too; pumps, valves and branches do not.
3. Put a **Wellhead** on top (– lever – / lightning rod, copper block, lightning rod / – lightning rod –).

Springs never run dry, and pumping does not cool them.

- **By hand:** put a **Well Handle** (stick, stick, iron ingot in a column) on the Wellhead. Each stroke sends up to 100 mB into a flume, spout or tank beside it.
- **With Create:** join a Mechanical Pump to any side but the bottom.

## Flumes

Flumes carry hot water downhill without power. They come in all eleven kinds of wood.

- **Flume** ×4: planks, –, planks / planks, slab, planks. A level run reaches seven blocks, then needs to drop one.
- **Sloped Flume** drops one block. Two **Half-Slope Flumes** drop one block between them.
- **Sluice Gate** goes into the rim of a natural pool, facing out. Right-click to open it further, sneak and right-click to close it.
- **Flume Paddle** opens an end so the water falls. **Flume Wrench** cuts and restores links between flumes.
- **Insulated Flume Lid** keeps the heat in. **Flume Supports** hold up a high run.
- **Waterfall Spout** drops a thin stream. Stand in it for Lightness II.

Water cools on the way. A slower stream and a longer run cool it more, and nothing is added to it, so it still counts as pure spring water. Minerals slowly stain flumes, spouts and rims; a **Mineral Scraper** takes the stains off.

## Baths

![Goggles showing the state of a bath](../images/en/bath-goggles.png)

| Rule | |
| --- | --- |
| Size | 2×2 to 16×16 inside, in any outline |
| Depth | 1 or 2 blocks, the same all over |
| Walls and floor | Stone, bricks, planks, logs, tiles and other bath walls |
| Spout | One **Bath Spout** in the rim, level with the water, facing in (smooth stone, lightning rod, smooth stone / smooth stone, copper block, smooth stone) |
| Holds | 1000 mB for each block of water |

Pour water in through the spout from a well, a flume, a pipe or a bucket. A bucket keeps the temperature and the minerals of the water in it.

- **Bath Drain:** set in the floor. An empty hand switches it between closed, drain and overflow only.
- **Rim and mouth:** use a full block on the spout to give it that look. A Flume Wrench takes off the look or the mouth.
- **Bath Outlets**, the **Rock Bath Outlet**, the **Hinoki Water Box** and the **Hollow Log Spout** pour up to 16 mB a tick over the rim. The stone Bath Outlets need Create; the others also take a flume.
- **Hinoki bath:** build the floor and every inner wall of wood for Luck I.
- **Steam:** a closed room fills with steam. Leave a gap in the ceiling or add a **Ventilation Fan**. Windows fog over; hold right-click with an empty hand to draw on them.
- **Pipe Frame:** use it on a flat flume or a Create pipe, then add a solid block to hide the line in a wall.

### Getting the temperature right

- **Too hot:** add plain water, run the water along flumes, or stir it with a [Yumomi Board](#special-baths).
- **Too cold:** put a lit campfire or Blaze Burner under the spout with one solid block between. With Create, a **Bath Heater** on a Fluid Tank turns the tank into a boiler and gives water of 30–95 °C.

## Keeping the water

Standing water cools, gets dirty and grows bacteria, fastest at 36 °C.

| State | When | In the bath |
| --- | --- | --- |
| Fresh | Dirt and bacteria both under 10 | Full effects |
| Good | Both under 30 | Full effects |
| Murky | Either 30 or more | Half the effects |
| Rotten | Bacteria 70 or more | No benefits; Nausea and Poison |

- **Let it flow.** Keep pouring spring water into a full bath. Untreated water flowing through counts as *free-flowing spring water* and its effects last a quarter longer.
- **Change it.** Drain the bath and fill it again.
- **Heat it.** Water of 60 °C or more holds no live bacteria.
- **Filter it** (Create). A **Circulation Filter** takes out 60% of the dirt, but no bacteria. Sneak and use an empty hand to backwash it.
- **Cover it.** **Bath Covers** on the water keep heat and gases in, and dirt out.
- **Disinfect it.** Another mod's disinfectant works if it is in the fluid tag `japanese_hot_springs:disinfectants`.

## Bathing

![Soaking in a bath](../images/en/bath-soak.png)

Stand in at least half a block of water. Two minutes give the full effects; under ten seconds gives none.

| Water | |
| --- | --- |
| Below 34 °C | Cool: no Afterglow |
| 38 to below 42 °C | Comfortable: Regeneration while you soak in therapeutic water |
| 42 °C and up | Hot: you overheat sooner |
| 44 °C and up | Scalds |

When you get out, **Afterglow** slows hunger for up to ten minutes, and the effects of the spring type begin.

**Do not stay too long.** At 40 °C, six minutes bring Slowness, Weakness and Mining Fatigue, nine bring Nausea, and from twelve you lose health. Get out to stop it.

**Wash now and then.** After every 20 minutes of play without a bath you gain a level of Body Odor, up to three. It bothers mobs and villagers near you until you soak for five seconds in spring water.

## Spring types

The type comes from the minerals in the water, by the thresholds in Japan's official guidelines. One spring can be of several types and then gives the effects of each. Water added to a bath thins them.

| Type | After a soak |
| --- | --- |
| Simple | Keeps phantoms away as sleep does; longer Afterglow |
| Chloride | Warmth: no freezing; longer Afterglow |
| Hydrogen Carbonate | Refreshed: fire burns out in half the time; Radiant Skin |
| Sulfate | Regeneration II in the bath; Absorption |
| Carbon Dioxide | Lightness II: you move, dig and strike faster |
| Iron | Health Boost |
| Acidic | Clears Poison in the bath; Radiant Skin, unless you soak for over two minutes |
| Iodine | Water Breathing |
| Sulfur | Clears Poison and Wither; Radiant Skin, unless you soak for over two minutes |
| Radioactive | Resistance |

**Drinking it:** fill a Glass Bottle at a wellhead, a spout or a pool. The tooltip tells what the water does. Dirty water makes you sick, and so does strongly acidic water.

## Analysis sheets and boards

![A report board with the analysis of a chloride spring](../images/en/spring-report-wall.png)

Get an analysis sheet with the Spring Analyzer, or craft a bottle of spring water with paper. Post it on a Wellhead, a Bath Spout or a board; the sheet is not used up.

| Board | Size | Shows |
| --- | --- | --- |
| Notice Board | 1×1 | The spring, and the state of the nearest bath within 8 blocks |
| Report Board, Large Report Board | 2×1, 4×2 | The full analysis, bathing effects and precautions |
| Portrait Analysis Board, Large Portrait Analysis Board | 2×3, 3×4 | The laboratory record |

![The large portrait board](../images/en/portrait-large.png)

Use a solid block on a report to copy its texture as the background, and any dye to change the lettering. With Create, a Display Link reads baths, wellheads, heaters and filters.

## Yunohana

Spring water leaves yunohana in the flumes it runs through, and in blocks and clusters round natural pools. Gather it from flumes with a **Yunohana Rake** (three planks over two sticks), and from full clusters with a pickaxe.

| Kind | Left by |
| --- | --- |
| Yunohana (sulfur) | Sulfur springs |
| Iron | Iron springs |
| Lime | Chloride, hydrogen carbonate and sulfate springs |
| Alum | Acidic springs |
| Silica | Simple, carbon dioxide, iodine and radioactive springs |

Use it on a bath to cloud the water. In a bath of plain warm water it dissolves and turns the bath into a spring of its type. In spring water only sulfur yunohana changes the minerals; the others change just the look.

**Yunohana Face Paste** (yunohana, honey bottle, clay ball) gives ten minutes of Radiant Skin, which lowers villagers' prices.

![The Ponder scene for herb baths and yunohana paste](../images/en/ponder-herbs.png)

## Special baths

| | How it works |
| --- | --- |
| Foot bath | Sneak and use an empty hand on the spout of a one-deep bath. Half the Afterglow, and you never overheat |
| Herb bath | Set a **Herbal Sachet** (string, white wool, fern, dandelion) in the bath. It gives Fragrance, which draws friendly mobs and lowers prices |
| Yuzu bath | Float yuzu on water from 38 to below 42 °C for Fragrance. Grow the tree from an oak sapling and a dandelion |
| Mud bath | Line the whole floor with mud for Radiant Skin. Wash off under a **Shower** |
| Bubble Jet | Set in the floor, it fills the water with fine bubbles |
| Jet Bath Nozzles | Set in the wall, they push a stream 2.5 blocks out. Lightness within 2 blocks |
| Electric bath | Two **Electric Bath Plates** face to face across 1–4 blocks of water. Weak, medium and strong give Lightness; strong shocks you close to a plate, and full shocks everywhere. Three minutes at most |
| Sitting Bath | A seat with warm water running down its back, fed by a flume from behind |
| Stone Bath Bed | Lie on stone warmed from below to 40 °C or more by hot water, a campfire or a magma block. Get off within three minutes |
| Yumomi Board | Right-click hot water to cool it by up to 0.1 °C a stroke, down to 42 °C, without thinning it |

Animals and villagers can soak too. Eggs dropped into water of 65 °C or more cook in a minute: onsen eggs below 70 °C, boiled eggs above.

## Sauna

![The sauna gauge](../images/en/sauna-gauge.png)

1. Close in a small room, best with wooden walls, and put in a **Sauna Stove** with fuel. From 60 °C it is a sauna.
2. Sit on a **Sauna Bench**; the upper one is hotter. Pour water on the hot stones with a **Ladle** for löyly. Swing a dry towel to fan the steam round the room.
3. Leave when the gauge passes its first mark, after about a minute. Past the second you overheat.
4. Rinse off the sweat under a shower or with a **Bath Pail**.
5. Spend ten seconds in water of 25 °C or less.
6. Sit in a **Rest Chair** under the open sky for fifteen seconds.

Now you are **Totonou**: you heal slowly and move faster for five minutes or more. Go round again within twenty minutes for a second and a third set, each stronger.

## After the bath

- **Dry off.** You stay Wet for two minutes. Left to dry on your own you have a 10% chance of the **Common Cold**. A **Towel** (three white carpets) dries you at once. It then dries itself outdoors by day or near a fire.
- **Wear the towel.** Right-click while dry to lay it on your head, or put it in the chestplate or leggings slot to wrap it round you. Do not carry one into the bath in your hand.
- **Dress up.** Seven carpets and a dye make a **Yukata** in one of four patterns; string and wooden slabs make **Geta**.

## Food and drink

| | How to get it | |
| --- | --- | --- |
| Bottled Milk | Bath attendants and shopkeepers | Finish it during Afterglow for five minutes of **Happiness**: Regeneration II, Resistance, Fire Resistance and Absorption IV |
| Maiji Fruit, Maiji Coffee | Bath attendants only | The same |
| Mineral Water | A Glass Bottle on a cold spring in a mountainside | Refreshed for two minutes |
| Yotsuya Cider, a soda | Mineral Water and sugar, or bath attendants | Refreshed for five minutes. During Afterglow, also Invigorated: walk 15% and dig 10% faster |

**Steaming:** set a **Food Steamer** (stick, bamboo, stick / bamboo, wooden slab, bamboo / stick, bamboo, stick) over a steam vent, geyser, magma block or lit campfire, or over an open flume or hot river of 80 °C or more. It holds four items and works with hoppers.

| Put in | Get | Time |
| --- | --- | --- |
| Manju Dough (2 wheat, sugar, cocoa beans) | Onsen Manju, a sweet bun | 10 s |
| Egg | Hell-Steamed Egg | 10 s |
| Carrot, potato, beetroot | Hell-Steamed Vegetables | 10 s |
| Custard Mix (egg, Bottled Milk, sugar, Glass Bottle) | Hell-Steamed Pudding | 15 s |

## Hot springs in the wild

All of these appear only in newly generated chunks.

- **Natural pools** stay at the temperature of their spring and never run dry. Dig the rim open and a river of your own runs out. Rarely, a pool throws its water into the air.
- **Hot spring lakes** lie on peaks, in craters and in mountain valleys.
- **Hot rivers** run from lakes and mountain springs to the sea, over falls, cooling as they go. Look downstream for a comfortable spot.
- **Cold springs** of 10 °C or less run out of mountainsides without snow.
- **River hot springs (kawayu):** by some rivers and in some sea caves the ground is hot. Dig down to the level of the water until hot water rises, and wall the hole in with stones. Each gap one block wide lets in cold water, so open and close gaps to set the temperature.

![A bath dug by a river](../images/kawayu-pool.png)

- **Caves** hold pools and lakes, sulfur crystals, dripping sinter and steam vents. The Geothermal Meter does not find them.
- **Hell Valley** is a biome of bare, steaming ground closed in by mountains, with waterfalls and geysers. Its pools are close to boiling. A flume beside a geyser collects its water.
- **Hydrothermal vents** on the sea floor heat the water around them. Keep away.

## Hot spring towns

![The bath hall of an inn](../images/spa-palace-bath.png)

Towns are rare: about one in a square 4,500 blocks on a side. They come in three kinds: on gentle land, terraced up a hillside, and along a hot river. Every town has inns, bathhouses and shops fed by its own springs, and about half of its buildings have a bath.

- **Bath attendants** sell milk and cider, and later onsen eggs, sachets, boards and instruments. Put a **Bathhouse Counter** (bell and two planks) near an unemployed villager to get one of your own.
- **Shopkeepers** sell milk, manju and steamed food. Their block is the **Shop Counter** (chest, planks, blue wool, paper).
- **Reading a bathhouse:** a blue curtain marks the men's bath and a red one the women's bath. The signs over the tubs are in your own language in towns generated from version 0.6.263 on.

## Building materials

- **Wood:** sugi and hinoki, grown from a spruce sapling crafted with a poppy or a dandelion.
- **Doors and floors:** shoji, fusuma, lattice and glass sliding doors, matching windows, tatami.
- **Roofs and walls:** roof tiles in three colors, ridge tiles and onigawara, shikkui plaster, namako walls, charred yakisugi boards.
- **Baths:** hexagon and mosaic tiles, mikage granite, river stones, boulders and stone rims, all of which hold bath water.
- **Furnishings:** noren, paper lanterns, andon lamps, paper umbrellas, zabuton to sit on, futon to sleep in, lockers that store items, mirrors, faucets, bathhouse clocks, stone lanterns and deer scarers.

Noren hung side by side share one mark in the middle.

![The creative tab](../images/en/creative-tab.png)

## Settings and commands

| Command | |
| --- | --- |
| `/hotsprings steam <0-100>` | Amount of steam, in percent |
| `/hotsprings steam range <10-100>` | Distance at which steam is drawn, in percent |
| `/hotsprings water on` or `off` | Draw and sound ordinary waterfalls like those of the mod. Off by default |
| `/locate structure japanese_hot_springs:onsen_town` | Nearest town. Also `hillside_town` and `river_town` |
| `/locate biome japanese_hot_springs:hell_valley` | Nearest Hell Valley |

The server settings hold the chance and the temperature of springs for each region, hot ground by rivers, and whether hot rivers are made. Every entry is explained in English in the file.

![The advancements](../images/en/advancements.png)
