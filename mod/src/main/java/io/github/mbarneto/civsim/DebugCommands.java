package io.github.mbarneto.civsim;

import net.minecraft.commands.arguments.IntegerArgument;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = CivSim.MOD_ID)
public final class DebugCommands {
    private static final String CIVILIZATION_ARGUMENT = "civilization";
    private static final DynamicCommandExceptionType NOT_FOUNDED = new DynamicCommandExceptionType(
            civilizationId -> Component.literal("No Civilization " + civilizationId + " has been founded"));
    private static final DynamicCommandExceptionType NOT_ITS_RULER = new DynamicCommandExceptionType(
            civilizationId -> Component.literal("Only the Ruler of Civilization " + civilizationId
                    + " may give it orders"));

    private DebugCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> root() {
        return Commands.literal("civsim")
                .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS));
    }

    public static RequiredArgumentBuilder<CommandSourceStack, Integer> civilizationArgumentBuilder() {
        return Commands.argument(CIVILIZATION_ARGUMENT, IntegerArgument.integer());
    }

    public static Civilization civilizationArgument(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        int civilizationId = IntegerArgument.getInteger(context, CIVILIZATION_ARGUMENT);
        return CivSim.civilizations().byId(civilizationId).orElseThrow(() -> NOT_FOUNDED.create(civilizationId));
    }

    public static Civilization civilizationArgumentRuledByExecutingPlayer(CommandContext<CommandSourceStack> context)
            throws CommandSyntaxException {
        Civilization civilization = civilizationArgument(context);
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (!civilization.ruler().equals(new PlayerRuler(player.getUUID()))) {
            throw NOT_ITS_RULER.create(civilization.id());
        }
        return civilization;
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(root()
                .then(Commands.literal("found")
                        .then(Commands.argument("x", IntegerArgument.integer())
                                .then(Commands.argument("z", IntegerArgument.integer())
                                        .executes(DebugCommands::found))))
                .then(Commands.literal("show")
                        .then(civilizationArgumentBuilder()
                                .executes(DebugCommands::show))));
    }

    private static int found(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        int settlementX = IntegerArgument.getInteger(context, "x");
        int settlementZ = IntegerArgument.getInteger(context, "z");
        CivSim.civilizations().found(settlementX, settlementZ, new PlayerRuler(player.getUUID()),
                civilization -> source.sendSuccess(() -> Component.literal("Civilization " + civilization.id()
                        + " founded with its Settlement at (" + settlementX + ", " + settlementZ + "); "
                        + player.getGameProfile().name() + " is its Ruler"), true));
        return 1;
    }

    private static int show(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        CivSim.civilizations().requestReport(civilizationArgument(context),
                report -> describe(report).forEach(
                        line -> source.sendSuccess(() -> Component.literal(line), false)));
        return 1;
    }

    private static List<String> describe(CivilizationReport report) {
        List<String> lines = new ArrayList<>();
        lines.add("Civilization " + report.civilizationId() + ": Settlement at (" + report.settlementX() + ", "
                + report.settlementZ() + "), " + report.landTrees() + " trees left on its Land");
        List<CivilizationReport.GoodsStock> caravanGoods = report.caravanGoods();
        lines.add("Caravan: " + (caravanGoods.isEmpty() ? "gone" : goodsList(caravanGoods)));
        for (CivilizationReport.Citizen citizen : report.citizens()) {
            lines.add(String.format(Locale.ROOT, "Citizen %d at (%.1f, %.1f): Job %s, %s, %s",
                    citizen.citizenId(), citizen.x(), citizen.z(), jobName(citizen.job()), taskName(citizen.task()),
                    carriedGoods(citizen)));
        }
        for (CivilizationReport.Plot plot : report.plots()) {
            lines.add(plotDescription(report, plot));
        }
        return lines;
    }

    public static String goodsList(List<CivilizationReport.GoodsStock> goodsStocks) {
        return goodsStocks.stream()
                .map(stock -> CivSim.goodsCatalogue().nameOf(stock.goodsId()) + " " + stock.amount())
                .collect(Collectors.joining(", "));
    }

    public static String plotDescription(CivilizationReport report, CivilizationReport.Plot plot) {
        String clearing = "Plot " + plot.plotId() + " " + plotKindName(plot.kind()) + " at (" + plot.x() + ", "
                + plot.z() + "): Cleared " + plot.clearingLabourDone() + "/" + plot.clearingLabourRequired();
        if (plot.isStockpile()) {
            List<CivilizationReport.GoodsStock> stock = report.stockOf(plot);
            int heldAmount = stock.stream().mapToInt(CivilizationReport.GoodsStock::amount).sum();
            return clearing + ", Stock " + heldAmount + "/" + plot.stockCapacity() + ": " + goodsList(stock);
        }
        if (plot.isFarm()) {
            return clearing + ", sown " + plot.sowingLabourDone() + "/" + plot.sowingLabourRequired() + ", grown "
                    + plot.growingStepsDone() + "/" + plot.growingStepsRequired() + ", harvested "
                    + plot.grainHarvested() + "/" + plot.grainPerHarvest();
        }
        return clearing + ", wood " + plot.woodDelivered() + "/" + plot.woodRequired() + ", labour "
                + plot.labourDone() + "/" + plot.labourRequired() + ", " + stallName(plot.stallReason());
    }

    private static String carriedGoods(CivilizationReport.Citizen citizen) {
        if (!citizen.isCarrying()) {
            return "carrying nothing";
        }
        return "carrying " + citizen.carriedAmount() + " " + CivSim.goodsCatalogue().nameOf(citizen.carriedGoodsId());
    }

    public static String plotKindName(int plotKind) {
        return switch (plotKind) {
            case Engine.PLOT_KIND_HOUSE -> "house";
            case Engine.PLOT_KIND_STOCKPILE -> "Stockpile";
            case Engine.PLOT_KIND_FARM -> "Farm";
            default -> throw new IllegalStateException("CivSim engine reported unknown Plot kind " + plotKind);
        };
    }

    public static String jobName(int job) {
        return switch (job) {
            case Engine.JOB_WORKER -> "worker";
            case Engine.JOB_GATHER_WOOD -> "gather wood";
            case Engine.JOB_FARM -> "farm";
            default -> throw new IllegalStateException("CivSim engine reported unknown Job " + job);
        };
    }

    public static String taskName(int task) {
        return switch (task) {
            case Engine.TASK_IDLE -> "idle";
            case Engine.TASK_WALKING_TO_TREES -> "walking to trees";
            case Engine.TASK_FELLING_TREE -> "felling a tree";
            case Engine.TASK_CARRYING_WOOD_TO_STOCKPILE -> "carrying wood to a Stockpile";
            case Engine.TASK_WALKING_TO_FETCH_WOOD -> "walking to fetch wood";
            case Engine.TASK_CARRYING_WOOD_TO_PLOT -> "carrying wood to a Plot";
            case Engine.TASK_WALKING_TO_PLOT -> "walking to a Plot";
            case Engine.TASK_BUILDING -> "building";
            case Engine.TASK_WALKING_TO_CLEAR_PLOT -> "walking to Clear a Plot";
            case Engine.TASK_CLEARING_PLOT -> "Clearing a Plot";
            case Engine.TASK_WALKING_TO_CARAVAN -> "walking to the Caravan";
            case Engine.TASK_HAULING_TO_STOCKPILE -> "hauling Goods to a Stockpile";
            case Engine.TASK_WALKING_TO_SOW -> "walking to sow a Farm";
            case Engine.TASK_SOWING -> "sowing a Farm";
            case Engine.TASK_WALKING_TO_HARVEST -> "walking to harvest a Farm";
            case Engine.TASK_HARVESTING -> "harvesting a Farm";
            default -> throw new IllegalStateException("CivSim engine reported unknown task " + task);
        };
    }

    public static String stallName(int stallReason) {
        return switch (stallReason) {
            case Engine.STALL_NONE -> "not stalled";
            case Engine.STALL_LAND_HAS_TOO_FEW_TREES -> "stalled: its Land has too few trees";
            default -> throw new IllegalStateException("CivSim engine reported unknown stall reason " + stallReason);
        };
    }
}
