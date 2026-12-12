package io.github.mbarneto.civsim.startsite;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import java.util.function.Function;
import net.minecraft.util.GsonHelper;

public sealed interface Constraint {
    boolean test(Survey survey, Surroundings surroundings);

    sealed interface JudgesSighting extends Constraint {
        boolean test(Sighting sighting, Surroundings surroundings);

        @Override
        default boolean test(Survey survey, Surroundings surroundings) {
            return test(survey.sighting(), surroundings);
        }
    }

    record SurfaceBiome(BiomeSet biomes, boolean in) implements JudgesSighting {
        @Override
        public boolean test(Sighting sighting, Surroundings surroundings) {
            return biomes.contains(sighting.surfaceBiome()) == in;
        }
    }

    record BiomeBeneath(BiomeSet biomes, boolean in, int minDepth, int maxDepth) implements Constraint {
        @Override
        public boolean test(Survey survey, Surroundings surroundings) {
            return survey.beneath().stream().anyMatch(beneath -> {
                int depth = survey.sighting().groundHeight() - beneath.highestY();
                return depth >= minDepth && depth <= maxDepth && biomes.contains(beneath.biome());
            }) == in;
        }
    }

    record GroundHeight(int minAboveSeaLevel, int maxAboveSeaLevel) implements JudgesSighting {
        @Override
        public boolean test(Sighting sighting, Surroundings surroundings) {
            int heightAboveSeaLevel = sighting.groundHeight() - sighting.seaLevel();
            return heightAboveSeaLevel >= minAboveSeaLevel && heightAboveSeaLevel <= maxAboveSeaLevel;
        }
    }

    record NearBiome(BiomeSet biomes, boolean in, int maxCells) implements JudgesSighting {
        @Override
        public boolean test(Sighting sighting, Surroundings surroundings) {
            return surroundings.cellsToNearest(biomes, maxCells, sighting).isPresent() == in;
        }
    }

    static Constraint parse(JsonObject json, Function<JsonElement, BiomeSet> biomes) {
        String type = GsonHelper.getAsString(json, "type");
        return switch (type) {
            case "surface_biome" -> {
                boolean in = inOrNotIn(json);
                yield new SurfaceBiome(biomes.apply(json.get(in ? "in" : "not_in")), in);
            }
            case "biome_beneath" -> {
                boolean in = inOrNotIn(json);
                yield new BiomeBeneath(
                        biomes.apply(json.get(in ? "in" : "not_in")),
                        in,
                        GsonHelper.getAsInt(json, "min_depth", 0),
                        GsonHelper.getAsInt(json, "max_depth", Integer.MAX_VALUE));
            }
            case "ground_height" -> new GroundHeight(
                    GsonHelper.getAsInt(json, "min", Integer.MIN_VALUE),
                    GsonHelper.getAsInt(json, "max", Integer.MAX_VALUE));
            case "near_biome" -> {
                boolean in = inOrNotIn(json);
                int maxCells = GsonHelper.getAsInt(json, "max_cells");
                if (maxCells < 1) {
                    throw new JsonSyntaxException("max_cells must be at least 1");
                }
                yield new NearBiome(biomes.apply(json.get(in ? "in" : "not_in")), in, maxCells);
            }
            default -> throw new JsonSyntaxException("Unknown Constraint type " + type);
        };
    }

    private static boolean inOrNotIn(JsonObject json) {
        boolean in = json.has("in");
        if (in == json.has("not_in")) {
            throw new JsonSyntaxException("Expected exactly one of in or not_in");
        }
        return in;
    }
}
