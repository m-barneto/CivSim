package io.github.mbarneto.civsim;

import net.minecraft.commands.arguments.IntegerArgument;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.lang.foreign.MemorySegment;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = CivSim.MOD_ID)
public final class JobCommands {
    private JobCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(DebugCommands.root()
                .then(Commands.literal("wood-gatherers")
                        .then(DebugCommands.civilizationArgumentBuilder()
                                .then(Commands.argument("citizens", IntegerArgument.integer())
                                        .executes(context -> orderJobCitizens(context, Engine.JOB_GATHER_WOOD)))))
                .then(Commands.literal("farmers")
                        .then(DebugCommands.civilizationArgumentBuilder()
                                .then(Commands.argument("citizens", IntegerArgument.integer())
                                        .executes(context -> orderJobCitizens(context, Engine.JOB_FARM))))));
    }

    private static int orderJobCitizens(CommandContext<CommandSourceStack> context, int job)
            throws CommandSyntaxException {
        Civilization civilization = DebugCommands.civilizationArgumentRuledByExecutingPlayer(context);
        int citizenCount = IntegerArgument.getInteger(context, "citizens");
        MemorySegment order = CivSim.exchange().queue(Engine.MESSAGE_SET_JOB_CITIZENS,
                Engine.SET_JOB_CITIZENS_MESSAGE_LAYOUT);
        Engine.setInt(order, Engine.SET_JOB_CITIZENS_MESSAGE_LAYOUT, "civilization_id", civilization.id());
        Engine.setInt(order, Engine.SET_JOB_CITIZENS_MESSAGE_LAYOUT, "job", job);
        Engine.setInt(order, Engine.SET_JOB_CITIZENS_MESSAGE_LAYOUT, "citizen_count", citizenCount);
        context.getSource().sendSuccess(() -> Component.literal("Ordered Civilization " + civilization.id()
                + " to set " + citizenCount + " Citizens to " + DebugCommands.jobName(job)), true);
        return 1;
    }
}
