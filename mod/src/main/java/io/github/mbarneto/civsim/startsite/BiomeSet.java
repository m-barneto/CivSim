package io.github.mbarneto.civsim.startsite;

import com.google.gson.JsonElement;
import com.google.gson.JsonSyntaxException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.level.biome.Biome;

public record BiomeSet(List<TagKey<Biome>> tags, List<ResourceKey<Biome>> ids) {
    public boolean contains(Holder<Biome> biome) {
        return tags.stream().anyMatch(biome::is) || ids.stream().anyMatch(biome::is);
    }

    static BiomeSet parse(JsonElement json, HolderGetter<Biome> knownBiomesAndTags) {
        List<TagKey<Biome>> tags = new ArrayList<>();
        List<ResourceKey<Biome>> ids = new ArrayList<>();
        for (JsonElement element : json.isJsonArray() ? json.getAsJsonArray() : List.of(json)) {
            String name = GsonHelper.convertToString(element, "biome");
            if (name.startsWith("#")) {
                TagKey<Biome> tag = TagKey.create(Registries.BIOME, Identifier.parse(name.substring(1)));
                if (knownBiomesAndTags.get(tag).isEmpty()) {
                    throw new JsonSyntaxException("Unknown biome tag #" + tag.location());
                }
                tags.add(tag);
            } else {
                ResourceKey<Biome> id = ResourceKey.create(Registries.BIOME, Identifier.parse(name));
                if (knownBiomesAndTags.get(id).isEmpty()) {
                    throw new JsonSyntaxException("Unknown biome " + id.identifier());
                }
                ids.add(id);
            }
        }
        return new BiomeSet(List.copyOf(tags), List.copyOf(ids));
    }
}
