package io.github.mbarneto.civsim.startsite;

import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;

public record Survey(Sighting sighting, List<Beneath> beneath, boolean biomeTieBeneath) {
    public boolean biomeTie() {
        return sighting.biomeTie() || biomeTieBeneath;
    }

    public record Beneath(Holder<Biome> biome, int highestY) {}
}
