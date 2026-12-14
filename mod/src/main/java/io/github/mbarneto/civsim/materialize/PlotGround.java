package io.github.mbarneto.civsim.materialize;

record PlotGround(int westEdge, int eastEdge, int northEdge, int southEdge, int levelColumnEast,
        int levelColumnSouth) {
    static final PlotGround HOUSE = new PlotGround(HouseShape.WEST_EDGE, HouseShape.EAST_EDGE, 0,
            HouseShape.SOUTH_EDGE, 0, 3);
    static final PlotGround STOCKPILE = new PlotGround(-2, 2, -2, 2, 0, 0);
    static final PlotGround FARM = new PlotGround(-2, 2, -2, 2, 0, 0);

    int width() {
        return eastEdge - westEdge + 1;
    }

    int columnCount() {
        return width() * (southEdge - northEdge + 1);
    }
}
