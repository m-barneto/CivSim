package io.github.mbarneto.civsim.startsite;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import net.minecraft.util.GsonHelper;

public sealed interface Score {
    double weight();

    double value(Survey survey, Surroundings surroundings);

    sealed interface JudgesSighting extends Score {
        double value(Sighting sighting);

        @Override
        default double value(Survey survey, Surroundings surroundings) {
            return value(survey.sighting());
        }
    }

    record SurfaceBiome(BiomeSet biomes, double weight) implements JudgesSighting {
        @Override
        public double value(Sighting sighting) {
            return biomes.contains(sighting.surfaceBiome()) ? 1 : 0;
        }
    }

    record GroundHeight(int worstAboveSeaLevel, int bestAboveSeaLevel, double weight) implements JudgesSighting {
        @Override
        public double value(Sighting sighting) {
            int heightAboveSeaLevel = sighting.groundHeight() - sighting.seaLevel();
            return Math.clamp(
                    (heightAboveSeaLevel - worstAboveSeaLevel) / (double) (bestAboveSeaLevel - worstAboveSeaLevel),
                    0.0, 1.0);
        }
    }

    record RegionEdge(int maxDistance, double weight) implements JudgesSighting {
        @Override
        public double value(Sighting sighting) {
            Region region = sighting.region();
            int size = region.grid().size();
            int fromMinX = sighting.x() - region.minBlockX();
            int fromMinZ = sighting.z() - region.minBlockZ();
            int distanceToNearestEdge = Math.min(
                    Math.min(fromMinX, size - fromMinX), Math.min(fromMinZ, size - fromMinZ));
            return Math.min(distanceToNearestEdge / (double) maxDistance, 1);
        }
    }

    record WaterDistance(BiomeSet biomes, int maxDistance, double weight) implements Score {
        private static final int BLOCKS_BETWEEN_READINGS = 16;

        @Override
        public double value(Survey survey, Surroundings surroundings) {
            Sighting sighting = survey.sighting();
            int steps = maxDistance / BLOCKS_BETWEEN_READINGS;
            List<int[]> offsets = new ArrayList<>();
            for (int i = -steps; i <= steps; i++) {
                for (int j = -steps; j <= steps; j++) {
                    int dx = i * BLOCKS_BETWEEN_READINGS;
                    int dz = j * BLOCKS_BETWEEN_READINGS;
                    if (dx * dx + dz * dz <= maxDistance * maxDistance) {
                        offsets.add(new int[] {dx, dz, dx * dx + dz * dz});
                    }
                }
            }
            offsets.sort(Comparator.comparingInt(offset -> offset[2]));
            for (int[] offset : offsets) {
                Surroundings.BiomeReading reading = surroundings.biomeAt(
                        sighting.x() + offset[0], sighting.seaLevel(), sighting.z() + offset[1]);
                if (!reading.tie() && biomes.contains(reading.biome())) {
                    return 1 - Math.sqrt(offset[2]) / maxDistance;
                }
            }
            return 0;
        }
    }

    record FlatGround(int radius, int tolerance, double weight) implements Score {
        @Override
        public double value(Survey survey, Surroundings surroundings) {
            Sighting sighting = survey.sighting();
            int lowest = sighting.groundHeight();
            int highest = lowest;
            for (int dx = -radius; dx <= radius; dx += radius) {
                for (int dz = -radius; dz <= radius; dz += radius) {
                    if (dx != 0 || dz != 0) {
                        int height = surroundings.groundHeight(sighting.x() + dx, sighting.z() + dz);
                        lowest = Math.min(lowest, height);
                        highest = Math.max(highest, height);
                    }
                }
            }
            return Math.clamp(1 - (highest - lowest) / (double) tolerance, 0.0, 1.0);
        }
    }

    record NearBiome(BiomeSet biomes, int maxCells, double weight) implements Score {
        @Override
        public double value(Survey survey, Surroundings surroundings) {
            return 1 - surroundings.cellsToNearest(biomes, maxCells, survey.sighting()).orElse(maxCells) / maxCells;
        }
    }

    static Score parse(JsonObject json, Function<JsonElement, BiomeSet> biomes) {
        String type = GsonHelper.getAsString(json, "type");
        double weight = GsonHelper.getAsDouble(json, "weight");
        GsonHelper.getAsString(json, "note", "");
        return switch (type) {
            case "surface_biome" -> new SurfaceBiome(biomes.apply(GsonHelper.getNonNull(json, "biomes")), weight);
            case "ground_height" -> {
                int from = GsonHelper.getAsInt(json, "from");
                int to = GsonHelper.getAsInt(json, "to");
                if (from == to) {
                    throw new JsonSyntaxException("from and to must differ");
                }
                yield new GroundHeight(from, to, weight);
            }
            case "region_edge" -> new RegionEdge(positive(json, "max_distance"), weight);
            case "water_distance" -> new WaterDistance(
                    biomes.apply(GsonHelper.getNonNull(json, "biomes")), positive(json, "max_distance"), weight);
            case "flat_ground" -> new FlatGround(positive(json, "radius"), positive(json, "tolerance"), weight);
            case "near_biome" -> new NearBiome(
                    biomes.apply(GsonHelper.getNonNull(json, "biomes")), positive(json, "max_cells"), weight);
            default -> throw new JsonSyntaxException("Unknown Score type " + type);
        };
    }

    private static int positive(JsonObject json, String key) {
        int value = GsonHelper.getAsInt(json, key);
        if (value < 1) {
            throw new JsonSyntaxException(key + " must be at least 1");
        }
        return value;
    }
}
