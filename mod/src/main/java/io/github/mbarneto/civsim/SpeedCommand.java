package io.github.mbarneto.civsim;

import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.DoubleArgument;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = CivSim.MOD_ID)
public final class SpeedCommand {
    private static final double SLOWEST_SPEED = 0.25;
    private static final double FASTEST_SPEED = 20;

    private SpeedCommand() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(DebugCommands.root()
                .then(Commands.literal("speed")
                        .then(Commands.argument("multiplier", DoubleArgument.doubleArg(SLOWEST_SPEED, FASTEST_SPEED))
                                .executes(SpeedCommand::setSpeed))));
    }

    private static int setSpeed(CommandContext<CommandSourceStack> context) {
        double speed = DoubleArgument.getDouble(context, "multiplier");
        CivSim.exchange().setSpeed(speed);
        context.getSource().sendSuccess(() -> Component.literal("The simulation now runs at " + speed + "x"), true);
        return 1;
    }
}
