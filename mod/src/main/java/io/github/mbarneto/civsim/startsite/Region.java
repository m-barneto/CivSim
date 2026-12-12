package io.github.mbarneto.civsim.startsite;

public record Region(RegionGrid grid, int x, int z) {
    public int minBlockX() {
        return x * grid.size();
    }

    public int minBlockZ() {
        return z * grid.size();
    }
}
