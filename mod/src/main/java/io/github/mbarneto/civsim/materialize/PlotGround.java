package io.github.mbarneto.civsim.materialize;

import io.github.mbarneto.civsim.PlotKinds;

record PlotGround(int westEdge, int eastEdge, int northEdge, int southEdge, int levelColumnEast,
        int levelColumnSouth) {
    static final String HOUSE_KIND_NAME = "house";
    private static final int HOUSE_LEVEL_COLUMN_SOUTH = 3;

    static PlotGround of(PlotKinds.PlotKind plotKind) {
        int levelColumnSouth = plotKind.name().equals(HOUSE_KIND_NAME) ? HOUSE_LEVEL_COLUMN_SOUTH : 0;
        return new PlotGround(plotKind.westEdge(), plotKind.eastEdge(), plotKind.northEdge(), plotKind.southEdge(),
                0, levelColumnSouth);
    }

    int width() {
        return eastEdge - westEdge + 1;
    }

    int columnCount() {
        return width() * (southEdge - northEdge + 1);
    }
}
