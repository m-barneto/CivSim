package io.github.mbarneto.civsim;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.lang.foreign.MemorySegment;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = CivSim.MOD_ID)
public final class PlotCommands {
    private PlotCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(DebugCommands.root()
                .then(Commands.literal("house-plot")
                        .then(DebugCommands.civilizationArgumentBuilder()
                                .executes(context -> markPlotWhereTheRulerStands(context, "house"))))
                .then(Commands.literal("stockpile-plot")
                        .then(DebugCommands.civilizationArgumentBuilder()
                                .executes(context -> markPlotWhereTheRulerStands(context, "stockpile")))));
    }

    private static int markPlotWhereTheRulerStands(CommandContext<CommandSourceStack> context, String plotKindName)
            throws CommandSyntaxException {
        Civilization civilization = DebugCommands.civilizationArgumentRuledByExecutingPlayer(context);
        BlockPos rulerPosition = BlockPos.containing(context.getSource().getPosition());
        MemorySegment order = CivSim.exchange().queue(Engine.MESSAGE_PLACE_PLOT, Engine.PLACE_PLOT_MESSAGE_LAYOUT);
        Engine.setInt(order, Engine.PLACE_PLOT_MESSAGE_LAYOUT, "civilization_id", civilization.id());
        Engine.setInt(order, Engine.PLACE_PLOT_MESSAGE_LAYOUT, "x", rulerPosition.getX());
        Engine.setInt(order, Engine.PLACE_PLOT_MESSAGE_LAYOUT, "z", rulerPosition.getZ());
        Engine.setInt(order, Engine.PLACE_PLOT_MESSAGE_LAYOUT, "kind", CivSim.plotKinds().named(plotKindName).id());
        context.getSource().sendSuccess(() -> Component.literal("Ordered Civilization " + civilization.id()
                + " to mark a " + plotKindName + " Plot at (" + rulerPosition.getX() + ", "
                + rulerPosition.getZ() + ")"), true);
        return 1;
    }
}
