package io.github.mbarneto.civsim.startsite;

import net.minecraft.core.BlockPos;

public record CandidateSite(Region region, BlockPos groundPos, double siteScore) {}
