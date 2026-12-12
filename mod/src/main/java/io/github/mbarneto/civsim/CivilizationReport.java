package io.github.mbarneto.civsim;

import java.util.List;

public record CivilizationReport(
        int civilizationId,
        int settlementX,
        int settlementZ,
        int landTrees,
        boolean isWatched,
        List<GoodsStock> goodsStocks,
        List<Citizen> citizens,
        List<Plot> plots) {

    public record GoodsStock(int goodsId, int amount) {}

    public record Citizen(int citizenId, double x, double z, int job, int task, int carriedWood) {}

    public record Plot(int plotId, int x, int z, int woodDelivered, int woodRequired, int labourDone,
            int labourRequired, int stallReason, int clearingLabourDone, int clearingLabourRequired) {}
}
