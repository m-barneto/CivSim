package io.github.mbarneto.civsim.startsite;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;

public record RegionSearch(Region region, List<JudgedSighting> sightings, List<JudgedSurvey> surveys,
        Optional<CandidateSite> candidateSite) {
    public record JudgedSighting(Sighting sighting, Optional<Constraint> ruledOutBy) {}

    public record JudgedSurvey(Survey survey, Optional<Constraint> ruledOutBy, double siteScore) {}

    private static final Comparator<CandidateSite> BEST_FIRST = Comparator.comparingDouble(CandidateSite::siteScore)
            .reversed()
            .thenComparingInt(site -> site.groundPos().getX())
            .thenComparingInt(site -> site.groundPos().getZ());

    public static RegionSearch of(Region region, Surveyor surveyor, ConstraintsAndScores constraintsAndScores,
            double minimumSiteScore) {
        RegionGrid grid = region.grid();
        int halfCell = grid.coarseSpacing() / 2;
        int cellsAcross = grid.size() / grid.coarseSpacing();
        List<Sighting> sighted = IntStream.range(0, cellsAcross * cellsAcross).parallel()
                .mapToObj(cell -> surveyor.sight(
                        region.minBlockX() + halfCell + cell / cellsAcross * grid.coarseSpacing(),
                        region.minBlockZ() + halfCell + cell % cellsAcross * grid.coarseSpacing()))
                .toList();
        List<JudgedSighting> sightings = sighted.parallelStream()
                .map(sighting -> new JudgedSighting(sighting, constraintsAndScores.ruledOutBy(sighting, surveyor)))
                .toList();
        List<JudgedSurvey> surveys = sightings.parallelStream()
                .filter(judged -> judged.ruledOutBy().isEmpty() && !judged.sighting().biomeTie())
                .map(judged -> {
                    Survey survey = surveyor.survey(judged.sighting().x(), judged.sighting().z());
                    return new JudgedSurvey(survey, constraintsAndScores.ruledOutBy(survey, surveyor),
                            constraintsAndScores.siteScore(survey, surveyor));
                })
                .toList();
        Optional<CandidateSite> candidateSite = surveys.stream()
                .filter(judged -> judged.ruledOutBy().isEmpty() && !judged.survey().biomeTie())
                .map(judged -> {
                    Sighting sighting = judged.survey().sighting();
                    return new CandidateSite(region,
                            new BlockPos(sighting.x(), sighting.groundHeight(), sighting.z()), judged.siteScore());
                })
                .min(BEST_FIRST)
                .filter(site -> site.siteScore() >= minimumSiteScore);
        return new RegionSearch(region, sightings, surveys, candidateSite);
    }
}
