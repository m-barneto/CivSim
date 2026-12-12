#ifndef CIVSIM_SIMULATION_H
#define CIVSIM_SIMULATION_H

#include "civsim_engine.h"
#include "data_files.h"
#include "message_batch.h"

#include <cstdint>
#include <filesystem>
#include <map>
#include <optional>
#include <utility>
#include <vector>

struct Position {
    double x;
    double z;
};

struct LandCell {
    int32_t biome;
    int32_t ground_height;
    int32_t trees;
};

struct LandSurvey {
    int32_t trees;
    bool is_complete;
};

struct Citizen {
    Position position;
    int32_t job = CIVSIM_JOB_NONE;
    int32_t task = CIVSIM_TASK_IDLE;
    int32_t carried_wood = 0;
    Position destination{};
    int32_t plot_id = 0;
    int32_t felling_steps_done = 0;
};

struct Plot {
    int32_t x;
    int32_t z;
    int32_t wood_delivered = 0;
    int32_t labour_done = 0;
};

struct Civilization {
    int32_t settlement_x;
    int32_t settlement_z;
    std::vector<int32_t> stock_by_goods_id;
    std::vector<Citizen> citizens;
    std::vector<Plot> plots;
};

class Simulation {
public:
    explicit Simulation(const std::filesystem::path& data_directory);

    void handle_inbound(int32_t kind, const uint8_t* payload, MessageBatch& outbound);
    void advance();
    int32_t civilization_count() const;

private:
    using LandCellCoordinates = std::pair<int32_t, int32_t>;

    void found_civilization(const civsim_found_civilization_message& order, MessageBatch& outbound);
    void remember_untouched_land_cell(const civsim_land_cell_message& answer);
    void set_job_citizens(const civsim_set_job_citizens_message& order, MessageBatch& outbound);
    void place_house_plot(const civsim_place_house_plot_message& order, MessageBatch& outbound);
    void report_civilization(int32_t civilization_id, MessageBatch& outbound);

    bool is_founded(int32_t civilization_id) const;
    Civilization& civilization_named_by(int32_t civilization_id, const char* message_name);
    LandSurvey survey_land_of(const Civilization& civilization) const;
    std::optional<Position> nearest_trees(const Civilization& civilization, Position from) const;
    int32_t wood_still_to_fetch_for(const Civilization& civilization, int32_t plot_id) const;
    int32_t stall_reason_of(const Civilization& civilization, const Plot& plot, const LandSurvey& survey) const;

    void advance_citizen(Civilization& civilization, Citizen& citizen);
    void choose_task(const Civilization& civilization, Citizen& citizen) const;

    const GoodsCatalogue catalogue;
    const Caravan caravan;
    const int32_t wood_goods_id;

    std::map<LandCellCoordinates, LandCell> land;
    std::vector<Civilization> civilizations;
};

#endif
