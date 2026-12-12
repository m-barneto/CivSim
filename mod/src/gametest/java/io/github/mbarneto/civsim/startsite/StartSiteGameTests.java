package io.github.mbarneto.civsim.startsite;

import io.github.mbarneto.civsim.CivSim;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = CivSim.MOD_ID)
public final class StartSiteGameTests {
    private static final int MAX_TICKS = 400;

    private static Map<String, Consumer<GameTestHelper>> testsByName() {
        Map<String, Consumer<GameTestHelper>> tests = new LinkedHashMap<>();
        tests.put("a_blocks_region_is_found_by_floor_division", CandidateSiteGameTest::aBlocksRegionIsFoundByFloorDivision);
        tests.put("region_grid_rejects_invalid_settings", CandidateSiteGameTest::regionGridRejectsInvalidSettings);
        tests.put("exact_ties_go_to_the_lowest_x_then_z", CandidateSiteGameTest::exactTiesGoToTheLowestXThenZ);
        tests.put("region_edge_alone_puts_the_site_away_from_the_edge_whatever_was_searched_before", CandidateSiteGameTest::regionEdgeAlonePutsTheSiteAwayFromTheEdgeWhateverWasSearchedBefore);
        tests.put("a_region_search_records_every_sighting_and_a_survey_at_each_passing_one", CandidateSiteGameTest::aRegionSearchRecordsEverySightingAndASurveyAtEachPassingOne);
        tests.put("a_region_whose_best_site_score_is_below_the_minimum_has_no_candidate_site", CandidateSiteGameTest::aRegionWhoseBestSiteScoreIsBelowTheMinimumHasNoCandidateSite);
        tests.put("a_region_search_names_the_constraint_that_ruled_each_sighting_out", CandidateSiteGameTest::aRegionSearchNamesTheConstraintThatRuledEachSightingOut);
        tests.put("survey_matches_generated_chunks", SurveyorGameTest::surveyMatchesGeneratedChunks);
        tests.put("surface_biome_constraint_judges_the_surface_biome", ConstraintsAndScoresGameTest::surfaceBiomeConstraintJudgesTheSurfaceBiome);
        tests.put("biome_beneath_constraint_judges_biomes_within_its_depth_range", ConstraintsAndScoresGameTest::biomeBeneathConstraintJudgesBiomesWithinItsDepthRange);
        tests.put("ground_height_constraint_keeps_ground_within_min_and_max_of_sea_level", ConstraintsAndScoresGameTest::groundHeightConstraintKeepsGroundWithinMinAndMaxOfSeaLevel);
        tests.put("site_score_is_the_weighted_sum_of_surface_biome_scores", ConstraintsAndScoresGameTest::siteScoreIsTheWeightedSumOfSurfaceBiomeScores);
        tests.put("biome_list_may_mix_tags_and_biomes", ConstraintsAndScoresGameTest::biomeListMayMixTagsAndBiomes);
        tests.put("ground_height_score_rises_linearly_from_from_to_to", ConstraintsAndScoresGameTest::groundHeightScoreRisesLinearlyFromFromToTo);
        tests.put("region_edge_score_rises_from_the_nearest_edge_to_max_distance", ConstraintsAndScoresGameTest::regionEdgeScoreRisesFromTheNearestEdgeToMaxDistance);
        tests.put("water_distance_score_falls_with_distance_to_the_nearest_water_biome_at_sea_level", ConstraintsAndScoresGameTest::waterDistanceScoreFallsWithDistanceToTheNearestWaterBiomeAtSeaLevel);
        tests.put("near_biome_score_falls_with_cell_distance_to_the_nearest_cell_centre_in_the_set", ConstraintsAndScoresGameTest::nearBiomeScoreFallsWithCellDistanceToTheNearestCellCentreInTheSet);
        tests.put("near_biome_constraint_judges_cell_centres_within_max_cells", ConstraintsAndScoresGameTest::nearBiomeConstraintJudgesCellCentresWithinMaxCells);
        tests.put("flat_ground_score_falls_with_the_height_range_around_the_location", ConstraintsAndScoresGameTest::flatGroundScoreFallsWithTheHeightRangeAroundTheLocation);
        tests.put("a_sighting_is_judged_only_by_the_rules_that_can_judge_it", ConstraintsAndScoresGameTest::aSightingIsJudgedOnlyByTheRulesThatCanJudgeIt);
        tests.put("disabled_entries_are_left_out", ConstraintsAndScoresGameTest::disabledEntriesAreLeftOut);
        tests.put("invalid_entries_fail_naming_the_entry", ConstraintsAndScoresGameTest::invalidEntriesFailNamingTheEntry);
        tests.put("built_ins_load", ConstraintsAndScoresGameTest::builtInsLoad);
        tests.put("write_world_gen_fixtures", writingFiles(FixturesGameTest::writeWorldGenFixtures));
        tests.put("write_region_search_fixtures", writingFiles(FixturesGameTest::writeRegionSearchFixtures));
        tests.put("caravan_founds_a_civilization_at_the_nearest_start_site_and_tells_the_ruler", CaravanGameTest::caravanFoundsACivilizationAtTheNearestStartSiteAndTellsTheRuler);
        tests.put("two_rulers_using_caravans_never_receive_the_same_start_site", CaravanGameTest::twoRulersUsingCaravansNeverReceiveTheSameStartSite);
        tests.put("caravan_stays_with_a_clear_message_when_no_start_site_can_be_found", CaravanGameTest::caravanStaysWithAClearMessageWhenNoStartSiteCanBeFound);
        return tests;
    }

    private interface FileWritingTest {
        void run(GameTestHelper helper) throws IOException;
    }

    private static Consumer<GameTestHelper> writingFiles(FileWritingTest test) {
        return helper -> {
            try {
                test.run(helper);
            } catch (IOException failedWrite) {
                throw new UncheckedIOException(failedWrite);
            }
        };
    }

    private static Identifier testId(String name) {
        return Identifier.fromNamespaceAndPath(CivSim.MOD_ID, "start_site_" + name);
    }

    @SubscribeEvent
    public static void registerTestFunctions(RegisterEvent event) {
        testsByName().forEach((name, test) -> event.register(Registries.TEST_FUNCTION, testId(name), () -> test));
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        Holder<TestEnvironmentDefinition<?>> environment = event.registerEnvironment(
                Identifier.fromNamespaceAndPath(CivSim.MOD_ID, "start_site"));
        testsByName().keySet().forEach(name -> event.registerTest(testId(name), new FunctionGameTestInstance(
                ResourceKey.create(Registries.TEST_FUNCTION, testId(name)),
                new TestData<>(environment, Identifier.withDefaultNamespace("empty"), MAX_TICKS, 0, true))));
    }
}
