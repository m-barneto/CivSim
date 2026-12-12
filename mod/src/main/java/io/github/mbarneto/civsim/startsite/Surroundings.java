package io.github.mbarneto.civsim.startsite;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalDouble;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;

public interface Surroundings {
    int groundHeight(int x, int z);

    BiomeReading biomeAt(int x, int y, int z);

    default BiomeReading surfaceBiomeAt(int x, int z) {
        return biomeAt(x, groundHeight(x, z), z);
    }

    default OptionalDouble cellsToNearest(BiomeSet biomes, int maxCells, Sighting sighting) {
        int spacing = sighting.region().grid().coarseSpacing();
        int cellX = Math.floorDiv(sighting.x(), spacing);
        int cellZ = Math.floorDiv(sighting.z(), spacing);
        List<int[]> cellOffsets = new ArrayList<>();
        for (int i = -maxCells; i <= maxCells; i++) {
            for (int j = -maxCells; j <= maxCells; j++) {
                if (i * i + j * j <= maxCells * maxCells) {
                    cellOffsets.add(new int[] {i, j, i * i + j * j});
                }
            }
        }
        cellOffsets.sort(Comparator.comparingInt(offset -> offset[2]));
        for (int[] offset : cellOffsets) {
            BiomeReading reading = surfaceBiomeAt(
                    (cellX + offset[0]) * spacing + spacing / 2, (cellZ + offset[1]) * spacing + spacing / 2);
            if (!reading.tie() && biomes.contains(reading.biome())) {
                return OptionalDouble.of(Math.sqrt(offset[2]));
            }
        }
        return OptionalDouble.empty();
    }

    record BiomeReading(Holder<Biome> biome, boolean tie) {}
}
