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

    public record GoodsStock(int goodsId, int amount, int heldBy) {}

    public record Citizen(int citizenId, double x, double z, int job, int task, int carriedGoodsId,
            int carriedAmount) {

        public boolean isCarrying() {
            return carriedGoodsId != Engine.GOODS_NONE;
        }
    }

    public record Plot(int plotId, int kind, int x, int z, int woodDelivered, int woodRequired, int labourDone,
            int labourRequired, int stallReason, int clearingLabourDone, int clearingLabourRequired,
            int stockCapacity, int sowingLabourDone, int sowingLabourRequired, int growingStepsDone,
            int growingStepsRequired, int grainHarvested, int grainPerHarvest) {

        public boolean isStockpile() {
            return kind == Engine.PLOT_KIND_STOCKPILE;
        }

        public boolean isFarm() {
            return kind == Engine.PLOT_KIND_FARM;
        }
    }

    public List<GoodsStock> caravanGoods() {
        return goodsHeldBy(Engine.GOODS_HELD_BY_CARAVAN);
    }

    public List<GoodsStock> stockOf(Plot stockpile) {
        if (!stockpile.isStockpile()) {
            throw new IllegalArgumentException("Plot " + stockpile.plotId() + " of Civilization " + civilizationId
                    + " is not a Stockpile and holds no Stock");
        }
        return goodsHeldBy(stockpile.plotId());
    }

    private List<GoodsStock> goodsHeldBy(int holder) {
        return goodsStocks.stream().filter(stock -> stock.heldBy() == holder).toList();
    }
}
