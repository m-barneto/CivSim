package io.github.mbarneto.civsim.startsite;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;

public final class ConstraintsAndScoresGameTest {
    private static final int SEA_LEVEL = 63;
    private static final RegionGrid GRID = new RegionGrid(512, 32);
    private static final Surroundings NOWHERE = new Surroundings() {
        @Override
        public int groundHeight(int x, int z) {
            throw new UnsupportedOperationException();
        }

        @Override
        public BiomeReading biomeAt(int x, int y, int z) {
            throw new UnsupportedOperationException();
        }
    };

    static void surfaceBiomeConstraintJudgesTheSurfaceBiome(GameTestHelper helper) {
        ConstraintsAndScores data = parse(helper, Map.of(
                "not_ocean", "{\"type\": \"surface_biome\", \"not_in\": \"#minecraft:is_ocean\"}",
                "plains_or_forest", "{\"type\": \"surface_biome\", \"in\": [\"minecraft:plains\", \"minecraft:forest\"]}"), Map.of());

        helper.assertTrue(data.passes(survey(helper, Biomes.PLAINS, 70), NOWHERE), "plains passes");
        helper.assertFalse(data.passes(survey(helper, Biomes.DEEP_OCEAN, 70), NOWHERE), "an ocean fails not_in");
        helper.assertFalse(data.passes(survey(helper, Biomes.DESERT, 70), NOWHERE), "a desert fails in");
        helper.assertTrue(data.constraints().stream().allMatch(c -> c instanceof Constraint.JudgesSighting), "surface_biome judges a Sighting");
        helper.succeed();
    }

    static void biomeBeneathConstraintJudgesBiomesWithinItsDepthRange(GameTestHelper helper) {
        ConstraintsAndScores noDeepDark = parse(helper, Map.of("no_deep_dark",
                "{\"type\": \"biome_beneath\", \"not_in\": \"minecraft:deep_dark\", \"max_depth\": 40}"), Map.of());
        ConstraintsAndScores lushCaves = parse(helper, Map.of("lush_caves",
                "{\"type\": \"biome_beneath\", \"in\": \"minecraft:lush_caves\", \"min_depth\": 20}"), Map.of());
        Survey.Beneath deepDark30Down = new Survey.Beneath(biome(helper, Biomes.DEEP_DARK), 40);
        Survey.Beneath deepDark50Down = new Survey.Beneath(biome(helper, Biomes.DEEP_DARK), 20);
        Survey.Beneath lushCaves10Down = new Survey.Beneath(biome(helper, Biomes.LUSH_CAVES), 60);

        helper.assertFalse(noDeepDark.passes(survey(helper, Biomes.PLAINS, 70, deepDark30Down), NOWHERE), "deep dark 30 down fails");
        helper.assertTrue(noDeepDark.passes(survey(helper, Biomes.PLAINS, 70, deepDark50Down), NOWHERE), "deep dark 50 down is out of range");
        helper.assertTrue(noDeepDark.passes(survey(helper, Biomes.PLAINS, 70), NOWHERE), "nothing beneath passes not_in");
        helper.assertFalse(lushCaves.passes(survey(helper, Biomes.PLAINS, 70, lushCaves10Down), NOWHERE), "lush caves 10 down is out of range");
        helper.assertFalse(lushCaves.passes(survey(helper, Biomes.PLAINS, 70, lushCaves10Down, deepDark50Down), NOWHERE),
                "only lush caves count for in");
        helper.assertTrue(lushCaves.passes(survey(helper, Biomes.PLAINS, 70, new Survey.Beneath(biome(helper, Biomes.LUSH_CAVES), 30)), NOWHERE),
                "lush caves 40 down passes");
        helper.assertFalse(noDeepDark.constraints().getFirst() instanceof Constraint.JudgesSighting, "biome_beneath needs a full Survey");
        helper.succeed();
    }

    static void groundHeightConstraintKeepsGroundWithinMinAndMaxOfSeaLevel(GameTestHelper helper) {
        ConstraintsAndScores data = parse(helper, Map.of("lowland",
                "{\"type\": \"ground_height\", \"min\": 1, \"max\": 20}"), Map.of());

        helper.assertFalse(data.passes(survey(helper, Biomes.PLAINS, SEA_LEVEL), NOWHERE), "ground at sea level fails min 1");
        helper.assertTrue(data.passes(survey(helper, Biomes.PLAINS, SEA_LEVEL + 1), NOWHERE), "min is inclusive");
        helper.assertTrue(data.passes(survey(helper, Biomes.PLAINS, SEA_LEVEL + 20), NOWHERE), "max is inclusive");
        helper.assertFalse(data.passes(survey(helper, Biomes.PLAINS, SEA_LEVEL + 21), NOWHERE), "above max fails");
        helper.assertTrue(data.constraints().getFirst() instanceof Constraint.JudgesSighting, "ground_height judges a Sighting");
        helper.succeed();
    }

    static void siteScoreIsTheWeightedSumOfSurfaceBiomeScores(GameTestHelper helper) {
        ConstraintsAndScores data = parse(helper, Map.of(), Map.of(
                "likes_plains", "{\"type\": \"surface_biome\", \"biomes\": \"minecraft:plains\", \"weight\": 2.5}",
                "dislikes_forests", "{\"type\": \"surface_biome\", \"biomes\": \"#minecraft:is_forest\", \"weight\": -1}",
                "ignores_plains", "{\"type\": \"surface_biome\", \"biomes\": \"minecraft:plains\", \"weight\": 0}"));

        helper.assertValueEqual(data.siteScore(survey(helper, Biomes.PLAINS, 70), NOWHERE), 2.5, "plains");
        helper.assertValueEqual(data.siteScore(survey(helper, Biomes.FOREST, 70), NOWHERE), -1.0, "forest");
        helper.assertValueEqual(data.siteScore(survey(helper, Biomes.DESERT, 70), NOWHERE), 0.0, "desert");
        helper.assertTrue(data.scores().stream().allMatch(s -> s instanceof Score.JudgesSighting), "surface_biome judges a Sighting");
        helper.succeed();
    }

    static void biomeListMayMixTagsAndBiomes(GameTestHelper helper) {
        ConstraintsAndScores data = parse(helper, Map.of(), Map.of("forests",
                "{\"type\": \"surface_biome\", \"biomes\": [\"#minecraft:is_forest\", \"minecraft:cherry_grove\"], \"weight\": 1}"));

        helper.assertValueEqual(data.siteScore(survey(helper, Biomes.FOREST, 70), NOWHERE), 1.0, "a biome in the tag");
        helper.assertValueEqual(data.siteScore(survey(helper, Biomes.CHERRY_GROVE, 70), NOWHERE), 1.0, "a listed biome");
        helper.assertValueEqual(data.siteScore(survey(helper, Biomes.DESERT, 70), NOWHERE), 0.0, "neither");
        helper.succeed();
    }

    static void groundHeightScoreRisesLinearlyFromFromToTo(GameTestHelper helper) {
        ConstraintsAndScores higher = parse(helper, Map.of(), Map.of("higher",
                "{\"type\": \"ground_height\", \"from\": 0, \"to\": 40, \"weight\": 1}"));
        ConstraintsAndScores lower = parse(helper, Map.of(), Map.of("lower",
                "{\"type\": \"ground_height\", \"from\": 40, \"to\": 0, \"weight\": 1}"));

        helper.assertValueEqual(higher.siteScore(survey(helper, Biomes.PLAINS, SEA_LEVEL - 5), NOWHERE), 0.0, "below from");
        helper.assertValueEqual(higher.siteScore(survey(helper, Biomes.PLAINS, SEA_LEVEL + 10), NOWHERE), 0.25, "a quarter of the way");
        helper.assertValueEqual(higher.siteScore(survey(helper, Biomes.PLAINS, SEA_LEVEL + 50), NOWHERE), 1.0, "above to");
        helper.assertValueEqual(lower.siteScore(survey(helper, Biomes.PLAINS, SEA_LEVEL + 10), NOWHERE), 0.75, "from above to prefers lower ground");
        helper.assertTrue(higher.scores().getFirst() instanceof Score.JudgesSighting, "ground_height judges a Sighting");
        helper.succeed();
    }

    static void regionEdgeScoreRisesFromTheNearestEdgeToMaxDistance(GameTestHelper helper) {
        ConstraintsAndScores data = parse(helper, Map.of(), Map.of("edge", "{\"type\": \"region_edge\", \"max_distance\": 64, \"weight\": 1}"));

        helper.assertValueEqual(data.siteScore(survey(helper, 0, 256), NOWHERE), 0.0, "on the lowest edge");
        helper.assertValueEqual(data.siteScore(survey(helper, 32, 256), NOWHERE), 0.5, "halfway to max_distance");
        helper.assertValueEqual(data.siteScore(survey(helper, 480, 256), NOWHERE), 0.5, "halfway from the highest edge");
        helper.assertValueEqual(data.siteScore(survey(helper, 256, 16), NOWHERE), 0.25, "the nearest edge counts");
        helper.assertValueEqual(data.siteScore(survey(helper, 256, 256), NOWHERE), 1.0, "beyond max_distance");
        helper.assertValueEqual(data.siteScore(survey(helper, -256, -480), NOWHERE), 0.5, "halfway in a negative Region");
        helper.assertTrue(data.scores().getFirst() instanceof Score.JudgesSighting, "region_edge judges a Sighting");
        helper.succeed();
    }

    static void waterDistanceScoreFallsWithDistanceToTheNearestWaterBiomeAtSeaLevel(GameTestHelper helper) {
        ConstraintsAndScores data = parse(helper, Map.of(), Map.of("near_river",
                "{\"type\": \"water_distance\", \"biomes\": \"#minecraft:is_river\", \"max_distance\": 128, \"weight\": 1}"));
        Surroundings.BiomeReading river = new Surroundings.BiomeReading(biome(helper, Biomes.RIVER), false);
        Surroundings.BiomeReading tiedRiver = new Surroundings.BiomeReading(biome(helper, Biomes.RIVER), true);
        Surroundings.BiomeReading plains = new Surroundings.BiomeReading(biome(helper, Biomes.PLAINS), false);
        Survey survey = survey(helper, Biomes.PLAINS, 70);

        helper.assertValueEqual(data.siteScore(survey, surroundings((x, z) -> 0, (x, y, z) -> y == SEA_LEVEL && x == 48 && z == -64 ? river : plains)),
                0.375, "river 80 blocks away");
        helper.assertValueEqual(data.siteScore(survey, surroundings((x, z) -> 0, (x, y, z) -> x == 0 && z == 0 ? river : plains)), 1.0, "river beneath");
        helper.assertValueEqual(data.siteScore(survey, surroundings((x, z) -> 0, (x, y, z) -> x == 96 && z == 96 ? river : plains)), 0.0,
                "river beyond max_distance on the diagonal");
        helper.assertValueEqual(data.siteScore(survey, surroundings((x, z) -> 0, (x, y, z) -> x == 0 && z == 0 ? tiedRiver
                : x == 64 && z == 0 ? river : plains)), 0.5, "a river with a Biome Tie never counts");
        helper.assertFalse(data.scores().getFirst() instanceof Score.JudgesSighting, "water_distance needs a full Survey");
        helper.succeed();
    }

    static void nearBiomeScoreFallsWithCellDistanceToTheNearestCellCentreInTheSet(GameTestHelper helper) {
        ConstraintsAndScores data = parse(helper, Map.of(), Map.of("near_forest",
                "{\"type\": \"near_biome\", \"note\": \"Wood\", \"biomes\": \"#minecraft:is_forest\", \"max_cells\": 4, \"weight\": 1}"));
        Surroundings.BiomeReading forest = new Surroundings.BiomeReading(biome(helper, Biomes.FOREST), false);
        Surroundings.BiomeReading tiedForest = new Surroundings.BiomeReading(biome(helper, Biomes.FOREST), true);
        Surroundings.BiomeReading plains = new Surroundings.BiomeReading(biome(helper, Biomes.PLAINS), false);
        Survey survey = survey(helper, Biomes.PLAINS, 70);

        helper.assertValueEqual(data.siteScore(survey, surroundings((x, z) -> 70, (x, y, z) -> y == 70 && x == 16 && z == 16 ? forest : plains)),
                1.0, "forest at the centre of the site's own cell");
        helper.assertValueEqual(data.siteScore(survey, surroundings((x, z) -> 70, (x, y, z) -> x == 80 && z == 16 ? forest : plains)),
                0.5, "forest 2 cells away");
        helper.assertValueEqual(data.siteScore(survey, surroundings((x, z) -> 70, (x, y, z) -> x == 144 && z == 16 ? forest : plains)),
                0.0, "forest at max_cells");
        helper.assertValueEqual(data.siteScore(survey, surroundings((x, z) -> 70, (x, y, z) -> x == 16 && z == 16 ? tiedForest
                : x == 16 && z == -16 ? forest : plains)), 0.75, "a cell centre with a Biome Tie never counts");
        helper.succeed();
    }

    static void nearBiomeConstraintJudgesCellCentresWithinMaxCells(GameTestHelper helper) {
        ConstraintsAndScores nearForest = parse(helper, Map.of("near_forest",
                "{\"type\": \"near_biome\", \"in\": \"#minecraft:is_forest\", \"max_cells\": 2}"), Map.of());
        ConstraintsAndScores awayFromOcean = parse(helper, Map.of("away_from_ocean",
                "{\"type\": \"near_biome\", \"not_in\": \"#minecraft:is_ocean\", \"max_cells\": 2}"), Map.of());
        Surroundings.BiomeReading forest = new Surroundings.BiomeReading(biome(helper, Biomes.FOREST), false);
        Surroundings.BiomeReading tiedForest = new Surroundings.BiomeReading(biome(helper, Biomes.FOREST), true);
        Surroundings.BiomeReading ocean = new Surroundings.BiomeReading(biome(helper, Biomes.OCEAN), false);
        Surroundings.BiomeReading plains = new Surroundings.BiomeReading(biome(helper, Biomes.PLAINS), false);
        Sighting sighting = survey(helper, Biomes.PLAINS, 70).sighting();

        helper.assertTrue(nearForest.passes(sighting, surroundings((x, z) -> 70, (x, y, z) -> x == 80 && z == 16 ? forest : plains)),
                "forest 2 cells away passes in");
        helper.assertFalse(nearForest.passes(sighting, surroundings((x, z) -> 70, (x, y, z) -> x == 112 && z == 16 ? forest : plains)),
                "forest 3 cells away fails in");
        helper.assertFalse(nearForest.passes(sighting, surroundings((x, z) -> 70, (x, y, z) -> x == 16 && z == 16 ? tiedForest : plains)),
                "a cell centre with a Biome Tie never counts");
        helper.assertFalse(awayFromOcean.passes(sighting, surroundings((x, z) -> 70, (x, y, z) -> x == -16 && z == -16 ? ocean : plains)),
                "ocean 1 cell away diagonally fails not_in");
        helper.assertTrue(awayFromOcean.passes(sighting, surroundings((x, z) -> 70, (x, y, z) -> x == 80 && z == 80 ? ocean : plains)),
                "ocean diagonally 2 cells away is beyond max_cells");
        helper.assertTrue(nearForest.constraints().getFirst() instanceof Constraint.JudgesSighting, "near_biome can judge a Sighting");
        helper.succeed();
    }

    static void flatGroundScoreFallsWithTheHeightRangeAroundTheLocation(GameTestHelper helper) {
        ConstraintsAndScores data = parse(helper, Map.of(), Map.of("flat",
                "{\"type\": \"flat_ground\", \"radius\": 16, \"tolerance\": 8, \"weight\": 1}"));
        Survey survey = survey(helper, Biomes.PLAINS, 70);

        helper.assertValueEqual(data.siteScore(survey, surroundings((x, z) -> 70)), 1.0, "flat");
        helper.assertValueEqual(data.siteScore(survey, surroundings((x, z) -> x == 16 && z == -16 ? 72 : x == -16 && z == 0 ? 68 : 70)), 0.5,
                "4 blocks between highest and lowest");
        helper.assertValueEqual(data.siteScore(survey, surroundings((x, z) -> x == 0 && z == 16 ? 90 : 70)), 0.0, "beyond tolerance");
        helper.assertValueEqual(data.siteScore(survey, surroundings((x, z) -> x == 8 && z == 8 ? 90 : 70)), 1.0,
                "ground between the points read is not judged");
        helper.assertFalse(data.scores().getFirst() instanceof Score.JudgesSighting, "flat_ground needs a full Survey");
        helper.succeed();
    }

    static void aSightingIsJudgedOnlyByTheRulesThatCanJudgeIt(GameTestHelper helper) {
        ConstraintsAndScores data = parse(helper,
                Map.of(
                        "not_ocean", "{\"type\": \"surface_biome\", \"not_in\": \"#minecraft:is_ocean\"}",
                        "lush_caves", "{\"type\": \"biome_beneath\", \"in\": \"minecraft:lush_caves\"}"),
                Map.of());
        Sighting plains = survey(helper, Biomes.PLAINS, SEA_LEVEL + 10).sighting();

        helper.assertTrue(data.passes(plains, NOWHERE), "plains passes, the biome_beneath Constraint waiting for a Survey");
        helper.assertFalse(data.passes(new Survey(plains, List.of(), false), NOWHERE), "the Survey of the same location fails biome_beneath");
        helper.assertFalse(data.passes(survey(helper, Biomes.DEEP_OCEAN, SEA_LEVEL + 10).sighting(), NOWHERE), "an ocean fails");
        helper.succeed();
    }

    static void disabledEntriesAreLeftOut(GameTestHelper helper) {
        ConstraintsAndScores data = parse(helper,
                Map.of("not_ocean", "{\"enabled\": false}"),
                Map.of("likes_plains", "{\"type\": \"surface_biome\", \"biomes\": \"minecraft:plains\", \"weight\": 1, \"enabled\": false}"));

        helper.assertValueEqual(data, new ConstraintsAndScores(List.of(), List.of()), "data");
        helper.succeed();
    }

    static void invalidEntriesFailNamingTheEntry(GameTestHelper helper) {
        Map<String, String> invalid = Map.of(
                "unknown_kind", "{\"type\": \"near_village\"}",
                "unknown_biome", "{\"type\": \"surface_biome\", \"in\": \"minecraft:candy_land\"}",
                "unknown_tag", "{\"type\": \"surface_biome\", \"in\": \"#minecraft:is_candy\"}",
                "both_in_and_not_in", "{\"type\": \"surface_biome\", \"in\": \"minecraft:plains\", \"not_in\": \"minecraft:forest\"}",
                "no_cells", "{\"type\": \"near_biome\", \"in\": \"#minecraft:is_forest\", \"max_cells\": 0}",
                "not_an_object", "[]");
        Map<String, String> invalidScores = Map.of(
                "no_reach", "{\"type\": \"water_distance\", \"biomes\": \"#minecraft:is_river\", \"max_distance\": 0, \"weight\": 1}",
                "no_tolerance", "{\"type\": \"flat_ground\", \"radius\": 16, \"tolerance\": 0, \"weight\": 1}");
        invalidScores.forEach((name, text) -> {
            try {
                parse(helper, Map.of(), Map.of(name, text));
                helper.fail(name + " loaded");
            } catch (IllegalArgumentException e) {
                helper.assertTrue(e.getMessage().contains("test:" + name), name + " is named in: " + e.getMessage());
            }
        });
        invalid.forEach((name, text) -> {
            try {
                parse(helper, Map.of(name, text), Map.of());
                helper.fail(name + " loaded");
            } catch (IllegalArgumentException e) {
                helper.assertTrue(e.getMessage().contains("test:" + name), name + " is named in: " + e.getMessage());
            }
        });
        try {
            parse(helper, Map.of(), Map.of("weightless", "{\"type\": \"surface_biome\", \"biomes\": \"minecraft:plains\"}"));
            helper.fail("a Score without a weight loaded");
        } catch (IllegalArgumentException e) {
            helper.assertTrue(e.getMessage().contains("test:weightless"), "weightless is named in: " + e.getMessage());
        }
        helper.succeed();
    }

    static void builtInsLoad(GameTestHelper helper) {
        ConstraintsAndScores data = ConstraintsAndScores.inForce();

        helper.assertFalse(data.constraints().isEmpty(), "Constraints");
        helper.assertFalse(data.scores().isEmpty(), "Scores");
        helper.succeed();
    }

    private static ConstraintsAndScores parse(GameTestHelper helper, Map<String, String> constraints, Map<String, String> scores) {
        return ConstraintsAndScores.parse(
                json(constraints), json(scores), helper.getLevel().registryAccess().lookupOrThrow(Registries.BIOME));
    }

    private static Map<Identifier, JsonElement> json(Map<String, String> files) {
        Map<Identifier, JsonElement> json = new HashMap<>();
        files.forEach((name, text) -> json.put(Identifier.fromNamespaceAndPath("test", name), JsonParser.parseString(text)));
        return json;
    }

    private static Survey survey(GameTestHelper helper, ResourceKey<Biome> surface, int groundHeight, Survey.Beneath... beneath) {
        return new Survey(new Sighting(GRID.regionAt(0, 0), 0, 0, groundHeight, SEA_LEVEL, biome(helper, surface), false), List.of(beneath), false);
    }

    private static Survey survey(GameTestHelper helper, int x, int z) {
        return new Survey(new Sighting(GRID.regionAt(x, z), x, z, SEA_LEVEL + 1, SEA_LEVEL, biome(helper, Biomes.PLAINS), false), List.of(), false);
    }

    private static Surroundings surroundings(GroundHeight heights) {
        return surroundings(heights, (x, y, z) -> {
            throw new UnsupportedOperationException();
        });
    }

    private static Surroundings surroundings(GroundHeight heights, BiomeAt biomes) {
        return new Surroundings() {
            @Override
            public int groundHeight(int x, int z) {
                return heights.at(x, z);
            }

            @Override
            public BiomeReading biomeAt(int x, int y, int z) {
                return biomes.at(x, y, z);
            }
        };
    }

    private interface GroundHeight {
        int at(int x, int z);
    }

    private interface BiomeAt {
        Surroundings.BiomeReading at(int x, int y, int z);
    }

    private static Holder<Biome> biome(GameTestHelper helper, ResourceKey<Biome> key) {
        return helper.getLevel().registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(key);
    }
}
