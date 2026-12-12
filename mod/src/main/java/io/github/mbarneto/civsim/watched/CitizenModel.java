package io.github.mbarneto.civsim.watched;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;

public final class CitizenModel extends Villager {
    public static final String TAG = "civsim_citizen_model";

    public CitizenModel(ServerLevel level, int citizenId, double x, double y, double z) {
        super(EntityTypes.VILLAGER, level);
        setNoAi(true);
        setNoGravity(true);
        setSilent(true);
        setPermanentlyInvulnerable(true);
        setCanPickUpLoot(false);
        setCustomName(Component.literal("Citizen " + citizenId));
        addTag(TAG);
        snapTo(x, y, z);
    }

    public void standFacingTheWayItCame(double x, double y, double z) {
        double movedX = x - getX();
        double movedZ = z - getZ();
        float yaw = movedX == 0 && movedZ == 0 ? getYRot() : (float) Mth.atan2(-movedX, movedZ) * Mth.RAD_TO_DEG;
        snapTo(x, y, z, yaw, 0);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        return InteractionResult.PASS;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canUsePortal(boolean ignorePassenger) {
        return false;
    }
}
