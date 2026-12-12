package io.github.mbarneto.civsim.startsite;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;

public record Sighting(Region region, int x, int z, int groundHeight, int seaLevel, Holder<Biome> surfaceBiome,
        boolean biomeTie) {}
