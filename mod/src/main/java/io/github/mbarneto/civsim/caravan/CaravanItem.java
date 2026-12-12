package io.github.mbarneto.civsim.caravan;

import io.github.mbarneto.civsim.CivSim;
import io.github.mbarneto.civsim.PlayerRuler;
import io.github.mbarneto.civsim.startsite.CandidateSite;
import io.github.mbarneto.civsim.startsite.StartSiteFinder;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = CivSim.MOD_ID)
public final class CaravanItem extends Item {
    public static final ResourceKey<Item> ID = ResourceKey.create(Registries.ITEM,
            Identifier.fromNamespaceAndPath(CivSim.MOD_ID, "caravan"));

    private CaravanItem(Item.Properties properties) {
        super(properties);
    }

    @SubscribeEvent
    static void register(RegisterEvent event) {
        event.register(Registries.ITEM, ID.identifier(), () -> new CaravanItem(new Item.Properties().setId(ID)));
    }

    @SubscribeEvent
    static void addToCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(BuiltInRegistries.ITEM.getValueOrThrow(ID));
        }
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer ruler)) {
            return InteractionResult.SUCCESS;
        }
        if (level.dimension() != Level.OVERWORLD) {
            ruler.sendSystemMessage(Component.literal(
                    "A Caravan can only set out in the Overworld. The Caravan stays with you."));
            return InteractionResult.FAIL;
        }
        return sendCaravan(ruler, ruler.getItemInHand(hand), StartSiteFinder.ofOverworld(ruler.level().getServer()));
    }

    public static InteractionResult sendCaravan(ServerPlayer ruler, ItemStack caravan,
            Optional<StartSiteFinder> startSiteFinder) {
        if (startSiteFinder.isEmpty()) {
            ruler.sendSystemMessage(Component.literal("No Start Site can be found: the Start Site Finder cannot"
                    + " read how this world's Overworld is generated. The Caravan stays with you."));
            return InteractionResult.FAIL;
        }
        Optional<CandidateSite> startSite = startSiteFinder.get().claimNearest(ruler.getBlockX(), ruler.getBlockZ());
        if (startSite.isEmpty()) {
            ruler.sendSystemMessage(Component.literal("No Start Site can be found: there is no unclaimed Start Site"
                    + " near here. The Caravan stays with you."));
            return InteractionResult.FAIL;
        }
        BlockPos startSitePos = startSite.get().groundPos();
        caravan.consume(1, ruler);
        PlayerRuler playerRuler = new PlayerRuler(ruler.getUUID());
        MinecraftServer server = ruler.level().getServer();
        CivSim.civilizations().found(startSitePos.getX(), startSitePos.getZ(), playerRuler,
                civilization -> playerRuler.tell(server, Component.literal("Your Caravan has arrived: Civilization "
                        + civilization.id() + " is founded at its Start Site (" + startSitePos.getX() + ", "
                        + startSitePos.getY() + ", " + startSitePos.getZ() + ")")));
        return InteractionResult.SUCCESS;
    }
}
