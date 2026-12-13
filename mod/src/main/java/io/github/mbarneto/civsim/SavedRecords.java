package io.github.mbarneto.civsim;

import com.mojang.serialization.Codec;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

public final class SavedRecords<K, R> extends SavedData {
    private final Function<R, K> keyOf;
    private final Map<K, R> recordsByKey = new HashMap<>();

    private SavedRecords(Function<R, K> keyOf, List<R> records) {
        this.keyOf = keyOf;
        records.forEach(record -> recordsByKey.put(keyOf.apply(record), record));
    }

    public static <K, R> SavedDataType<SavedRecords<K, R>> type(String name, Codec<R> recordCodec,
            Function<R, K> keyOf) {
        return new SavedDataType<>(Identifier.fromNamespaceAndPath(CivSim.MOD_ID, name),
                () -> new SavedRecords<>(keyOf, List.of()),
                recordCodec.listOf().xmap(records -> new SavedRecords<>(keyOf, records),
                        saved -> List.copyOf(saved.recordsByKey.values())));
    }

    public static <K, R> SavedRecords<K, R> ofOverworld(MinecraftServer server, SavedDataType<SavedRecords<K, R>> type) {
        return server.overworld().getDataStorage().computeIfAbsent(type);
    }

    public Optional<R> get(K key) {
        return Optional.ofNullable(recordsByKey.get(key));
    }

    public boolean contains(K key) {
        return recordsByKey.containsKey(key);
    }

    public Collection<R> all() {
        return recordsByKey.values();
    }

    public void put(R record) {
        recordsByKey.put(keyOf.apply(record), record);
        setDirty();
    }

    public void remove(K key) {
        if (recordsByKey.remove(key) == null) {
            throw new IllegalStateException("No saved record has the key " + key);
        }
        setDirty();
    }
}
