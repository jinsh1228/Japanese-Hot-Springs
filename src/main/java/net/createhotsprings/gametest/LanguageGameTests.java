package net.createhotsprings.gametest;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

import com.google.gson.JsonParser;

import net.createhotsprings.CreateHotSprings;
import net.createhotsprings.town.TownBuilding;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** English and Japanese say the same things: neither may miss a text, and nothing in the game is written in one language only. */
@GameTestHolder(CreateHotSprings.MOD_ID)
@PrefixGameTestTemplate(false)
public class LanguageGameTests {
    private static final Pattern JAPANESE = Pattern.compile("[\\u3000-\\u30ff\\u3400-\\u9fff\\uff00-\\uffef]");
    private static final Pattern ARGUMENT = Pattern.compile("%(?:(\\d+)\\$)?s");

    private static Map<String, String> language(String name) {
        try (var in = CreateHotSprings.class.getResourceAsStream("/assets/" + CreateHotSprings.MOD_ID + "/lang/" + name + ".json")) {
            var texts = new TreeMap<String, String>();
            JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().entrySet()
                .forEach(text -> texts.put(text.getKey(), text.getValue().getAsString()));
            return texts;
        } catch (IOException e) {
            throw new IllegalStateException("No " + name, e);
        }
    }

    /** Which arguments a text shows, in order of their numbers. */
    private static List<Integer> arguments(String text) {
        var found = new ArrayList<Integer>();
        var matcher = ARGUMENT.matcher(text.replace("%%", ""));
        int next = 1;
        while (matcher.find()) {
            found.add(matcher.group(1) == null ? next++ : Integer.parseInt(matcher.group(1)));
        }
        found.sort(null);
        return found;
    }

    @GameTest(template = "empty")
    public static void bothLanguagesHoldTheSameTexts(GameTestHelper h) {
        var english = language("en_us");
        var japanese = language("ja_jp");
        var odd = new TreeSet<>(english.keySet());
        odd.removeAll(japanese.keySet());
        var missing = new TreeSet<>(japanese.keySet());
        missing.removeAll(english.keySet());
        h.assertTrue(odd.isEmpty() && missing.isEmpty(), "Only in English: " + odd + ", only in Japanese: " + missing);
        for (var text : english.entrySet()) {
            var other = japanese.get(text.getKey());
            h.assertTrue(!JAPANESE.matcher(text.getValue()).find(), "Japanese left in the English of " + text);
            h.assertTrue(arguments(text.getValue()).equals(arguments(other)), "Other arguments: " + text + " / " + other);
            h.assertTrue(text.getValue().isBlank() == other.isBlank() || text.getKey().startsWith("sign."), "Empty in one language: " + text.getKey());
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void everythingRegisteredHasAName(GameTestHelper h) {
        var english = language("en_us");
        var missing = new TreeSet<String>();
        for (var registry : List.of(BuiltInRegistries.BLOCK, BuiltInRegistries.ITEM, BuiltInRegistries.MOB_EFFECT, BuiltInRegistries.ENTITY_TYPE)) {
            for (var entry : registry.entrySet()) {
                if (!entry.getKey().location().getNamespace().equals(CreateHotSprings.MOD_ID)) {
                    continue;
                }
                var key = switch (entry.getValue()) {
                    case net.minecraft.world.level.block.Block block -> block.getDescriptionId();
                    case net.minecraft.world.item.Item item -> item.getDescriptionId();
                    case net.minecraft.world.effect.MobEffect effect -> effect.getDescriptionId();
                    case net.minecraft.world.entity.EntityType<?> type -> type.getDescriptionId();
                    default -> "";
                };
                if (!english.containsKey(key)) {
                    missing.add(key);
                }
            }
        }
        h.assertTrue(missing.isEmpty(), "Without a name: " + missing);
        h.succeed();
    }

    /** A sign of a town holds translation keys, so that it is read in the language of the player. */
    @GameTest(template = "empty")
    public static void townSignsAreReadInTheLanguageOfThePlayer(GameTestHelper h) {
        var english = language("en_us");
        int signs = 0;
        for (var building : TownBuilding.values()) {
            var template = h.getLevel().getStructureManager().getOrCreate(building.template()).save(new CompoundTag());
            for (var block : template.getList("blocks", Tag.TAG_COMPOUND)) {
                var sides = ((CompoundTag) block).getCompound("nbt");
                if (!sides.contains("front_text")) {
                    continue;
                }
                signs++;
                int words = 0;
                for (var side : List.of("front_text", "back_text")) {
                    for (var line : sides.getCompound(side).getList("messages", Tag.TAG_STRING)) {
                        var text = Component.Serializer.fromJson(line.getAsString(), (HolderLookup.Provider) h.getLevel().registryAccess());
                        if (text.getContents() instanceof TranslatableContents contents) {
                            h.assertTrue(english.containsKey(contents.getKey()), building + " has a sign without a text: " + contents.getKey());
                            words += english.get(contents.getKey()).isEmpty() ? 0 : 1;
                        } else {
                            h.assertTrue(text.getString().isEmpty(), building + " has a sign in one language: " + text.getString());
                        }
                    }
                }
                h.assertTrue(words >= 2, building + " has a blank sign");
            }
        }
        h.assertTrue(signs >= 30, "Signs in the towns: " + signs);
        h.succeed();
    }
}
