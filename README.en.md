# Japanese Hot Springs

[日本語](README.md) · **English**

![A hot spring town with roads running out from its square](docs/images/town.png)

Find a hot spring that follows the real Japanese classification of mineral waters, sink a well, bring the water to a bath, get it to the right temperature and soak.

Minecraft **1.21.1**, NeoForge, Java **21**. [Download the JAR](dist/japanese-hot-springs-0.6.263.jar) · [SHA-256](dist/SHA256SUMS)

> **In development (0.6.263).** Everything described in the guide can be played today. New features are on hold until v1.0 is published on CurseForge; until then work goes into fixes and polish.

**[Player's guide](docs/en/guide.md)**: how to play, with the main recipes and numbers.

## Language

The whole game is in English and Japanese: items, tooltips, messages, goggles, displays, analysis sheets, report boards, advancements, subtitles, commands and every Ponder scene. The bath signs in the hot spring towns follow your language too. Noren curtains, lanterns and bottles keep their Japanese lettering as decoration; the item names say what each one means.

The mod uses degrees Celsius. A comfortable bath is 38–42 °C (100–108 °F).

A few words you will meet:

| Word | Meaning |
| --- | --- |
| Onsen | A hot spring, or a bath fed by one |
| Yunohana | "Hot water flowers": the minerals a spring leaves behind, gathered and used as a bath additive |
| Hinoki, sugi | Japanese cypress and Japanese cedar. Hinoki is the classic wood for a bath |
| Noren | The split curtain hung in a bathhouse door |
| Yumomi | Stirring water that is too hot with long boards, to cool it without thinning it |
| Totonou | The deep calm after a sauna, a cold bath and a rest |

## What you can do

- **Find springs.** Watch for steam, or carry a Geothermal Meter. Springs also come up on their own as natural pools, mountain lakes, hot rivers and waterfalls, cave pools and the geysers of Hell Valley.
- **Bring the water home.** Sink a well and pump by hand, or lead water down from a pool in wooden flumes. With Create, use its pipes and pumps.
- **Build a bath.** Wall in 2×2 to 16×16 blocks, add a Bath Spout, and the bath fills. Water mixes, cools, gets dirty and can be kept fresh.
- **Soak.** Ten real spring types, worked out from the dissolved minerals, each with effects of its own.
- **Enjoy the rest.** Saunas and cold plunges, jet baths, electric baths, stone baths, foot baths, onsen eggs, steamed buns, milk after the bath, yukata and geta.
- **Visit the towns.** Rare hot spring towns with inns, bathhouses, shops and attendants, and the building blocks to make your own.

![A bath of stone being filled from its spout](docs/images/bath-overview.png)

## Requirements

- **Required:** Minecraft 1.21.1 and NeoForge 21.1.268 or later.
- **Optional:** Create 6.0.10 or later adds pipes, pumps, goggles, Display Links, the circulation filter, the bath heater and Ponder scenes.
- **Optional:** Cold Sweat 2.4.5 or later: warm baths keep the cold off, and cold drinks keep the heat off.
- **Terrain:** Terralith and Tectonic are supported, alone or together. C2ME works too.
- **Shaders:** Iris with Sodium. Complementary, BSL, SEUS Renewed and others have been checked.

Springs, towns and rivers appear only in **newly generated chunks**. Back up your world before adding the mod or moving up from an old version.

## A first bath without Create

![A Well Handle on a wellhead, sending hot water into a flume](docs/images/well-handle.png)

1. Use a **Geothermal Meter** on the ground to find a chunk with a spring.
2. Dig down to bedrock there. Stack upright **Lightning Rods** from the block above bedrock, and put a **Wellhead** on top.
3. Put a **Well Handle** on the Wellhead, and a **Bath Spout** beside it, facing into your bath.
4. Right-click the handle. Each stroke sends up to 100 mB to the spout.
5. Check the water with a **Thermometer**. Too hot: add plain water. Too cold: light a campfire two blocks under the spout, with one solid block between.

Then get in. The [guide](docs/en/guide.md) goes on from here.

## Building the mod

Java 21 is needed. Gradle fetches Create, Cold Sweat and Iris for compiling.

```bash
./gradlew build
```

```bash
./gradlew runGameTestServer
```

Add `-Pstandalone` to run without Create, or `-PcoldSweat` to run with Cold Sweat.

The design notes, the detailed specifications and the [changelog](CHANGELOG.md) are kept in Japanese: see the [index](docs/README.md).

## License

MIT. The effects of bathing and drinking exist only in the game. They say nothing about the medical effects of real hot springs.
