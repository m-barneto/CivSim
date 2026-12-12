package io.github.mbarneto.civsim.startsite;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.mbarneto.civsim.CivSim;
import io.github.mbarneto.civsim.SavedRecords;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

@EventBusSubscriber(modid = CivSim.MOD_ID)
public final class StartSiteFinder {
    private record ClaimedRegion(int regionX, int regionZ) {
        static final Codec<ClaimedRegion> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.INT.fieldOf("region_x").forGetter(ClaimedRegion::regionX),
                Codec.INT.fieldOf("region_z").forGetter(ClaimedRegion::regionZ))
                .apply(fields, ClaimedRegion::new));

        static ClaimedRegion of(Region region) {
            return new ClaimedRegion(region.x(), region.z());
        }
    }

    public static final RegionGrid REGION_GRID = new RegionGrid(512, 32);
    public static final double MINIMUM_SITE_SCORE = 0;
    private static final int FARTHEST_RING_OF_REGIONS_SEARCHED = 4;
    private static final SavedDataType<SavedRecords<ClaimedRegion, ClaimedRegion>> REGIONS_WITH_CLAIMED_SITE =
            SavedRecords.type("regions_with_claimed_start_site", ClaimedRegion.CODEC, claimedRegion -> claimedRegion);

    private static Optional<StartSiteFinder> ofOverworld;

    private final Surveyor surveyor;
    private final RegionGrid grid;
    private final Supplier<ConstraintsAndScores> constraintsAndScoresInForce;
    private final SavedRecords<ClaimedRegion, ClaimedRegion> regionsWithClaimedSite;

    public StartSiteFinder(Surveyor surveyor, Supplier<ConstraintsAndScores> constraintsAndScoresInForce) {
        this(surveyor, constraintsAndScoresInForce, REGIONS_WITH_CLAIMED_SITE.constructor().get());
    }

    private StartSiteFinder(Surveyor surveyor, Supplier<ConstraintsAndScores> constraintsAndScoresInForce,
            SavedRecords<ClaimedRegion, ClaimedRegion> regionsWithClaimedSite) {
        this.surveyor = surveyor;
        this.grid = surveyor.grid();
        this.constraintsAndScoresInForce = constraintsAndScoresInForce;
        this.regionsWithClaimedSite = regionsWithClaimedSite;
    }

    public static Optional<StartSiteFinder> ofOverworld(MinecraftServer server) {
        if (ofOverworld == null) {
            ServerLevel overworld = server.overworld();
            ChunkGenerator generator = overworld.getChunkSource().getGenerator();
            Holder.Reference<MultiNoiseBiomeSourceParameterList> overworldBiomeTable = server.registryAccess()
                    .lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                    .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD);
            ofOverworld = Surveyor.usesBiomeTable(generator, overworldBiomeTable)
                    ? Optional.of(new StartSiteFinder(
                            new Surveyor(generator, overworldBiomeTable, overworld.getChunkSource().randomState(),
                                    overworld, REGION_GRID),
                            ConstraintsAndScores::inForce,
                            SavedRecords.ofOverworld(server, REGIONS_WITH_CLAIMED_SITE)))
                    : Optional.empty();
        }
        return ofOverworld;
    }

    @SubscribeEvent
    static void forgetClaimedStartSites(ServerStoppedEvent event) {
        ofOverworld = null;
    }

    public Optional<CandidateSite> claimNearest(int originX, int originZ) {
        Region originRegion = grid.regionAt(originX, originZ);
        int fromMinX = originX - originRegion.minBlockX();
        int fromMinZ = originZ - originRegion.minBlockZ();
        long distanceToLeaveOriginRegion = Math.min(
                Math.min(fromMinX, grid.size() - fromMinX), Math.min(fromMinZ, grid.size() - fromMinZ));
        ConstraintsAndScores constraintsAndScores = constraintsAndScoresInForce.get();
        Optional<CandidateSite> nearest = Optional.empty();
        long nearestDistanceSquared = Long.MAX_VALUE;
        for (int ring = 0; ring <= FARTHEST_RING_OF_REGIONS_SEARCHED; ring++) {
            long leastDistanceToRing = ring == 0 ? 0 : distanceToLeaveOriginRegion + (long) (ring - 1) * grid.size();
            if (nearestDistanceSquared <= leastDistanceToRing * leastDistanceToRing) {
                break;
            }
            for (int regionX = originRegion.x() - ring; regionX <= originRegion.x() + ring; regionX++) {
                for (int regionZ = originRegion.z() - ring; regionZ <= originRegion.z() + ring; regionZ++) {
                    Region region = new Region(grid, regionX, regionZ);
                    boolean onRing = Math.max(Math.abs(regionX - originRegion.x()),
                            Math.abs(regionZ - originRegion.z())) == ring;
                    if (!onRing || regionsWithClaimedSite.contains(ClaimedRegion.of(region))) {
                        continue;
                    }
                    Optional<CandidateSite> candidateSite = RegionSearch
                            .of(region, surveyor, constraintsAndScores, MINIMUM_SITE_SCORE).candidateSite();
                    if (candidateSite.isPresent()) {
                        long dx = candidateSite.get().groundPos().getX() - originX;
                        long dz = candidateSite.get().groundPos().getZ() - originZ;
                        if (dx * dx + dz * dz < nearestDistanceSquared) {
                            nearestDistanceSquared = dx * dx + dz * dz;
                            nearest = candidateSite;
                        }
                    }
                }
            }
        }
        nearest.ifPresent(site -> regionsWithClaimedSite.put(ClaimedRegion.of(site.region())));
        return nearest;
    }
}
