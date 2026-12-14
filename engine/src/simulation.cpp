#include "simulation.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <limits>
#include <numeric>
#include <stdexcept>
#include <string>
#include <utility>

namespace {

constexpr int32_t LAND_RADIUS_IN_CELLS = 4;
constexpr int32_t LAND_CELLS_ACROSS = 2 * LAND_RADIUS_IN_CELLS + 1;
constexpr double CITIZEN_DISTANCE_PER_STEP = 0.25;
constexpr int32_t STEPS_TO_FELL_A_TREE = 20;
constexpr int32_t HOUSE_WOOD = 8;
constexpr int32_t HOUSE_LABOUR_STEPS = 200;
constexpr int32_t PLOT_CLEARING_LABOUR_STEPS = 100;
constexpr int32_t HOUSE_PLOT_REACH_EAST_AND_WEST_OF_DOORSTEP = 2;
constexpr int32_t HOUSE_PLOT_REACH_SOUTH_OF_DOORSTEP = 5;
constexpr int32_t STOCKPILE_PLOT_REACH_FROM_CENTRE = 2;
constexpr int32_t STOCKPILE_CAPACITY = 20;
constexpr int32_t FARM_PLOT_REACH_FROM_CENTRE = 2;
constexpr int32_t FARM_SOWING_LABOUR_STEPS = 60;
constexpr int32_t FARM_GROWING_STEPS = 1200;
constexpr int32_t FARM_GRAIN_PER_HARVEST = 4;
constexpr int32_t STEPS_TO_HARVEST_ONE_GRAIN = 10;
constexpr double WATCHED_DISTANCE = 192;
constexpr int32_t AI_RULER_PLOTS_EAST_OF_SETTLEMENT = 6;
constexpr int32_t AI_RULER_STOCKPILE_PLOT_NORTH_OF_SETTLEMENT = 4;
constexpr int32_t LOWEST_INT32 = std::numeric_limits<int32_t>::min();
constexpr int32_t HIGHEST_INT32 = std::numeric_limits<int32_t>::max();

template <typename Payload>
Payload read_payload(const uint8_t* payload_bytes) {
    Payload payload;
    std::memcpy(&payload, payload_bytes, sizeof(Payload));
    return payload;
}

int32_t land_cell_containing(double coordinate) {
    return static_cast<int32_t>(std::floor(coordinate / CIVSIM_LAND_CELL_SIZE));
}

Position centre_of_land_cell(int32_t cell_x, int32_t cell_z) {
    return Position{(cell_x + 0.5) * CIVSIM_LAND_CELL_SIZE, (cell_z + 0.5) * CIVSIM_LAND_CELL_SIZE};
}

template <typename Visit>
void for_each_land_cell_of(const Civilization& civilization, Visit visit) {
    int32_t first_cell_x = land_cell_containing(civilization.settlement_x) - LAND_RADIUS_IN_CELLS;
    int32_t first_cell_z = land_cell_containing(civilization.settlement_z) - LAND_RADIUS_IN_CELLS;
    for (int32_t cell_z = first_cell_z; cell_z < first_cell_z + LAND_CELLS_ACROSS; ++cell_z) {
        for (int32_t cell_x = first_cell_x; cell_x < first_cell_x + LAND_CELLS_ACROSS; ++cell_x) {
            visit(cell_x, cell_z);
        }
    }
}

Position settlement_position(const Civilization& civilization) {
    return Position{static_cast<double>(civilization.settlement_x), static_cast<double>(civilization.settlement_z)};
}

Position plot_position(const Plot& plot) {
    return Position{static_cast<double>(plot.x), static_cast<double>(plot.z)};
}

struct GroundBounds {
    int32_t west_x;
    int32_t east_x;
    int32_t north_z;
    int32_t south_z;
};

GroundBounds bounds_of(const Plot& plot) {
    if (plot.kind == CIVSIM_PLOT_KIND_STOCKPILE) {
        return GroundBounds{
            plot.x - STOCKPILE_PLOT_REACH_FROM_CENTRE,
            plot.x + STOCKPILE_PLOT_REACH_FROM_CENTRE,
            plot.z - STOCKPILE_PLOT_REACH_FROM_CENTRE,
            plot.z + STOCKPILE_PLOT_REACH_FROM_CENTRE};
    }
    if (plot.kind == CIVSIM_PLOT_KIND_FARM) {
        return GroundBounds{
            plot.x - FARM_PLOT_REACH_FROM_CENTRE,
            plot.x + FARM_PLOT_REACH_FROM_CENTRE,
            plot.z - FARM_PLOT_REACH_FROM_CENTRE,
            plot.z + FARM_PLOT_REACH_FROM_CENTRE};
    }
    return GroundBounds{
        plot.x - HOUSE_PLOT_REACH_EAST_AND_WEST_OF_DOORSTEP,
        plot.x + HOUSE_PLOT_REACH_EAST_AND_WEST_OF_DOORSTEP,
        plot.z,
        plot.z + HOUSE_PLOT_REACH_SOUTH_OF_DOORSTEP};
}

GroundBounds territory_bounds_of(const Civilization& civilization) {
    int32_t first_cell_x = land_cell_containing(civilization.settlement_x) - LAND_RADIUS_IN_CELLS;
    int32_t first_cell_z = land_cell_containing(civilization.settlement_z) - LAND_RADIUS_IN_CELLS;
    return GroundBounds{
        first_cell_x * CIVSIM_LAND_CELL_SIZE,
        (first_cell_x + LAND_CELLS_ACROSS) * CIVSIM_LAND_CELL_SIZE - 1,
        first_cell_z * CIVSIM_LAND_CELL_SIZE,
        (first_cell_z + LAND_CELLS_ACROSS) * CIVSIM_LAND_CELL_SIZE - 1};
}

bool overlap(const GroundBounds& first, const GroundBounds& second) {
    return first.west_x <= second.east_x && second.west_x <= first.east_x
        && first.north_z <= second.south_z && second.north_z <= first.south_z;
}

bool lies_within(const GroundBounds& inner, const GroundBounds& outer) {
    return outer.west_x <= inner.west_x && inner.east_x <= outer.east_x
        && outer.north_z <= inner.north_z && inner.south_z <= outer.south_z;
}

bool is_cleared(const Plot& plot) {
    return plot.clearing_labour_done == PLOT_CLEARING_LABOUR_STEPS;
}

bool is_unfinished_house(const Plot& plot) {
    return plot.kind == CIVSIM_PLOT_KIND_HOUSE && plot.labour_done < HOUSE_LABOUR_STEPS;
}

bool is_cleared_stockpile(const Plot& plot) {
    return plot.kind == CIVSIM_PLOT_KIND_STOCKPILE && is_cleared(plot);
}

bool is_cleared_farm(const Plot& plot) {
    return plot.kind == CIVSIM_PLOT_KIND_FARM && is_cleared(plot);
}

bool is_sown(const Plot& plot) {
    return plot.sowing_labour_done == FARM_SOWING_LABOUR_STEPS;
}

bool is_ripe(const Plot& plot) {
    return plot.growing_steps_done == FARM_GROWING_STEPS;
}

bool is_harvesting(int32_t task) {
    return task == CIVSIM_TASK_WALKING_TO_HARVEST || task == CIVSIM_TASK_HARVESTING;
}

bool is_farming(int32_t task) {
    return task == CIVSIM_TASK_WALKING_TO_SOW || task == CIVSIM_TASK_SOWING || is_harvesting(task);
}

int32_t farmers_working_on(const Civilization& civilization, int32_t plot_id) {
    return static_cast<int32_t>(std::count_if(civilization.citizens.begin(), civilization.citizens.end(),
        [plot_id](const Citizen& citizen) { return is_farming(citizen.task) && citizen.plot_id == plot_id; }));
}

int32_t grain_not_yet_claimed_on(const Civilization& civilization, int32_t plot_id) {
    const Plot& plot = civilization.plots[plot_id];
    if (!is_cleared_farm(plot) || !is_ripe(plot)) {
        return 0;
    }
    int32_t not_yet_claimed = FARM_GRAIN_PER_HARVEST - plot.grain_harvested;
    for (const Citizen& citizen : civilization.citizens) {
        if (is_harvesting(citizen.task) && citizen.plot_id == plot_id) {
            --not_yet_claimed;
        }
    }
    return not_yet_claimed;
}

bool a_farm_awaits_harvest(const Civilization& civilization) {
    for (int32_t plot_id = 0; plot_id < static_cast<int32_t>(civilization.plots.size()); ++plot_id) {
        if (grain_not_yet_claimed_on(civilization, plot_id) > 0) {
            return true;
        }
    }
    return false;
}

void grow_farms(Civilization& civilization) {
    for (Plot& plot : civilization.plots) {
        if (is_cleared_farm(plot) && is_sown(plot) && !is_ripe(plot)) {
            ++plot.growing_steps_done;
        }
    }
}

bool is_stockpile_id(const std::vector<Plot>& plots, int32_t holder) {
    return holder >= 0 && holder < static_cast<int32_t>(plots.size())
        && plots[holder].kind == CIVSIM_PLOT_KIND_STOCKPILE;
}

int32_t total_of(const std::vector<int32_t>& amounts_by_goods_id) {
    return std::accumulate(amounts_by_goods_id.begin(), amounts_by_goods_id.end(), 0);
}

bool caravan_is_gone(const Civilization& civilization) {
    return total_of(civilization.caravan_goods_by_goods_id) == 0;
}

bool reserves_room_in_holder(int32_t task) {
    return task == CIVSIM_TASK_WALKING_TO_TREES || task == CIVSIM_TASK_FELLING_TREE
        || task == CIVSIM_TASK_CARRYING_WOOD_TO_STOCKPILE || task == CIVSIM_TASK_WALKING_TO_CARAVAN
        || task == CIVSIM_TASK_HAULING_TO_STOCKPILE || is_harvesting(task);
}

int32_t room_left_in(const Civilization& civilization, int32_t stockpile_id) {
    int32_t room_left = STOCKPILE_CAPACITY - total_of(civilization.plots[stockpile_id].stock_by_goods_id);
    for (const Citizen& citizen : civilization.citizens) {
        if (reserves_room_in_holder(citizen.task) && citizen.holder == stockpile_id) {
            --room_left;
        }
    }
    return room_left;
}

bool a_stockpile_has_room(const Civilization& civilization) {
    for (int32_t plot_id = 0; plot_id < static_cast<int32_t>(civilization.plots.size()); ++plot_id) {
        if (is_cleared_stockpile(civilization.plots[plot_id]) && room_left_in(civilization, plot_id) > 0) {
            return true;
        }
    }
    return false;
}

int32_t caravan_goods_not_yet_claimed(const Civilization& civilization) {
    int32_t not_yet_claimed = total_of(civilization.caravan_goods_by_goods_id);
    for (const Citizen& citizen : civilization.citizens) {
        if (citizen.task == CIVSIM_TASK_WALKING_TO_CARAVAN) {
            --not_yet_claimed;
        }
    }
    return not_yet_claimed;
}

double distance_between(Position from, Position to) {
    return std::hypot(to.x - from.x, to.z - from.z);
}

Position holder_position(const Civilization& civilization, int32_t holder) {
    return holder == CIVSIM_GOODS_HELD_BY_CARAVAN
        ? settlement_position(civilization)
        : plot_position(civilization.plots[holder]);
}

std::vector<int32_t>& goods_held_by(Civilization& civilization, int32_t holder) {
    return holder == CIVSIM_GOODS_HELD_BY_CARAVAN
        ? civilization.caravan_goods_by_goods_id
        : civilization.plots[holder].stock_by_goods_id;
}

std::optional<int32_t> nearest_stockpile_with_room(const Civilization& civilization, Position from) {
    std::optional<int32_t> nearest;
    for (int32_t plot_id = 0; plot_id < static_cast<int32_t>(civilization.plots.size()); ++plot_id) {
        const Plot& plot = civilization.plots[plot_id];
        if (is_cleared_stockpile(plot) && room_left_in(civilization, plot_id) > 0
                && (!nearest.has_value() || distance_between(from, plot_position(plot))
                    < distance_between(from, holder_position(civilization, *nearest)))) {
            nearest = plot_id;
        }
    }
    return nearest;
}

std::optional<int32_t> nearest_holder_of(const Civilization& civilization, int32_t goods_id, Position from) {
    std::optional<int32_t> nearest;
    if (civilization.caravan_goods_by_goods_id[goods_id] > 0) {
        nearest = CIVSIM_GOODS_HELD_BY_CARAVAN;
    }
    for (int32_t plot_id = 0; plot_id < static_cast<int32_t>(civilization.plots.size()); ++plot_id) {
        const Plot& plot = civilization.plots[plot_id];
        if (plot.kind == CIVSIM_PLOT_KIND_STOCKPILE && plot.stock_by_goods_id[goods_id] > 0
                && (!nearest.has_value() || distance_between(from, plot_position(plot))
                    < distance_between(from, holder_position(civilization, *nearest)))) {
            nearest = plot_id;
        }
    }
    return nearest;
}

int32_t first_goods_held(const std::vector<int32_t>& amounts_by_goods_id) {
    auto first_held = std::find_if(amounts_by_goods_id.begin(), amounts_by_goods_id.end(),
        [](int32_t amount) { return amount > 0; });
    return static_cast<int32_t>(first_held - amounts_by_goods_id.begin());
}

void take_one_from(std::vector<int32_t>& held_by_goods_id, int32_t goods_id, Citizen& citizen) {
    --held_by_goods_id[goods_id];
    citizen.carried_goods_id = goods_id;
    citizen.carried_amount = 1;
}

void stop_carrying(Citizen& citizen) {
    citizen.carried_goods_id = CIVSIM_GOODS_NONE;
    citizen.carried_amount = 0;
}

void put_down_into(std::vector<int32_t>& held_by_goods_id, Citizen& citizen) {
    held_by_goods_id[citizen.carried_goods_id] += citizen.carried_amount;
    stop_carrying(citizen);
}

std::vector<civsim_goods_stock_message> goods_stocks_of(int32_t civilization_id, const Civilization& civilization) {
    std::vector<civsim_goods_stock_message> goods_stocks;
    auto add_goods_held_by = [&](int32_t holder, const std::vector<int32_t>& amounts_by_goods_id) {
        for (int32_t goods_id = 0; goods_id < static_cast<int32_t>(amounts_by_goods_id.size()); ++goods_id) {
            goods_stocks.push_back(
                civsim_goods_stock_message{civilization_id, goods_id, amounts_by_goods_id[goods_id], holder});
        }
    };
    if (!caravan_is_gone(civilization)) {
        add_goods_held_by(CIVSIM_GOODS_HELD_BY_CARAVAN, civilization.caravan_goods_by_goods_id);
    }
    for (int32_t plot_id = 0; plot_id < static_cast<int32_t>(civilization.plots.size()); ++plot_id) {
        if (civilization.plots[plot_id].kind == CIVSIM_PLOT_KIND_STOCKPILE) {
            add_goods_held_by(plot_id, civilization.plots[plot_id].stock_by_goods_id);
        }
    }
    return goods_stocks;
}

bool walk_to_destination(Citizen& citizen) {
    double distance_x = citizen.destination.x - citizen.position.x;
    double distance_z = citizen.destination.z - citizen.position.z;
    double distance = std::hypot(distance_x, distance_z);
    if (distance <= CITIZEN_DISTANCE_PER_STEP) {
        citizen.position = citizen.destination;
        return true;
    }
    citizen.position.x += distance_x / distance * CITIZEN_DISTANCE_PER_STEP;
    citizen.position.z += distance_z / distance * CITIZEN_DISTANCE_PER_STEP;
    return false;
}

int32_t steps_to_walk(Position from, Position to) {
    double distance = std::hypot(to.x - from.x, to.z - from.z);
    return std::max(1, static_cast<int32_t>(std::ceil(distance / CITIZEN_DISTANCE_PER_STEP)));
}

bool let_walk_elapse(Citizen& citizen) {
    if (citizen.steps_left_to_walk == 0) {
        citizen.steps_left_to_walk = steps_to_walk(citizen.position, citizen.destination);
    }
    if (--citizen.steps_left_to_walk > 0) {
        return false;
    }
    citizen.position = citizen.destination;
    return true;
}

bool has_reached_destination(Citizen& citizen, bool is_watched) {
    return is_watched ? walk_to_destination(citizen) : let_walk_elapse(citizen);
}

Position current_position(const Citizen& citizen) {
    if (citizen.steps_left_to_walk == 0) {
        return citizen.position;
    }
    double distance_x = citizen.destination.x - citizen.position.x;
    double distance_z = citizen.destination.z - citizen.position.z;
    double distance = std::hypot(distance_x, distance_z);
    double distance_left = std::min(distance, citizen.steps_left_to_walk * CITIZEN_DISTANCE_PER_STEP);
    return Position{citizen.destination.x - distance_x / distance * distance_left,
        citizen.destination.z - distance_z / distance * distance_left};
}

void set_out(Citizen& citizen, int32_t task, Position destination) {
    citizen.task = task;
    citizen.destination = destination;
}

void request_land_of(const Civilization& civilization, MessageBatch& outbound) {
    outbound.append(CIVSIM_MESSAGE_LAND_REQUEST, civsim_land_request_message{
        land_cell_containing(civilization.settlement_x) - LAND_RADIUS_IN_CELLS,
        land_cell_containing(civilization.settlement_z) - LAND_RADIUS_IN_CELLS,
        LAND_CELLS_ACROSS,
        LAND_CELLS_ACROSS});
}

bool works_on_a_plot(int32_t task) {
    return task == CIVSIM_TASK_WALKING_TO_FETCH_WOOD || task == CIVSIM_TASK_CARRYING_WOOD_TO_PLOT
        || task == CIVSIM_TASK_WALKING_TO_PLOT || task == CIVSIM_TASK_BUILDING
        || task == CIVSIM_TASK_WALKING_TO_CLEAR_PLOT || task == CIVSIM_TASK_CLEARING_PLOT || is_farming(task);
}

std::string listing_of(const std::vector<std::string>& goods_names) {
    std::string listing;
    for (const std::string& goods_name : goods_names) {
        listing += (listing.empty() ? "" : ", ") + goods_name;
    }
    return "[" + listing + "]";
}

Plot read_plot(SaveFileReader& reader, int32_t goods_count) {
    Plot plot{
        reader.read_int32("kind", CIVSIM_PLOT_KIND_HOUSE, CIVSIM_PLOT_KIND_FARM),
        reader.read_int32("x", LOWEST_INT32, HIGHEST_INT32),
        reader.read_int32("z", LOWEST_INT32, HIGHEST_INT32),
        reader.read_int32("clearing_labour_done", 0, PLOT_CLEARING_LABOUR_STEPS),
        reader.read_int32("wood_delivered", 0, HOUSE_WOOD),
        reader.read_int32("labour_done", 0, HOUSE_LABOUR_STEPS),
        {},
        reader.read_int32("sowing_labour_done", 0, FARM_SOWING_LABOUR_STEPS),
        reader.read_int32("growing_steps_done", 0, FARM_GROWING_STEPS),
        reader.read_int32("grain_harvested", 0, FARM_GRAIN_PER_HARVEST - 1)};
    if (plot.kind == CIVSIM_PLOT_KIND_STOCKPILE) {
        for (int32_t goods_id = 0; goods_id < goods_count; ++goods_id) {
            plot.stock_by_goods_id.push_back(reader.read_int32("stock", 0, STOCKPILE_CAPACITY));
        }
        if (total_of(plot.stock_by_goods_id) > STOCKPILE_CAPACITY) {
            reader.fail("a Stockpile holds " + std::to_string(total_of(plot.stock_by_goods_id))
                + " Goods, more than its capacity " + std::to_string(STOCKPILE_CAPACITY));
        }
    }
    return plot;
}

Citizen read_citizen(SaveFileReader& reader, const std::vector<Plot>& plots, int32_t goods_count) {
    Citizen citizen{
        Position{reader.read_real("position_x"), reader.read_real("position_z")},
        reader.read_int32("job", CIVSIM_JOB_WORKER, CIVSIM_JOB_FARM),
        reader.read_int32("task", CIVSIM_TASK_IDLE, CIVSIM_TASK_HARVESTING),
        reader.read_int32("carried_goods_id", CIVSIM_GOODS_NONE, goods_count - 1),
        reader.read_int32("carried_amount", 0, HIGHEST_INT32),
        Position{reader.read_real("destination_x"), reader.read_real("destination_z")},
        reader.read_int32("plot_id", 0, HIGHEST_INT32),
        reader.read_int32("holder", CIVSIM_GOODS_HELD_BY_CARAVAN, HIGHEST_INT32),
        reader.read_int32("task_steps_done", 0, std::max(STEPS_TO_FELL_A_TREE, STEPS_TO_HARVEST_ONE_GRAIN)),
        reader.read_int32("steps_left_to_walk", 0, HIGHEST_INT32)};
    int32_t plot_count = static_cast<int32_t>(plots.size());
    if (works_on_a_plot(citizen.task) && citizen.plot_id >= plot_count) {
        reader.fail("a Citizen works on Plot " + std::to_string(citizen.plot_id) + " of a Civilization with "
            + std::to_string(plot_count) + " Plots");
    }
    if (is_farming(citizen.task) && plots[citizen.plot_id].kind != CIVSIM_PLOT_KIND_FARM) {
        reader.fail("a Citizen farms Plot " + std::to_string(citizen.plot_id) + ", which is not a Farm");
    }
    if (reserves_room_in_holder(citizen.task) && !is_stockpile_id(plots, citizen.holder)) {
        reader.fail("a Citizen stores into Plot " + std::to_string(citizen.holder) + ", which is not a Stockpile");
    }
    if (citizen.task == CIVSIM_TASK_WALKING_TO_FETCH_WOOD && citizen.holder != CIVSIM_GOODS_HELD_BY_CARAVAN
            && !is_stockpile_id(plots, citizen.holder)) {
        reader.fail("a Citizen fetches from Plot " + std::to_string(citizen.holder)
            + ", which is neither the Caravan nor a Stockpile");
    }
    if ((citizen.carried_goods_id == CIVSIM_GOODS_NONE) != (citizen.carried_amount == 0)) {
        reader.fail("a Citizen carries " + std::to_string(citizen.carried_amount) + " of Goods "
            + std::to_string(citizen.carried_goods_id));
    }
    return citizen;
}

}

Simulation::Simulation(const std::filesystem::path& data_directory)
    : catalogue(read_goods_catalogue(data_directory / "goods.txt")),
      caravan(read_caravan(data_directory / "caravan.txt", catalogue)),
      wood_goods_id(catalogue.id_of("wood")),
      grain_goods_id(catalogue.id_of("grain")) {}

void Simulation::handle_inbound(int32_t kind, const uint8_t* payload, MessageBatch& outbound) {
    switch (kind) {
        case CIVSIM_MESSAGE_FOUND_CIVILIZATION:
            found_civilization(read_payload<civsim_found_civilization_message>(payload), outbound);
            break;
        case CIVSIM_MESSAGE_LAND_CELL:
            remember_untouched_land_cell(read_payload<civsim_land_cell_message>(payload));
            break;
        case CIVSIM_MESSAGE_SET_JOB_CITIZENS:
            set_job_citizens(read_payload<civsim_set_job_citizens_message>(payload), outbound);
            break;
        case CIVSIM_MESSAGE_PLACE_PLOT:
            place_plot(read_payload<civsim_place_plot_message>(payload), outbound);
            break;
        case CIVSIM_MESSAGE_CIVILIZATION_REQUEST:
            report_civilization(read_payload<civsim_civilization_request_message>(payload).civilization_id, outbound);
            break;
        case CIVSIM_MESSAGE_WATCHERS:
            expect_watchers(read_payload<civsim_watchers_message>(payload));
            break;
        case CIVSIM_MESSAGE_WATCHER:
            add_arriving_watcher(read_payload<civsim_watcher_message>(payload));
            break;
        default:
            throw std::logic_error("the simulation was handed inbound message kind " + std::to_string(kind)
                + ", which it does not handle");
    }
}

void Simulation::advance(MessageBatch& outbound) {
    if (std::exchange(was_loaded_since_last_step, false)) {
        request_land_missing_from_surveys(outbound);
    }
    bool watchers_were_replaced = std::exchange(watchers_were_replaced_since_last_step, false);
    for (int32_t civilization_id = 0; civilization_id < civilization_count(); ++civilization_id) {
        Civilization& civilization = civilizations[civilization_id];
        if (watchers_were_replaced) {
            notice_whether_watched(civilization_id, outbound);
        }
        if (civilization.is_led_by_ai_ruler && civilization.plots.empty()) {
            let_ai_ruler_give_orders(civilization_id, outbound);
        }
        grow_farms(civilization);
        for (Citizen& citizen : civilization.citizens) {
            advance_citizen(civilization, citizen);
        }
        tell_ruler_once_there_is_nowhere_to_store(civilization_id, outbound);
        if (watchers_were_replaced && civilization.is_watched) {
            report_watched_civilization(civilization_id, outbound);
        }
    }
}

int32_t Simulation::civilization_count() const {
    return static_cast<int32_t>(civilizations.size());
}

void Simulation::save_state(SaveFileWriter& writer) const {
    writer.write_integer("goods_count", static_cast<int64_t>(catalogue.goods_names.size()));
    for (const std::string& goods_name : catalogue.goods_names) {
        writer.write_word("goods", goods_name);
    }
    writer.write_integer("land_cell_count", static_cast<int64_t>(land.size()));
    for (const auto& [coordinates, cell] : land) {
        writer.write_integer("cell_x", coordinates.first);
        writer.write_integer("cell_z", coordinates.second);
        writer.write_integer("biome", cell.biome);
        writer.write_integer("ground_height", cell.ground_height);
        writer.write_integer("trees", cell.trees);
        writer.write_integer("trees_harvested", cell.trees_harvested);
    }
    writer.write_integer("civilization_count", civilization_count());
    for (const Civilization& civilization : civilizations) {
        writer.write_integer("settlement_x", civilization.settlement_x);
        writer.write_integer("settlement_z", civilization.settlement_z);
        writer.write_integer("is_led_by_ai_ruler", civilization.is_led_by_ai_ruler ? 1 : 0);
        writer.write_integer("ruler_is_told_nowhere_to_store", civilization.ruler_is_told_nowhere_to_store ? 1 : 0);
        for (int32_t amount : civilization.caravan_goods_by_goods_id) {
            writer.write_integer("caravan_goods", amount);
        }
        writer.write_integer("plot_count", static_cast<int64_t>(civilization.plots.size()));
        for (const Plot& plot : civilization.plots) {
            writer.write_integer("kind", plot.kind);
            writer.write_integer("x", plot.x);
            writer.write_integer("z", plot.z);
            writer.write_integer("clearing_labour_done", plot.clearing_labour_done);
            writer.write_integer("wood_delivered", plot.wood_delivered);
            writer.write_integer("labour_done", plot.labour_done);
            writer.write_integer("sowing_labour_done", plot.sowing_labour_done);
            writer.write_integer("growing_steps_done", plot.growing_steps_done);
            writer.write_integer("grain_harvested", plot.grain_harvested);
            for (int32_t amount : plot.stock_by_goods_id) {
                writer.write_integer("stock", amount);
            }
        }
        writer.write_integer("citizen_count", static_cast<int64_t>(civilization.citizens.size()));
        for (const Citizen& citizen : civilization.citizens) {
            writer.write_real("position_x", citizen.position.x);
            writer.write_real("position_z", citizen.position.z);
            writer.write_integer("job", citizen.job);
            writer.write_integer("task", citizen.task);
            writer.write_integer("carried_goods_id", citizen.carried_goods_id);
            writer.write_integer("carried_amount", citizen.carried_amount);
            writer.write_real("destination_x", citizen.destination.x);
            writer.write_real("destination_z", citizen.destination.z);
            writer.write_integer("plot_id", citizen.plot_id);
            writer.write_integer("holder", citizen.holder);
            writer.write_integer("task_steps_done", citizen.task_steps_done);
            writer.write_integer("steps_left_to_walk", citizen.steps_left_to_walk);
        }
    }
}

void Simulation::load_state(SaveFileReader& reader) {
    int32_t saved_goods_count = reader.read_int32("goods_count", 0, HIGHEST_INT32);
    std::vector<std::string> saved_goods_names;
    for (int32_t goods_id = 0; goods_id < saved_goods_count; ++goods_id) {
        saved_goods_names.push_back(reader.read_word("goods"));
    }
    if (saved_goods_names != catalogue.goods_names) {
        reader.fail("the save file was written with the Goods " + listing_of(saved_goods_names)
            + ", but the Goods catalogue " + catalogue.file_path.string() + " lists "
            + listing_of(catalogue.goods_names));
    }

    int32_t land_cell_count = reader.read_int32("land_cell_count", 0, HIGHEST_INT32);
    for (int32_t land_cell_index = 0; land_cell_index < land_cell_count; ++land_cell_index) {
        int32_t cell_x = reader.read_int32("cell_x", LOWEST_INT32, HIGHEST_INT32);
        int32_t cell_z = reader.read_int32("cell_z", LOWEST_INT32, HIGHEST_INT32);
        LandCell cell{
            reader.read_int32("biome", LOWEST_INT32, HIGHEST_INT32),
            reader.read_int32("ground_height", LOWEST_INT32, HIGHEST_INT32),
            reader.read_int32("trees", 0, HIGHEST_INT32),
            reader.read_int32("trees_harvested", 0, HIGHEST_INT32)};
        if (!land.try_emplace({cell_x, cell_z}, cell).second) {
            reader.fail("Land cell (" + std::to_string(cell_x) + ", " + std::to_string(cell_z) + ") is saved twice");
        }
    }

    int32_t saved_civilization_count = reader.read_int32("civilization_count", 0, HIGHEST_INT32);
    for (int32_t civilization_id = 0; civilization_id < saved_civilization_count; ++civilization_id) {
        Civilization civilization{
            reader.read_int32("settlement_x", LOWEST_INT32, HIGHEST_INT32),
            reader.read_int32("settlement_z", LOWEST_INT32, HIGHEST_INT32),
            {}, {}, {}};
        civilization.is_led_by_ai_ruler = reader.read_int32("is_led_by_ai_ruler", 0, 1) == 1;
        civilization.ruler_is_told_nowhere_to_store = reader.read_int32("ruler_is_told_nowhere_to_store", 0, 1) == 1;
        for (int32_t goods_id = 0; goods_id < saved_goods_count; ++goods_id) {
            civilization.caravan_goods_by_goods_id.push_back(reader.read_int32("caravan_goods", 0, HIGHEST_INT32));
        }
        int32_t plot_count = reader.read_int32("plot_count", 0, HIGHEST_INT32);
        for (int32_t plot_id = 0; plot_id < plot_count; ++plot_id) {
            civilization.plots.push_back(read_plot(reader, saved_goods_count));
        }
        int32_t citizen_count = reader.read_int32("citizen_count", 0, HIGHEST_INT32);
        for (int32_t citizen_id = 0; citizen_id < citizen_count; ++citizen_id) {
            civilization.citizens.push_back(read_citizen(reader, civilization.plots, saved_goods_count));
        }
        civilizations.push_back(std::move(civilization));
    }
    was_loaded_since_last_step = true;
}

void Simulation::found_civilization(const civsim_found_civilization_message& order, MessageBatch& outbound) {
    if (order.ruler != CIVSIM_RULER_PLAYER && order.ruler != CIVSIM_RULER_AI) {
        throw std::invalid_argument("a Civilization was to be founded at (" + std::to_string(order.x) + ", "
            + std::to_string(order.z) + ") with unknown Ruler kind " + std::to_string(order.ruler));
    }
    Civilization civilization{order.x, order.z, caravan.goods_amounts_by_goods_id, {}, {}};
    civilization.is_led_by_ai_ruler = order.ruler == CIVSIM_RULER_AI;
    civilization.citizens.assign(static_cast<size_t>(caravan.settler_count),
        Citizen{settlement_position(civilization)});
    civilizations.push_back(civilization);

    request_land_of(civilization, outbound);
    report_civilization(civilization_count() - 1, outbound);
}

void Simulation::remember_untouched_land_cell(const civsim_land_cell_message& answer) {
    if (answer.trees < 0) {
        throw std::invalid_argument("Land cell (" + std::to_string(answer.cell_x) + ", "
            + std::to_string(answer.cell_z) + ") was answered with a negative tree amount "
            + std::to_string(answer.trees));
    }
    land.try_emplace({answer.cell_x, answer.cell_z}, LandCell{answer.biome, answer.ground_height, answer.trees});
}

void Simulation::set_job_citizens(const civsim_set_job_citizens_message& order, MessageBatch& outbound) {
    auto refuse = [&](int32_t reason) {
        outbound.append(CIVSIM_MESSAGE_ORDER_REFUSED, civsim_order_refused_message{
            CIVSIM_MESSAGE_SET_JOB_CITIZENS, order.civilization_id, reason, 0});
    };
    if (!is_founded(order.civilization_id)) {
        return refuse(CIVSIM_REFUSAL_UNKNOWN_CIVILIZATION);
    }
    if (order.job != CIVSIM_JOB_GATHER_WOOD && order.job != CIVSIM_JOB_FARM) {
        return refuse(CIVSIM_REFUSAL_UNKNOWN_JOB);
    }
    std::vector<Citizen>& citizens = civilizations[order.civilization_id].citizens;
    int32_t with_another_job = static_cast<int32_t>(std::count_if(citizens.begin(), citizens.end(),
        [&](const Citizen& citizen) { return citizen.job != CIVSIM_JOB_WORKER && citizen.job != order.job; }));
    if (order.citizen_count < 0 || order.citizen_count + with_another_job > static_cast<int32_t>(citizens.size())) {
        return refuse(CIVSIM_REFUSAL_CITIZEN_COUNT_OUT_OF_RANGE);
    }
    int32_t with_the_job = static_cast<int32_t>(std::count_if(citizens.begin(), citizens.end(),
        [&](const Citizen& citizen) { return citizen.job == order.job; }));
    for (Citizen& citizen : citizens) {
        if (with_the_job < order.citizen_count && citizen.job == CIVSIM_JOB_WORKER) {
            citizen.job = order.job;
            ++with_the_job;
        }
    }
    for (auto citizen = citizens.rbegin(); citizen != citizens.rend(); ++citizen) {
        if (with_the_job > order.citizen_count && citizen->job == order.job) {
            citizen->job = CIVSIM_JOB_WORKER;
            --with_the_job;
        }
    }
}

void Simulation::place_plot(const civsim_place_plot_message& order, MessageBatch& outbound) {
    auto refuse = [&](int32_t reason) {
        outbound.append(CIVSIM_MESSAGE_ORDER_REFUSED, civsim_order_refused_message{
            CIVSIM_MESSAGE_PLACE_PLOT, order.civilization_id, reason, 0});
    };
    if (!is_founded(order.civilization_id)) {
        return refuse(CIVSIM_REFUSAL_UNKNOWN_CIVILIZATION);
    }
    if (order.kind != CIVSIM_PLOT_KIND_HOUSE && order.kind != CIVSIM_PLOT_KIND_STOCKPILE
            && order.kind != CIVSIM_PLOT_KIND_FARM) {
        return refuse(CIVSIM_REFUSAL_UNKNOWN_PLOT_KIND);
    }
    Plot plot{order.kind, order.x, order.z};
    GroundBounds plot_bounds = bounds_of(plot);
    if (!lies_within(plot_bounds, territory_bounds_of(civilizations[order.civilization_id]))) {
        return refuse(CIVSIM_REFUSAL_PLOT_OUTSIDE_TERRITORY);
    }
    for (int32_t rival_id = 0; rival_id < civilization_count(); ++rival_id) {
        if (rival_id != order.civilization_id
                && overlap(plot_bounds, territory_bounds_of(civilizations[rival_id]))) {
            return refuse(CIVSIM_REFUSAL_PLOT_IN_RIVAL_TERRITORY);
        }
    }
    std::vector<Plot>& plots = civilizations[order.civilization_id].plots;
    for (const Plot& marked_plot : plots) {
        if (overlap(plot_bounds, bounds_of(marked_plot))) {
            return refuse(CIVSIM_REFUSAL_PLOT_OVERLAPS_PLOT);
        }
    }
    if (plot.kind == CIVSIM_PLOT_KIND_STOCKPILE) {
        plot.stock_by_goods_id.assign(catalogue.goods_names.size(), 0);
    }
    plots.push_back(plot);
}

void Simulation::report_civilization(int32_t civilization_id, MessageBatch& outbound) {
    const Civilization& civilization = civilization_named_by(civilization_id, "Civilization request");
    LandSurvey survey = survey_land_of(civilization);
    std::vector<civsim_goods_stock_message> goods_stocks = goods_stocks_of(civilization_id, civilization);

    outbound.append(CIVSIM_MESSAGE_CIVILIZATION, civsim_civilization_message{
        civilization_id,
        civilization.settlement_x,
        civilization.settlement_z,
        survey.trees,
        static_cast<int32_t>(goods_stocks.size()),
        static_cast<int32_t>(civilization.citizens.size()),
        static_cast<int32_t>(civilization.plots.size()),
        civilization.is_watched ? 1 : 0});
    for (const civsim_goods_stock_message& goods_stock : goods_stocks) {
        outbound.append(CIVSIM_MESSAGE_GOODS_STOCK, goods_stock);
    }
    for (int32_t citizen_id = 0; citizen_id < static_cast<int32_t>(civilization.citizens.size()); ++citizen_id) {
        outbound.append(CIVSIM_MESSAGE_CITIZEN, citizen_message_of(civilization_id, citizen_id));
    }
    for (int32_t plot_id = 0; plot_id < static_cast<int32_t>(civilization.plots.size()); ++plot_id) {
        outbound.append(CIVSIM_MESSAGE_PLOT, plot_message_of(civilization_id, plot_id, survey));
    }
}

void Simulation::expect_watchers(const civsim_watchers_message& announcement) {
    if (!arriving_watchers.have_all_arrived()) {
        throw std::invalid_argument("a new set of watchers was announced after only "
            + std::to_string(arriving_watchers.positions.size()) + " of the "
            + std::to_string(arriving_watchers.expected_count) + " watchers of the previous set arrived");
    }
    if (announcement.watcher_count < 0) {
        throw std::invalid_argument("a set of watchers was announced with the negative count "
            + std::to_string(announcement.watcher_count));
    }
    arriving_watchers = ArrivingWatchers{announcement.watcher_count, {}};
    replace_watchers_once_all_arrived();
}

void Simulation::add_arriving_watcher(const civsim_watcher_message& watcher) {
    if (arriving_watchers.have_all_arrived()) {
        throw std::invalid_argument("a watcher arrived outside an announced set of watchers");
    }
    arriving_watchers.positions.push_back(Position{watcher.x, watcher.z});
    replace_watchers_once_all_arrived();
}

void Simulation::replace_watchers_once_all_arrived() {
    if (arriving_watchers.have_all_arrived()) {
        watchers = arriving_watchers.positions;
        watchers_were_replaced_since_last_step = true;
    }
}

void Simulation::notice_whether_watched(int32_t civilization_id, MessageBatch& outbound) {
    Civilization& civilization = civilizations[civilization_id];
    bool is_watched = false;
    for (const Position& watcher : watchers) {
        is_watched = is_watched || std::hypot(watcher.x - civilization.settlement_x,
            watcher.z - civilization.settlement_z) <= WATCHED_DISTANCE;
    }
    if (is_watched != civilization.is_watched) {
        civilization.is_watched = is_watched;
        if (is_watched) {
            for (Citizen& citizen : civilization.citizens) {
                citizen.position = current_position(citizen);
                citizen.steps_left_to_walk = 0;
            }
        }
        outbound.append(CIVSIM_MESSAGE_CIVILIZATION_WATCHED,
            civsim_civilization_watched_message{civilization_id, is_watched ? 1 : 0});
    }
}

void Simulation::report_watched_civilization(int32_t civilization_id, MessageBatch& outbound) const {
    const Civilization& civilization = civilizations[civilization_id];
    LandSurvey survey = survey_land_of(civilization);

    for (int32_t citizen_id = 0; citizen_id < static_cast<int32_t>(civilization.citizens.size()); ++citizen_id) {
        outbound.append(CIVSIM_MESSAGE_WATCHED_CITIZEN, citizen_message_of(civilization_id, citizen_id));
    }
    for (int32_t plot_id = 0; plot_id < static_cast<int32_t>(civilization.plots.size()); ++plot_id) {
        outbound.append(CIVSIM_MESSAGE_WATCHED_PLOT, plot_message_of(civilization_id, plot_id, survey));
    }
    for_each_land_cell_of(civilization, [&](int32_t cell_x, int32_t cell_z) {
        auto known_cell = land.find({cell_x, cell_z});
        if (known_cell != land.end() && known_cell->second.trees_harvested > 0) {
            outbound.append(CIVSIM_MESSAGE_HARVESTED_LAND_CELL, civsim_harvested_land_cell_message{
                cell_x, cell_z, known_cell->second.trees_harvested, 0});
        }
    });
}

void Simulation::let_ai_ruler_give_orders(int32_t civilization_id, MessageBatch& outbound) {
    const Civilization& civilization = civilizations[civilization_id];
    int32_t wood_gatherers = static_cast<int32_t>(civilization.citizens.size()) / 2;
    set_job_citizens(civsim_set_job_citizens_message{civilization_id, CIVSIM_JOB_GATHER_WOOD, wood_gatherers, 0},
        outbound);
    place_plot(civsim_place_plot_message{civilization_id,
        civilization.settlement_x + AI_RULER_PLOTS_EAST_OF_SETTLEMENT,
        civilization.settlement_z - AI_RULER_STOCKPILE_PLOT_NORTH_OF_SETTLEMENT,
        CIVSIM_PLOT_KIND_STOCKPILE}, outbound);
    place_plot(civsim_place_plot_message{civilization_id,
        civilization.settlement_x + AI_RULER_PLOTS_EAST_OF_SETTLEMENT, civilization.settlement_z,
        CIVSIM_PLOT_KIND_HOUSE}, outbound);
}

void Simulation::tell_ruler_once_there_is_nowhere_to_store(int32_t civilization_id, MessageBatch& outbound) {
    Civilization& civilization = civilizations[civilization_id];
    bool farm_awaits_harvest = a_farm_awaits_harvest(civilization);
    bool a_gatherer_waits = std::any_of(civilization.citizens.begin(), civilization.citizens.end(),
        [&](const Citizen& citizen) {
            return citizen.task == CIVSIM_TASK_IDLE
                && (citizen.job == CIVSIM_JOB_GATHER_WOOD || (citizen.job == CIVSIM_JOB_FARM && farm_awaits_harvest));
        });
    bool has_nowhere_to_store = a_gatherer_waits && !a_stockpile_has_room(civilization);
    if (has_nowhere_to_store && !civilization.ruler_is_told_nowhere_to_store) {
        outbound.append(CIVSIM_MESSAGE_RULER_TOLD,
            civsim_ruler_told_message{civilization_id, CIVSIM_TOLD_NOWHERE_TO_STORE});
    }
    civilization.ruler_is_told_nowhere_to_store = has_nowhere_to_store;
}

void Simulation::request_land_missing_from_surveys(MessageBatch& outbound) const {
    for (const Civilization& civilization : civilizations) {
        if (!survey_land_of(civilization).is_complete) {
            request_land_of(civilization, outbound);
        }
    }
}

civsim_citizen_message Simulation::citizen_message_of(int32_t civilization_id, int32_t citizen_id) const {
    const Citizen& citizen = civilizations[civilization_id].citizens[citizen_id];
    Position position = current_position(citizen);
    return civsim_citizen_message{
        civilization_id, citizen_id, position.x, position.z,
        citizen.job, citizen.task, citizen.carried_goods_id, citizen.carried_amount};
}

civsim_plot_message Simulation::plot_message_of(
        int32_t civilization_id, int32_t plot_id, const LandSurvey& survey) const {
    const Civilization& civilization = civilizations[civilization_id];
    const Plot& plot = civilization.plots[plot_id];
    bool is_house = plot.kind == CIVSIM_PLOT_KIND_HOUSE;
    bool is_farm = plot.kind == CIVSIM_PLOT_KIND_FARM;
    return civsim_plot_message{
        civilization_id, plot_id, plot.x, plot.z,
        plot.wood_delivered, is_house ? HOUSE_WOOD : 0, plot.labour_done, is_house ? HOUSE_LABOUR_STEPS : 0,
        stall_reason_of(civilization, plot, survey),
        plot.kind, plot.clearing_labour_done, PLOT_CLEARING_LABOUR_STEPS,
        plot.kind == CIVSIM_PLOT_KIND_STOCKPILE ? STOCKPILE_CAPACITY : 0,
        plot.sowing_labour_done, is_farm ? FARM_SOWING_LABOUR_STEPS : 0,
        plot.growing_steps_done, is_farm ? FARM_GROWING_STEPS : 0,
        plot.grain_harvested, is_farm ? FARM_GRAIN_PER_HARVEST : 0, 0};
}

bool Simulation::is_founded(int32_t civilization_id) const {
    return civilization_id >= 0 && civilization_id < civilization_count();
}

Civilization& Simulation::civilization_named_by(int32_t civilization_id, const char* message_name) {
    if (!is_founded(civilization_id)) {
        throw std::invalid_argument(std::string(message_name) + " names unknown Civilization "
            + std::to_string(civilization_id) + "; " + std::to_string(civilization_count())
            + " Civilizations have been founded");
    }
    return civilizations[civilization_id];
}

LandSurvey Simulation::survey_land_of(const Civilization& civilization) const {
    LandSurvey survey{0, true};
    for_each_land_cell_of(civilization, [&](int32_t cell_x, int32_t cell_z) {
        auto known_cell = land.find({cell_x, cell_z});
        if (known_cell == land.end()) {
            survey.is_complete = false;
        } else {
            survey.trees += known_cell->second.trees;
        }
    });
    return survey;
}

std::optional<Position> Simulation::nearest_trees(const Civilization& civilization, Position from) const {
    std::optional<Position> nearest;
    double nearest_distance = 0;
    for_each_land_cell_of(civilization, [&](int32_t cell_x, int32_t cell_z) {
        auto known_cell = land.find({cell_x, cell_z});
        if (known_cell == land.end() || known_cell->second.trees == 0) {
            return;
        }
        Position centre = centre_of_land_cell(cell_x, cell_z);
        double distance = std::hypot(centre.x - from.x, centre.z - from.z);
        if (!nearest.has_value() || distance < nearest_distance) {
            nearest = centre;
            nearest_distance = distance;
        }
    });
    return nearest;
}

int32_t Simulation::wood_still_to_fetch_for(const Civilization& civilization, int32_t plot_id) const {
    int32_t wood_still_to_fetch = HOUSE_WOOD - civilization.plots[plot_id].wood_delivered;
    for (const Citizen& citizen : civilization.citizens) {
        if (citizen.task == CIVSIM_TASK_CARRYING_WOOD_TO_PLOT && citizen.plot_id == plot_id) {
            wood_still_to_fetch -= citizen.carried_amount;
        }
    }
    return wood_still_to_fetch;
}

int32_t Simulation::stall_reason_of(
        const Civilization& civilization, const Plot& plot, const LandSurvey& survey) const {
    if (!is_unfinished_house(plot) || !survey.is_complete) {
        return CIVSIM_STALL_NONE;
    }
    int32_t wood_within_reach = civilization.caravan_goods_by_goods_id[wood_goods_id] + survey.trees;
    for (const Plot& marked_plot : civilization.plots) {
        if (marked_plot.kind == CIVSIM_PLOT_KIND_STOCKPILE) {
            wood_within_reach += marked_plot.stock_by_goods_id[wood_goods_id];
        }
    }
    for (const Citizen& citizen : civilization.citizens) {
        if (citizen.carried_goods_id == wood_goods_id) {
            wood_within_reach += citizen.carried_amount;
        }
    }
    return HOUSE_WOOD - plot.wood_delivered > wood_within_reach
        ? CIVSIM_STALL_LAND_HAS_TOO_FEW_TREES
        : CIVSIM_STALL_NONE;
}

void Simulation::advance_citizen(Civilization& civilization, Citizen& citizen) {
    switch (citizen.task) {
        case CIVSIM_TASK_IDLE:
            choose_task(civilization, citizen);
            break;
        case CIVSIM_TASK_WALKING_TO_TREES:
            if (has_reached_destination(citizen, civilization.is_watched)) {
                citizen.task = CIVSIM_TASK_FELLING_TREE;
                citizen.task_steps_done = 0;
            }
            break;
        case CIVSIM_TASK_FELLING_TREE: {
            LandCell& cell = land.at({land_cell_containing(citizen.position.x),
                land_cell_containing(citizen.position.z)});
            if (cell.trees == 0) {
                citizen.task = CIVSIM_TASK_IDLE;
            } else if (++citizen.task_steps_done == STEPS_TO_FELL_A_TREE) {
                --cell.trees;
                ++cell.trees_harvested;
                citizen.carried_goods_id = wood_goods_id;
                citizen.carried_amount = 1;
                set_out(citizen, CIVSIM_TASK_CARRYING_WOOD_TO_STOCKPILE,
                    holder_position(civilization, citizen.holder));
            }
            break;
        }
        case CIVSIM_TASK_CARRYING_WOOD_TO_STOCKPILE:
        case CIVSIM_TASK_HAULING_TO_STOCKPILE:
            if (has_reached_destination(citizen, civilization.is_watched)) {
                put_down_into(goods_held_by(civilization, citizen.holder), citizen);
                citizen.task = CIVSIM_TASK_IDLE;
            }
            break;
        case CIVSIM_TASK_WALKING_TO_CARAVAN:
            if (has_reached_destination(citizen, civilization.is_watched)) {
                if (caravan_is_gone(civilization)) {
                    citizen.task = CIVSIM_TASK_IDLE;
                } else {
                    std::vector<int32_t>& caravan_goods = civilization.caravan_goods_by_goods_id;
                    take_one_from(caravan_goods, first_goods_held(caravan_goods), citizen);
                    set_out(citizen, CIVSIM_TASK_HAULING_TO_STOCKPILE, holder_position(civilization, citizen.holder));
                }
            }
            break;
        case CIVSIM_TASK_WALKING_TO_FETCH_WOOD:
            if (has_reached_destination(citizen, civilization.is_watched)) {
                std::vector<int32_t>& held_goods = goods_held_by(civilization, citizen.holder);
                if (held_goods[wood_goods_id] > 0 && wood_still_to_fetch_for(civilization, citizen.plot_id) > 0) {
                    take_one_from(held_goods, wood_goods_id, citizen);
                    set_out(citizen, CIVSIM_TASK_CARRYING_WOOD_TO_PLOT,
                        plot_position(civilization.plots[citizen.plot_id]));
                } else {
                    citizen.task = CIVSIM_TASK_IDLE;
                }
            }
            break;
        case CIVSIM_TASK_CARRYING_WOOD_TO_PLOT:
            if (has_reached_destination(citizen, civilization.is_watched)) {
                civilization.plots[citizen.plot_id].wood_delivered += citizen.carried_amount;
                stop_carrying(citizen);
                citizen.task = CIVSIM_TASK_IDLE;
            }
            break;
        case CIVSIM_TASK_WALKING_TO_PLOT:
            if (has_reached_destination(citizen, civilization.is_watched)) {
                citizen.task = CIVSIM_TASK_BUILDING;
            }
            break;
        case CIVSIM_TASK_BUILDING: {
            Plot& plot = civilization.plots[citizen.plot_id];
            if (plot.labour_done == HOUSE_LABOUR_STEPS) {
                citizen.task = CIVSIM_TASK_IDLE;
            } else {
                ++plot.labour_done;
            }
            break;
        }
        case CIVSIM_TASK_WALKING_TO_CLEAR_PLOT:
            if (has_reached_destination(citizen, civilization.is_watched)) {
                citizen.task = CIVSIM_TASK_CLEARING_PLOT;
            }
            break;
        case CIVSIM_TASK_CLEARING_PLOT: {
            Plot& plot = civilization.plots[citizen.plot_id];
            if (is_cleared(plot)) {
                citizen.task = CIVSIM_TASK_IDLE;
            } else {
                ++plot.clearing_labour_done;
            }
            break;
        }
        case CIVSIM_TASK_WALKING_TO_SOW:
            if (has_reached_destination(citizen, civilization.is_watched)) {
                citizen.task = CIVSIM_TASK_SOWING;
            }
            break;
        case CIVSIM_TASK_SOWING: {
            Plot& plot = civilization.plots[citizen.plot_id];
            if (is_sown(plot)) {
                citizen.task = CIVSIM_TASK_IDLE;
            } else {
                ++plot.sowing_labour_done;
            }
            break;
        }
        case CIVSIM_TASK_WALKING_TO_HARVEST:
            if (has_reached_destination(citizen, civilization.is_watched)) {
                citizen.task = CIVSIM_TASK_HARVESTING;
                citizen.task_steps_done = 0;
            }
            break;
        case CIVSIM_TASK_HARVESTING:
            if (++citizen.task_steps_done == STEPS_TO_HARVEST_ONE_GRAIN) {
                Plot& plot = civilization.plots[citizen.plot_id];
                if (++plot.grain_harvested == FARM_GRAIN_PER_HARVEST) {
                    plot.sowing_labour_done = 0;
                    plot.growing_steps_done = 0;
                    plot.grain_harvested = 0;
                }
                citizen.carried_goods_id = grain_goods_id;
                citizen.carried_amount = 1;
                set_out(citizen, CIVSIM_TASK_HAULING_TO_STOCKPILE, holder_position(civilization, citizen.holder));
            }
            break;
        default:
            throw std::logic_error("a Citizen has unknown task " + std::to_string(citizen.task));
    }
}

void Simulation::choose_task(const Civilization& civilization, Citizen& citizen) const {
    if (citizen.job == CIVSIM_JOB_GATHER_WOOD) {
        std::optional<Position> trees = nearest_trees(civilization, citizen.position);
        std::optional<int32_t> stockpile =
            trees.has_value() ? nearest_stockpile_with_room(civilization, *trees) : std::nullopt;
        if (stockpile.has_value()) {
            citizen.holder = *stockpile;
            set_out(citizen, CIVSIM_TASK_WALKING_TO_TREES, *trees);
        }
        return;
    }
    if (citizen.job == CIVSIM_JOB_FARM) {
        choose_farming_task(civilization, citizen);
        return;
    }
    for (int32_t plot_id = 0; plot_id < static_cast<int32_t>(civilization.plots.size()); ++plot_id) {
        if (!is_cleared(civilization.plots[plot_id])) {
            citizen.plot_id = plot_id;
            set_out(citizen, CIVSIM_TASK_WALKING_TO_CLEAR_PLOT, plot_position(civilization.plots[plot_id]));
            return;
        }
    }
    if (caravan_goods_not_yet_claimed(civilization) > 0) {
        if (std::optional<int32_t> stockpile =
                nearest_stockpile_with_room(civilization, settlement_position(civilization))) {
            citizen.holder = *stockpile;
            set_out(citizen, CIVSIM_TASK_WALKING_TO_CARAVAN, settlement_position(civilization));
            return;
        }
    }
    for (int32_t plot_id = 0; plot_id < static_cast<int32_t>(civilization.plots.size()); ++plot_id) {
        const Plot& plot = civilization.plots[plot_id];
        if (!is_unfinished_house(plot)) {
            continue;
        }
        if (plot.wood_delivered == HOUSE_WOOD) {
            citizen.plot_id = plot_id;
            set_out(citizen, CIVSIM_TASK_WALKING_TO_PLOT, plot_position(plot));
            return;
        }
        if (wood_still_to_fetch_for(civilization, plot_id) > 0) {
            if (std::optional<int32_t> holder = nearest_holder_of(civilization, wood_goods_id, citizen.position)) {
                citizen.plot_id = plot_id;
                citizen.holder = *holder;
                set_out(citizen, CIVSIM_TASK_WALKING_TO_FETCH_WOOD, holder_position(civilization, *holder));
                return;
            }
        }
    }
}

void Simulation::choose_farming_task(const Civilization& civilization, Citizen& citizen) const {
    std::optional<int32_t> chosen_farm;
    int32_t chosen_task = CIVSIM_TASK_IDLE;
    std::optional<int32_t> chosen_stockpile;
    for (int32_t plot_id = 0; plot_id < static_cast<int32_t>(civilization.plots.size()); ++plot_id) {
        const Plot& plot = civilization.plots[plot_id];
        if (!is_cleared_farm(plot)
                || (chosen_farm.has_value()
                    && farmers_working_on(civilization, plot_id) >= farmers_working_on(civilization, *chosen_farm))) {
            continue;
        }
        if (!is_sown(plot)) {
            chosen_farm = plot_id;
            chosen_task = CIVSIM_TASK_WALKING_TO_SOW;
        } else if (grain_not_yet_claimed_on(civilization, plot_id) > 0) {
            if (std::optional<int32_t> stockpile = nearest_stockpile_with_room(civilization, plot_position(plot))) {
                chosen_farm = plot_id;
                chosen_task = CIVSIM_TASK_WALKING_TO_HARVEST;
                chosen_stockpile = stockpile;
            }
        }
    }
    if (!chosen_farm.has_value()) {
        return;
    }
    citizen.plot_id = *chosen_farm;
    if (chosen_task == CIVSIM_TASK_WALKING_TO_HARVEST) {
        citizen.holder = *chosen_stockpile;
    }
    set_out(citizen, chosen_task, plot_position(civilization.plots[*chosen_farm]));
}
