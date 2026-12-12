package io.github.mbarneto.civsim.startsite;

import com.mojang.authlib.GameProfile;
import io.github.mbarneto.civsim.CivSim;
import io.github.mbarneto.civsim.Civilization;
import io.github.mbarneto.civsim.PlayerRuler;
import io.github.mbarneto.civsim.caravan.CaravanItem;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;

public final class CaravanGameTest {
    private static final int ORIGIN_X = 100;
    private static final int ORIGIN_Z = 100;
    private static final Pattern ARRIVAL = Pattern.compile(
            "Your Caravan has arrived: Civilization (\\d+) is founded at its Start Site \\((-?\\d+), (-?\\d+), (-?\\d+)\\)");

    static void caravanFoundsACivilizationAtTheNearestStartSiteAndTellsTheRuler(GameTestHelper helper) {
        paceTicksToTheEngine(helper);
        Surveyor surveyor = SurveyorGameTest.Overworld.of(helper).surveyor(StartSiteFinder.REGION_GRID);
        BlockPos nearestStartSite = new StartSiteFinder(surveyor, ConstraintsAndScores::inForce)
                .claimNearest(ORIGIN_X, ORIGIN_Z).orElseThrow().groundPos();
        MockRuler ruler = MockRuler.join(helper, "CaravanRuler");
        ItemStack caravan = caravan();

        InteractionResult result = CaravanItem.sendCaravan(ruler.player(), caravan,
                Optional.of(new StartSiteFinder(surveyor, ConstraintsAndScores::inForce)));

        helper.assertValueEqual(result, InteractionResult.SUCCESS, "result of using the caravan item");
        helper.assertTrue(caravan.isEmpty(), "the caravan item is consumed");
        helper.succeedWhen(() -> {
            Arrival arrival = ruler.arrival(helper);
            helper.assertValueEqual(arrival.startSite(), nearestStartSite, "Start Site the Ruler is told");
            Civilization civilization = CivSim.civilizations().byId(arrival.civilizationId()).orElseThrow();
            helper.assertValueEqual(civilization.settlementX(), nearestStartSite.getX(), "Settlement x");
            helper.assertValueEqual(civilization.settlementZ(), nearestStartSite.getZ(), "Settlement z");
            helper.assertValueEqual(civilization.ruler(), new PlayerRuler(ruler.player().getUUID()), "Ruler");
            ruler.leave();
        });
    }

    static void twoRulersUsingCaravansNeverReceiveTheSameStartSite(GameTestHelper helper) {
        paceTicksToTheEngine(helper);
        StartSiteFinder finder = new StartSiteFinder(
                SurveyorGameTest.Overworld.of(helper).surveyor(StartSiteFinder.REGION_GRID),
                ConstraintsAndScores::inForce);
        MockRuler first = MockRuler.join(helper, "FirstRuler");
        MockRuler second = MockRuler.join(helper, "SecondRuler");

        CaravanItem.sendCaravan(first.player(), caravan(), Optional.of(finder));
        CaravanItem.sendCaravan(second.player(), caravan(), Optional.of(finder));

        helper.succeedWhen(() -> {
            Arrival firstArrival = first.arrival(helper);
            Arrival secondArrival = second.arrival(helper);
            helper.assertFalse(firstArrival.startSite().equals(secondArrival.startSite()),
                    "both Rulers were sent to " + firstArrival.startSite());
            helper.assertFalse(firstArrival.civilizationId() == secondArrival.civilizationId(),
                    "both Rulers lead Civilization " + firstArrival.civilizationId());
            helper.assertFalse(
                    StartSiteFinder.REGION_GRID.regionAt(firstArrival.startSite().getX(), firstArrival.startSite().getZ())
                            .equals(StartSiteFinder.REGION_GRID.regionAt(
                                    secondArrival.startSite().getX(), secondArrival.startSite().getZ())),
                    "both Start Sites are in one Region");
            first.leave();
            second.leave();
        });
    }

    static void caravanStaysWithAClearMessageWhenNoStartSiteCanBeFound(GameTestHelper helper) {
        MockRuler ruler = MockRuler.join(helper, "StrandedRuler");
        ItemStack caravan = caravan();
        ruler.player().setItemInHand(InteractionHand.MAIN_HAND, caravan);

        InteractionResult onSuperflat = caravan.use(helper.getLevel(), ruler.player(), InteractionHand.MAIN_HAND);

        helper.assertValueEqual(onSuperflat, InteractionResult.FAIL, "result of using the caravan item on superflat");
        helper.assertValueEqual(ruler.told(), List.of("No Start Site can be found: the Start Site Finder cannot read"
                + " how this world's Overworld is generated. The Caravan stays with you."), "told on superflat");
        helper.assertValueEqual(ruler.player().getMainHandItem().getCount(), 1, "caravan items left on superflat");

        StartSiteFinder findsNothing = new StartSiteFinder(
                SurveyorGameTest.Overworld.of(helper).surveyor(StartSiteFinder.REGION_GRID),
                () -> new ConstraintsAndScores(List.of(new Constraint.GroundHeight(10_000, 10_000)), List.of()));

        InteractionResult withNoCandidateSites = CaravanItem.sendCaravan(ruler.player(), caravan,
                Optional.of(findsNothing));

        helper.assertValueEqual(withNoCandidateSites, InteractionResult.FAIL,
                "result of using the caravan item with no Candidate Sites");
        helper.assertValueEqual(ruler.told().getLast(), "No Start Site can be found: there is no unclaimed Start Site"
                + " near here. The Caravan stays with you.", "told with no Candidate Sites");
        helper.assertValueEqual(caravan.getCount(), 1, "caravan items left with no Candidate Sites");
        ruler.leave();
        helper.succeed();
    }

    private static ItemStack caravan() {
        return new ItemStack(BuiltInRegistries.ITEM.getValueOrThrow(CaravanItem.ID));
    }

    private static void paceTicksToTheEngine(GameTestHelper helper) {
        helper.onEachTick(() -> {
            try {
                Thread.sleep(50);
            } catch (InterruptedException interruption) {
                throw new IllegalStateException(interruption);
            }
        });
    }

    private record Arrival(int civilizationId, BlockPos startSite) {}

    private record MockRuler(ServerPlayer player, EmbeddedChannel channel, List<String> toldSoFar) {
        static MockRuler join(GameTestHelper helper, String name) {
            MinecraftServer server = helper.getLevel().getServer();
            CommonListenerCookie cookie = CommonListenerCookie.createInitial(
                    new GameProfile(UUID.randomUUID(), name), false);
            ServerPlayer player = new ServerPlayer(server, helper.getLevel(), cookie.gameProfile(),
                    cookie.clientInformation());
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            EmbeddedChannel channel = new EmbeddedChannel(connection);
            server.getPlayerList().placeNewPlayer(connection, player, cookie);
            player.setGameMode(GameType.SURVIVAL);
            player.snapTo(ORIGIN_X + 0.5, 64, ORIGIN_Z + 0.5);
            MockRuler ruler = new MockRuler(player, channel, new ArrayList<>());
            ruler.told();
            ruler.toldSoFar().clear();
            return ruler;
        }

        List<String> told() {
            channel.flushOutbound();
            Object packet;
            while ((packet = channel.readOutbound()) != null) {
                if (packet instanceof ClientboundSystemChatPacket chat) {
                    toldSoFar.add(chat.content().getString());
                }
            }
            return List.copyOf(toldSoFar);
        }

        Arrival arrival(GameTestHelper helper) {
            for (String message : told()) {
                Matcher arrival = ARRIVAL.matcher(message);
                if (arrival.matches()) {
                    return new Arrival(Integer.parseInt(arrival.group(1)), new BlockPos(
                            Integer.parseInt(arrival.group(2)), Integer.parseInt(arrival.group(3)),
                            Integer.parseInt(arrival.group(4))));
                }
            }
            helper.fail(player.getGameProfile().name() + " has not been told of an arrival; told " + toldSoFar);
            throw new IllegalStateException();
        }

        void leave() {
            player.level().getServer().getPlayerList().remove(player);
        }
    }
}
