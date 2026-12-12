package io.github.mbarneto.civsim;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import io.github.mbarneto.civsim.startsite.CandidateSite;
import io.github.mbarneto.civsim.startsite.StartSiteFinder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid = CivSim.MOD_ID)
public final class FoundRivalCommand {
    private static final SimpleCommandExceptionType NO_START_SITE_FINDER = new SimpleCommandExceptionType(
            Component.literal("No Start Site can be found: the Start Site Finder cannot read how this world's"
                    + " Overworld is generated"));
    private static final SimpleCommandExceptionType NO_START_SITE = new SimpleCommandExceptionType(
            Component.literal("No Start Site can be found: there is no unclaimed Start Site near that Origin"));

    private FoundRivalCommand() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(DebugCommands.root()
                .then(Commands.literal("found-rival")
                        .then(Commands.argument("x", IntegerArgument.integer())
                                .then(Commands.argument("z", IntegerArgument.integer())
                                        .executes(FoundRivalCommand::foundRivalNearOrigin)))));
    }

    private static int foundRivalNearOrigin(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        int originX = IntegerArgument.getInteger(context, "x");
        int originZ = IntegerArgument.getInteger(context, "z");
        StartSiteFinder startSiteFinder = StartSiteFinder.ofOverworld(source.getServer())
                .orElseThrow(NO_START_SITE_FINDER::create);
        CandidateSite startSite = startSiteFinder.claimNearest(originX, originZ).orElseThrow(NO_START_SITE::create);
        BlockPos startSitePos = startSite.groundPos();
        CivSim.civilizations().found(startSitePos.getX(), startSitePos.getZ(), new AiRuler(),
                civilization -> source.sendSuccess(() -> Component.literal("Civilization " + civilization.id()
                        + ", led by an AI Ruler, founded at the Start Site (" + startSitePos.getX() + ", "
                        + startSitePos.getY() + ", " + startSitePos.getZ() + ") nearest the Origin (" + originX
                        + ", " + originZ + ")"), true));
        return 1;
    }
}
