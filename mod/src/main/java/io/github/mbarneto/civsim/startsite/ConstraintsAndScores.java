package io.github.mbarneto.civsim.startsite;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.datafixers.util.Pair;
import io.github.mbarneto.civsim.CivSim;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.biome.Biome;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;

public record ConstraintsAndScores(List<Constraint> constraints, List<Score> scores) {
    private static volatile ConstraintsAndScores inForce = new ConstraintsAndScores(List.of(), List.of());
    private static volatile ConstraintsAndScores loaded = inForce;

    public static ConstraintsAndScores inForce() {
        return inForce;
    }

    public boolean passes(Survey survey, Surroundings surroundings) {
        return ruledOutBy(survey, surroundings).isEmpty();
    }

    public Optional<Constraint> ruledOutBy(Survey survey, Surroundings surroundings) {
        return constraints.stream().filter(constraint -> !constraint.test(survey, surroundings)).findFirst();
    }

    public double siteScore(Survey survey, Surroundings surroundings) {
        double siteScore = 0;
        for (Score score : scores) {
            siteScore += score.weight() * score.value(survey, surroundings);
        }
        return siteScore;
    }

    public boolean passes(Sighting sighting, Surroundings surroundings) {
        return ruledOutBy(sighting, surroundings).isEmpty();
    }

    public Optional<Constraint> ruledOutBy(Sighting sighting, Surroundings surroundings) {
        return constraints.stream()
                .filter(constraint -> constraint instanceof Constraint.JudgesSighting judgesSighting
                        && !judgesSighting.test(sighting, surroundings))
                .findFirst();
    }

    static ConstraintsAndScores parse(Map<Identifier, JsonElement> constraints, Map<Identifier, JsonElement> scores,
            HolderGetter<Biome> knownBiomesAndTags) {
        Function<JsonElement, BiomeSet> biomeSets = json -> BiomeSet.parse(json, knownBiomesAndTags);
        return new ConstraintsAndScores(
                parse("Constraint", constraints, json -> Constraint.parse(json, biomeSets)),
                parse("Score", scores, json -> Score.parse(json, biomeSets)));
    }

    private static <T> List<T> parse(String kind, Map<Identifier, JsonElement> entries,
            Function<JsonObject, T> parser) {
        List<T> parsed = new ArrayList<>();
        entries.forEach((id, json) -> {
            try {
                JsonObject object = GsonHelper.convertToJsonObject(json, kind);
                if (GsonHelper.getAsBoolean(object, "enabled", true)) {
                    parsed.add(parser.apply(object));
                }
            } catch (RuntimeException invalidEntry) {
                throw new IllegalArgumentException(
                        "Invalid " + kind + " " + id + ": " + invalidEntry.getMessage(), invalidEntry);
            }
        });
        return List.copyOf(parsed);
    }

    @EventBusSubscriber(modid = CivSim.MOD_ID)
    static final class Loader
            extends SimplePreparableReloadListener<Pair<Map<Identifier, JsonElement>, Map<Identifier, JsonElement>>> {
        private static final Identifier LISTENER_ID =
                Identifier.fromNamespaceAndPath(CivSim.MOD_ID, "start_site_constraints_and_scores");

        @SubscribeEvent
        static void addTo(AddServerReloadListenersEvent event) {
            event.addListener(LISTENER_ID, new Loader());
        }

        @SubscribeEvent
        static void putLoadedInForce(TagsUpdatedEvent.ServerDataLoad wholeReloadSucceeded) {
            inForce = loaded;
        }

        @Override
        protected Pair<Map<Identifier, JsonElement>, Map<Identifier, JsonElement>> prepare(
                ResourceManager resources, ProfilerFiller profiler) {
            return Pair.of(read(resources, "constraint"), read(resources, "score"));
        }

        @Override
        protected void apply(Pair<Map<Identifier, JsonElement>, Map<Identifier, JsonElement>> files,
                ResourceManager resources, ProfilerFiller profiler) {
            loaded = parse(files.getFirst(), files.getSecond(),
                    getContext().registries().lookupOrThrow(Registries.BIOME));
        }

        private static Map<Identifier, JsonElement> read(ResourceManager resources, String kind) {
            FileToIdConverter files = FileToIdConverter.json("start_site/" + kind);
            Map<Identifier, JsonElement> read = new TreeMap<>();
            for (Map.Entry<Identifier, Resource> file : files.listMatchingResources(resources).entrySet()) {
                try (Reader reader = file.getValue().openAsReader()) {
                    read.put(files.fileToId(file.getKey()), JsonParser.parseReader(reader));
                } catch (IOException | JsonParseException unreadable) {
                    throw new IllegalArgumentException(
                            "Couldn't parse " + file.getKey() + " from " + file.getValue().sourcePackId(),
                            unreadable);
                }
            }
            return read;
        }
    }
}
