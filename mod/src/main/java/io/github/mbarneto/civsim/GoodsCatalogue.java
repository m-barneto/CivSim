package io.github.mbarneto.civsim;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class GoodsCatalogue {
    private final Path filePath;
    private final List<String> goodsNames;

    private GoodsCatalogue(Path filePath, List<String> goodsNames) {
        this.filePath = filePath;
        this.goodsNames = goodsNames;
    }

    public static GoodsCatalogue read(Path dataDirectory) {
        Path filePath = dataDirectory.resolve("goods.txt");
        try {
            return new GoodsCatalogue(filePath,
                    Files.readAllLines(filePath).stream().map(String::strip).filter(line -> !line.isEmpty()).toList());
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot read the Goods catalogue " + filePath, failure);
        }
    }

    public String nameOf(int goodsId) {
        if (goodsId < 0 || goodsId >= goodsNames.size()) {
            throw new IllegalStateException("Goods id " + goodsId + " is not in the Goods catalogue " + filePath
                    + ", which lists " + goodsNames.size() + " Goods");
        }
        return goodsNames.get(goodsId);
    }
}
