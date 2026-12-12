package io.github.mbarneto.civsim.scenario.client;

import com.mojang.logging.LogUtils;
import io.github.mbarneto.civsim.CivSim;
import io.github.mbarneto.civsim.scenario.TwoRivalsScenario;
import java.io.IOException;
import java.io.UncheckedIOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

@EventBusSubscriber(modid = CivSim.MOD_ID, value = Dist.CLIENT)
public final class TwoRivalsWorldCreation {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String WORLD_NAME = "CivSim two rivals";
    private static final int VIEW_DISTANCE_CHUNKS = 16;
    private static final double ENTITY_DISTANCE_SCALING = 5.0;

    private static boolean areOptionsSet = !TwoRivalsScenario.isRequested();
    private static boolean isStarted = !TwoRivalsScenario.isRequested();

    private TwoRivalsWorldCreation() {}

    @SubscribeEvent
    public static void setScenarioOptionsOnTheFirstTick(ClientTickEvent.Pre event) {
        if (areOptionsSet) {
            return;
        }
        areOptionsSet = true;
        Options options = Minecraft.getInstance().options;
        options.pauseOnLostFocus = false;
        options.onboardAccessibility = false;
        options.tutorialStep = TutorialSteps.NONE;
        options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
        setOrFail(options.renderDistance(), VIEW_DISTANCE_CHUNKS);
        setOrFail(options.simulationDistance(), VIEW_DISTANCE_CHUNKS);
        setOrFail(options.entityDistanceScaling(), ENTITY_DISTANCE_SCALING);
        LOGGER.info("Scenario options set for this launch only: master volume {}, tutorial {}, pause on lost focus {},"
                        + " render distance {}, simulation distance {}, entity distance scaling {}",
                options.getSoundSourceVolume(SoundSource.MASTER), options.tutorialStep.getName(),
                options.pauseOnLostFocus, options.renderDistance().get(), options.simulationDistance().get(),
                options.entityDistanceScaling().get());
    }

    private static <T> void setOrFail(OptionInstance<T> option, T wantedValue) {
        option.set(wantedValue);
        if (!option.get().equals(wantedValue)) {
            throw new IllegalStateException("The scenario cannot set " + option + " to " + wantedValue
                    + "; it is " + option.get());
        }
    }

    @SubscribeEvent
    public static void createWorldOnceTheGameHasLoaded(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (isStarted || minecraft.gui.overlay() != null || minecraft.gui.screen() == null || minecraft.level != null) {
            return;
        }
        isStarted = true;
        deleteWorldOfLastLaunch(minecraft.getLevelSource());
        LOGGER.info("Scenario world '{}' is created fresh from seed {}", TwoRivalsScenario.LEVEL_ID,
                TwoRivalsScenario.SEED);
        minecraft.createWorldOpenFlows().createFreshLevel(TwoRivalsScenario.LEVEL_ID,
                new LevelSettings(WORLD_NAME, GameType.SPECTATOR,
                        new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true,
                        WorldDataConfiguration.DEFAULT),
                new WorldOptions(TwoRivalsScenario.SEED, true, false), WorldPresets::createNormalWorldDimensions,
                minecraft.gui.screen());
    }

    private static void deleteWorldOfLastLaunch(LevelStorageSource levelSource) {
        if (!levelSource.levelExists(TwoRivalsScenario.LEVEL_ID)) {
            return;
        }
        try (LevelStorageSource.LevelStorageAccess access = levelSource.createAccess(TwoRivalsScenario.LEVEL_ID)) {
            access.deleteLevel();
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot delete the scenario world of the last launch", failure);
        }
        LOGGER.info("Deleted the scenario world '{}' of the last launch", TwoRivalsScenario.LEVEL_ID);
    }
}
