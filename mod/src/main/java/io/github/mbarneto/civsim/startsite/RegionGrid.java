package io.github.mbarneto.civsim.startsite;

import net.minecraft.util.Mth;

public record RegionGrid(int size, int coarseSpacing) {
    public RegionGrid {
        if (size < 1 || !Mth.isPowerOfTwo(size)) {
            throw new IllegalArgumentException("Region size must be a power of two, not " + size);
        }
        if (coarseSpacing < 1 || !Mth.isPowerOfTwo(coarseSpacing) || coarseSpacing > size) {
            throw new IllegalArgumentException(
                    "Coarse Spacing must be a power of two no more than the Region size, not " + coarseSpacing);
        }
    }

    public Region regionAt(int x, int z) {
        return new Region(this, Math.floorDiv(x, size), Math.floorDiv(z, size));
    }
}
