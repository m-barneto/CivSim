package io.github.mbarneto.civsim.startsite;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;

public final class CandidateSiteGameTest {
    private static final RegionGrid GRID = new RegionGrid(512, 32);

    static void aBlocksRegionIsFoundByFloorDivision(GameTestHelper helper) {
        helper.assertValueEqual(GRID.regionAt(0, 0), new Region(GRID, 0, 0), "origin");
        helper.assertValueEqual(GRID.regionAt(511, 512), new Region(GRID, 0, 1), "edges");
        helper.assertValueEqual(GRID.regionAt(-1, -1), new Region(GRID, -1, -1), "just below the origin");
        helper.assertValueEqual(GRID.regionAt(-512, -513), new Region(GRID, -1, -2), "negative edges");
        helper.succeed();
    }

    static void regionGridRejectsInvalidSettings(GameTestHelper helper) {
        List<int[]> invalid = List.of(
                new int[] {500, 32},
                new int[] {0, 32},
                new int[] {512, 24},
                new int[] {512, 1024},
                new int[] {512, 0});
        for (int[] settings : invalid) {
            try {
                new RegionGrid(settings[0], settings[1]);
                helper.fail(Arrays.toString(settings) + " was accepted");
            } catch (IllegalArgumentException expected) {
            }
        }
        new RegionGrid(512, 512);
        new RegionGrid(2, 1);
        new RegionGrid(512, 4);
        helper.succeed();
    }

    static void exactTiesGoToTheLowestXThenZ(GameTestHelper helper) {
        Surveyor surveyor = SurveyorGameTest.Overworld.of(helper).surveyor(GRID);
        Region region = new Region(GRID, -1, -1);

        CandidateSite site = RegionSearch.of(region, surveyor, new ConstraintsAndScores(List.of(), List.of()), 0).candidateSite().orElseThrow();

        int ground = surveyor.sight(-496, -496).groundHeight();
        helper.assertValueEqual(site, new CandidateSite(region, new BlockPos(-496, ground, -496), 0.0), "Candidate Site");
        helper.succeed();
    }

    static void regionEdgeAlonePutsTheSiteAwayFromTheEdgeWhateverWasSearchedBefore(GameTestHelper helper) {
        Surveyor surveyor = SurveyorGameTest.Overworld.of(helper).surveyor(GRID);
        ConstraintsAndScores edge = new ConstraintsAndScores(List.of(), List.of(new Score.RegionEdge(64, 1)));
        Region region = new Region(GRID, 3, -2);

        CandidateSite first = RegionSearch.of(region, surveyor, edge, 0).candidateSite().orElseThrow();
        RegionSearch.of(new Region(GRID, 2, -2), surveyor, edge, 0);
        CandidateSite again = RegionSearch.of(region, surveyor, edge, 0).candidateSite().orElseThrow();

        int ground = surveyor.sight(1616, -944).groundHeight();
        helper.assertValueEqual(first, new CandidateSite(region, new BlockPos(1616, ground, -944), 1.0), "Candidate Site");
        helper.assertValueEqual(again, first, "the same site after searching another Region");
        helper.succeed();
    }

    static void aRegionSearchRecordsEverySightingAndASurveyAtEachPassingOne(GameTestHelper helper) {
        Surveyor surveyor = SurveyorGameTest.Overworld.of(helper).surveyor(GRID);

        RegionSearch search = RegionSearch.of(new Region(GRID, 0, 0), surveyor, new ConstraintsAndScores(List.of(), List.of(new Score.RegionEdge(64, 1))), 0);

        helper.assertValueEqual(search.sightings().size(), 256, "Sightings, 16 by 16");
        helper.assertValueEqual(search.surveys().size(), (int) search.sightings().stream().filter(s -> !s.sighting().biomeTie()).count(), "a Survey at every Sighting without a Biome Tie");
        helper.assertValueEqual(search.surveys().getFirst().survey().sighting().x(), 16, "first Survey x");
        helper.assertValueEqual(search.surveys().getFirst().survey().sighting().z(), 16, "first Survey z");
        helper.assertTrue(search.surveys().stream().allMatch(s -> s.ruledOutBy().isEmpty()), "no Constraint rules a Survey out");
        CandidateSite site = search.candidateSite().orElseThrow();
        helper.assertValueEqual(site.groundPos().getX(), 80, "Candidate Site x");
        helper.assertValueEqual(site.groundPos().getZ(), 80, "Candidate Site z");
        helper.assertValueEqual(site.siteScore(), 1.0, "Site Score");
        helper.succeed();
    }

    static void aRegionWhoseBestSiteScoreIsBelowTheMinimumHasNoCandidateSite(GameTestHelper helper) {
        Surveyor surveyor = SurveyorGameTest.Overworld.of(helper).surveyor(GRID);
        ConstraintsAndScores edge = new ConstraintsAndScores(List.of(), List.of(new Score.RegionEdge(64, 1)));
        Region region = new Region(GRID, 0, 0);

        helper.assertValueEqual(RegionSearch.of(region, surveyor, edge, 1.0).candidateSite().map(CandidateSite::siteScore), Optional.of(1.0), "at the minimum");
        helper.assertValueEqual(RegionSearch.of(region, surveyor, edge, 1.5).candidateSite(), Optional.empty(), "below the minimum");
        helper.succeed();
    }

    static void aRegionSearchNamesTheConstraintThatRuledEachSightingOut(GameTestHelper helper) {
        Surveyor surveyor = SurveyorGameTest.Overworld.of(helper).surveyor(GRID);
        Constraint anywhere = new Constraint.GroundHeight(-10_000, 10_000);
        Constraint nowhere = new Constraint.GroundHeight(10_000, 10_000);

        RegionSearch search = RegionSearch.of(new Region(GRID, 0, 0), surveyor, new ConstraintsAndScores(List.of(anywhere, nowhere, nowhere), List.of()), 0);

        helper.assertTrue(search.sightings().stream().allMatch(c -> c.ruledOutBy().equals(Optional.of(nowhere))), "ruled out by nowhere");
        helper.assertValueEqual(search.surveys(), List.of(), "Surveys");
        helper.assertValueEqual(search.candidateSite(), Optional.empty(), "Candidate Site");
        helper.succeed();
    }
}
