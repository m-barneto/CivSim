#ifndef CIVSIM_SIMULATION_H
#define CIVSIM_SIMULATION_H

#include "civsim_engine.h"
#include "data_files.h"
#include "message_batch.h"
#include "save_file.h"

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
    int32_t trees_harvested = 0;
};

struct LandSurvey {
    int32_t trees;
    bool is_complete;
};

struct Citizen {
    Position position;
    int32_t job = CIVSIM_JOB_WORKER;
    int32_t task = CIVSIM_TASK_IDLE;
    int32_t carried_goods_id = CIVSIM_GOODS_NONE;
    int32_t carried_amount = 0;
    Position destination{};
    int32_t plot_id = 0;
    int32_t holder = CIVSIM_GOODS_HELD_BY_CARAVAN;
    int32_t task_steps_done = 0;
    int32_t steps_left_to_walk = 0;
};

struct Plot {
    int32_t kind;
    int32_t x;
    int32_t z;
    int32_t clearing_labour_done = 0;
    int32_t wood_delivered = 0;
    int32_t labour_done = 0;
    std::vector<int32_t> stock_by_goods_id;
    int32_t sowing_labour_done = 0;
    int32_t growing_steps_done = 0;
    int32_t grain_harvested = 0;
};

struct Civilization {
    int32_t settlement_x;
    int32_t settlement_z;
    std::vector<int32_t> caravan_goods_by_goods_id;
    std::vector<Citizen> citizens;
    std::vector<Plot> plots;
    bool is_watched = false;
    bool is_led_by_ai_ruler = false;
    bool ruler_is_told_nowhere_to_store = false;
};

struct ArrivingWatchers {
    int32_t expected_count = 0;
    std::vector<Position> positions;

    bool have_all_arrived() const {
        return static_cast<int32_t>(positions.size()) == expected_count;
    }
};

class Simulation {
public:
    explicit Simulation(const std::filesystem::path& data_directory);

    void handle_inbound(int32_t kind, const uint8_t* payload, MessageBatch& outbound);
    void advance(MessageBatch& outbound);
    int32_t civilization_count() const;
    void save_state(SaveFileWriter& writer) const;
    void load_state(SaveFileReader& reader);

private:
    using LandCellCoordinates = std::pair<int32_t, int32_t>;

    void found_civilization(const civsim_found_civilization_message& order, MessageBatch& outbound);
    void remember_untouched_land_cell(const civsim_land_cell_message& answer);
    void set_job_citizens(const civsim_set_job_citizens_message& order, MessageBatch& outbound);
    void place_plot(const civsim_place_plot_message& order, MessageBatch& outbound);
    void report_civilization(int32_t civilization_id, MessageBatch& outbound);
    void expect_watchers(const civsim_watchers_message& announcement);
    void add_arriving_watcher(const civsim_watcher_message& watcher);
    void replace_watchers_once_all_arrived();
    void notice_whether_watched(int32_t civilization_id, MessageBatch& outbound);
    void report_watched_civilization(int32_t civilization_id, MessageBatch& outbound) const;
    void let_ai_ruler_give_orders(int32_t civilization_id, MessageBatch& outbound);
    void tell_ruler_once_there_is_nowhere_to_store(int32_t civilization_id, MessageBatch& outbound);
    void request_land_missing_from_surveys(MessageBatch& outbound) const;

    bool is_founded(int32_t civilization_id) const;
    Civilization& civilization_named_by(int32_t civilization_id, const char* message_name);
    LandSurvey survey_land_of(const Civilization& civilization) const;
    std::optional<Position> nearest_trees(const Civilization& civilization, Position from) const;
    int32_t wood_still_to_fetch_for(const Civilization& civilization, int32_t plot_id) const;
    int32_t stall_reason_of(const Civilization& civilization, const Plot& plot, const LandSurvey& survey) const;
    civsim_citizen_message citizen_message_of(int32_t civilization_id, int32_t citizen_id) const;
    civsim_plot_message plot_message_of(int32_t civilization_id, int32_t plot_id, const LandSurvey& survey) const;

    void advance_citizen(Civilization& civilization, Citizen& citizen);
    void choose_task(const Civilization& civilization, Citizen& citizen) const;
    void choose_farming_task(const Civilization& civilization, Citizen& citizen) const;

    const GoodsCatalogue catalogue;
    const Caravan caravan;
    const int32_t wood_goods_id;
    const int32_t grain_goods_id;

    std::map<LandCellCoordinates, LandCell> land;
    std::vector<Civilization> civilizations;
    std::vector<Position> watchers;
    ArrivingWatchers arriving_watchers;
    bool watchers_were_replaced_since_last_step = false;
    bool was_loaded_since_last_step = false;
};

#endif
