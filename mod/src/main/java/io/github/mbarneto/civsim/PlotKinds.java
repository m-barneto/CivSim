package io.github.mbarneto.civsim;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class PlotKinds {
    public record PlotKind(int id, String name, int westEdge, int eastEdge, int northEdge, int southEdge) {}

    private final Path filePath;
    private final List<PlotKind> plotKinds;

    private PlotKinds(Path filePath, List<PlotKind> plotKinds) {
        this.filePath = filePath;
        this.plotKinds = plotKinds;
    }

    public static PlotKinds read(Path dataDirectory) {
        Path filePath = dataDirectory.resolve("plots.txt");
        List<String> lines;
        try {
            lines = Files.readAllLines(filePath).stream().map(String::strip).filter(line -> !line.isEmpty()).toList();
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot read the Plot kind catalogue " + filePath, failure);
        }
        List<PlotKind> plotKinds = new ArrayList<>();
        for (String line : lines) {
            List<String> words = List.of(line.split("\\s+"));
            int footprint = words.indexOf("footprint");
            if (footprint < 0 || footprint + 4 >= words.size()) {
                throw new IllegalStateException("Plot kind catalogue " + filePath + " has a line without a footprint: "
                        + line);
            }
            plotKinds.add(new PlotKind(plotKinds.size(), words.getFirst(),
                    Integer.parseInt(words.get(footprint + 1)), Integer.parseInt(words.get(footprint + 2)),
                    Integer.parseInt(words.get(footprint + 3)), Integer.parseInt(words.get(footprint + 4))));
        }
        return new PlotKinds(filePath, plotKinds);
    }

    public PlotKind kind(int plotKindId) {
        if (plotKindId < 0 || plotKindId >= plotKinds.size()) {
            throw new IllegalStateException("Plot kind " + plotKindId + " is not in the Plot kind catalogue " + filePath
                    + ", which lists " + plotKinds.size() + " Plot kinds");
        }
        return plotKinds.get(plotKindId);
    }

    public PlotKind named(String name) {
        return plotKinds.stream().filter(plotKind -> plotKind.name().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Plot kind catalogue " + filePath
                        + " does not contain '" + name + "'"));
    }
}
