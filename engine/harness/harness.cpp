#include "civsim_engine.h"

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <filesystem>
#include <map>
#include <optional>
#include <string>
#include <thread>
#include <utility>
#include <vector>

namespace {

using Clock = std::chrono::steady_clock;
using std::chrono::milliseconds;
using std::chrono::nanoseconds;

constexpr milliseconds REPLY_DEADLINE{10000};

[[noreturn]] void fail(const std::string& reason) {
    std::fprintf(stderr, "FAILED: %s\n", reason.c_str());
    std::exit(1);
}

void require(bool condition, const std::string& reason) {
    if (!condition) {
        fail(reason);
    }
}

void require_ok(int32_t status, const char* call) {
    if (status != CIVSIM_ENGINE_OK) {
        fail(std::string(call) + " failed: " + civsim_engine_last_error());
    }
}

void start_engine(nanoseconds step_length, int64_t steps_per_day, nanoseconds artificial_step_delay,
        const char* save_file = nullptr) {
    civsim_engine_config config{step_length.count(), steps_per_day, artificial_step_delay.count(),
        CIVSIM_HARNESS_DATA_DIRECTORY, save_file};
    require_ok(civsim_engine_start(&config), "civsim_engine_start");
}

std::optional<int64_t> exchange(bool request_calendar) {
    civsim_message_header calendar_request{CIVSIM_MESSAGE_CALENDAR_REQUEST, 0};
    uint8_t outbound_batch[256];
    int32_t outbound_batch_size = 0;
    require_ok(
        civsim_engine_exchange(
            reinterpret_cast<const uint8_t*>(&calendar_request),
            request_calendar ? static_cast<int32_t>(sizeof(calendar_request)) : 0,
            outbound_batch,
            static_cast<int32_t>(sizeof(outbound_batch)),
            &outbound_batch_size),
        "civsim_engine_exchange");

    if (outbound_batch_size == 0) {
        return std::nullopt;
    }
    civsim_message_header header;
    civsim_calendar_message calendar;
    require(outbound_batch_size == static_cast<int32_t>(sizeof(header) + sizeof(calendar)),
        "expected exactly one calendar message, got an outbound batch of "
            + std::to_string(outbound_batch_size) + " bytes");
    std::memcpy(&header, outbound_batch, sizeof(header));
    require(header.kind == CIVSIM_MESSAGE_CALENDAR && header.payload_size == static_cast<int32_t>(sizeof(calendar)),
        "outbound message is not a calendar message");
    std::memcpy(&calendar, outbound_batch + sizeof(header), sizeof(calendar));
    return calendar.day;
}

int64_t await_calendar_day() {
    Clock::time_point deadline = Clock::now() + REPLY_DEADLINE;
    while (Clock::now() < deadline) {
        if (std::optional<int64_t> day = exchange(false)) {
            return *day;
        }
        std::this_thread::yield();
    }
    fail("no calendar message came back before the deadline");
}

void calendar_advances_at_the_fixed_step_regardless_of_exchange_frequency() {
    constexpr nanoseconds step_length = milliseconds(1);
    constexpr int64_t steps_per_day = 5;
    constexpr nanoseconds day_length = step_length * steps_per_day;
    constexpr milliseconds phase_length{300};
    constexpr int64_t tolerated_days_behind = 20;

    Clock::time_point before_start = Clock::now();
    start_engine(step_length, steps_per_day, nanoseconds(0));
    Clock::time_point after_start = Clock::now();

    auto require_day_matches_elapsed_time = [&](const char* phase) {
        Clock::time_point request_time = Clock::now();
        require(!exchange(true).has_value(), "calendar message came back before it was requested");
        int64_t day = await_calendar_day();
        int64_t latest_possible_day = (Clock::now() - before_start) / day_length;
        int64_t earliest_acceptable_day = (request_time - after_start) / day_length - tolerated_days_behind;
        std::printf("%s: day %lld, acceptable range [%lld, %lld]\n", phase, static_cast<long long>(day),
            static_cast<long long>(earliest_acceptable_day), static_cast<long long>(latest_possible_day));
        require(day >= earliest_acceptable_day && day <= latest_possible_day,
            std::string(phase) + ": day count does not match the elapsed time");
        return day;
    };

    int64_t exchanges_while_hammering = 0;
    Clock::time_point hammering_end = Clock::now() + phase_length;
    while (Clock::now() < hammering_end) {
        exchange(false);
        ++exchanges_while_hammering;
    }
    std::printf("host exchanged %lld times in %lld ms\n", static_cast<long long>(exchanges_while_hammering),
        static_cast<long long>(phase_length.count()));
    int64_t day_after_hammering = require_day_matches_elapsed_time("exchanging constantly");

    std::this_thread::sleep_for(phase_length);
    int64_t day_after_silence = require_day_matches_elapsed_time("not exchanging at all");

    require(day_after_silence > day_after_hammering, "the calendar did not advance while the host was silent");
    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void inbound_message_is_observed_and_answered_in_a_later_exchange() {
    start_engine(milliseconds(1), 1, nanoseconds(0));

    for (int exchange_index = 0; exchange_index < 50; ++exchange_index) {
        require(!exchange(false).has_value(), "the engine sent a calendar message nobody requested");
        std::this_thread::sleep_for(milliseconds(1));
    }

    require(!exchange(true).has_value(), "the reply came back in the same exchange as the request");
    int64_t day = await_calendar_day();
    std::printf("calendar request answered in a later exchange with day %lld\n", static_cast<long long>(day));
    require(day > 0, "the calendar had not advanced when the engine answered");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void slow_step_does_not_block_exchange() {
    constexpr milliseconds step_duration{300};
    constexpr milliseconds longest_acceptable_exchange{50};

    start_engine(milliseconds(1), 1, step_duration);

    Clock::time_point request_time = Clock::now();
    nanoseconds longest_exchange{0};
    int64_t exchanges_before_reply = 0;
    std::optional<int64_t> day = exchange(true);
    while (!day.has_value()) {
        require(Clock::now() - request_time < REPLY_DEADLINE, "no calendar message came back before the deadline");
        Clock::time_point exchange_start = Clock::now();
        day = exchange(false);
        longest_exchange = std::max(longest_exchange, nanoseconds(Clock::now() - exchange_start));
        ++exchanges_before_reply;
    }
    nanoseconds time_to_reply = Clock::now() - request_time;

    std::printf("step takes %lld ms; %lld exchanges before the reply, longest took %lld us, reply after %lld ms\n",
        static_cast<long long>(step_duration.count()),
        static_cast<long long>(exchanges_before_reply),
        static_cast<long long>(std::chrono::duration_cast<std::chrono::microseconds>(longest_exchange).count()),
        static_cast<long long>(std::chrono::duration_cast<milliseconds>(time_to_reply).count()));
    require(time_to_reply >= step_duration - milliseconds(50), "the step was not slow, so the test proved nothing");
    require(longest_exchange < longest_acceptable_exchange, "an exchange was blocked by the slow step");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void stop_joins_the_thread_and_starting_twice_is_an_error() {
    constexpr std::chrono::hours step_length{1};
    constexpr milliseconds longest_acceptable_stop{2000};

    start_engine(step_length, 1, nanoseconds(0));

    civsim_engine_config config{nanoseconds(step_length).count(), 1, 0, CIVSIM_HARNESS_DATA_DIRECTORY};
    require(civsim_engine_start(&config) == CIVSIM_ENGINE_ERROR, "starting twice was not an error");
    std::printf("second start reported: %s\n", civsim_engine_last_error());
    require(std::strstr(civsim_engine_last_error(), "already started") != nullptr,
        "starting twice did not say the engine is already started");

    Clock::time_point stop_start = Clock::now();
    require_ok(civsim_engine_stop(), "civsim_engine_stop");
    nanoseconds stop_duration = Clock::now() - stop_start;
    std::printf("stop joined the thread in %lld us while it waited for a step one hour away\n",
        static_cast<long long>(std::chrono::duration_cast<std::chrono::microseconds>(stop_duration).count()));
    require(stop_duration < longest_acceptable_stop, "stop did not join the thread promptly");

    require(civsim_engine_stop() == CIVSIM_ENGINE_ERROR, "stopping a stopped engine was not an error");

    start_engine(milliseconds(1), 1, nanoseconds(0));
    require(!exchange(true).has_value(), "the reply came back in the same exchange as the request");
    await_calendar_day();
    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void paused_engine_keeps_its_day_and_resumes_without_catching_up() {
    constexpr nanoseconds step_length = milliseconds(1);
    constexpr int64_t steps_per_day = 500;
    constexpr nanoseconds day_length = step_length * steps_per_day;
    constexpr nanoseconds paused_length = day_length * 5;

    start_engine(step_length, steps_per_day, nanoseconds(0));
    require(!exchange(true).has_value(), "the reply came back in the same exchange as the request");
    int64_t day_before_pause = await_calendar_day();

    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    require(!exchange(true).has_value(), "the reply came back in the same exchange as the request");
    std::this_thread::sleep_for(paused_length);
    require(!exchange(false).has_value(), "a paused engine took a step and answered the calendar request");
    require_ok(civsim_engine_resume(), "civsim_engine_resume");

    int64_t day_after_resume = await_calendar_day();
    std::printf("day %lld before the pause, day %lld after resuming from a pause %lld days long\n",
        static_cast<long long>(day_before_pause), static_cast<long long>(day_after_resume),
        static_cast<long long>(paused_length / day_length));
    require(day_after_resume == day_before_pause, "the calendar advanced while the engine was paused");

    std::this_thread::sleep_for(day_length * 3 / 2);
    require(!exchange(true).has_value(), "the reply came back in the same exchange as the request");
    int64_t day_after_running_on = await_calendar_day();
    std::printf("day %lld after running on for one and a half days\n", static_cast<long long>(day_after_running_on));
    require(day_after_running_on == day_before_pause + 1,
        "the engine did not carry on from the day it paused on at the fixed step");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

constexpr int32_t GRAIN_GOODS_ID = 0;
constexpr int32_t WOOD_GOODS_ID = 1;
constexpr int32_t CARAVAN_SETTLERS = 4;
constexpr int32_t CARAVAN_GRAIN = 7;
constexpr int32_t CARAVAN_WOOD = 3;
constexpr nanoseconds FAST_STEP = std::chrono::microseconds(10);
constexpr int64_t STEPS_A_PAUSED_TEST_WAITS = 100000;

bool is_cleared(const civsim_plot_message& plot) {
    return plot.clearing_labour_done == plot.clearing_labour_required;
}

struct CivilizationReport {
    civsim_civilization_message civilization;
    std::vector<civsim_goods_stock_message> goods_stocks;
    std::vector<civsim_citizen_message> citizens;
    std::vector<civsim_plot_message> plots;

    bool is_complete() const {
        return static_cast<int32_t>(goods_stocks.size()) == civilization.goods_stock_count
            && static_cast<int32_t>(citizens.size()) == civilization.citizen_count
            && static_cast<int32_t>(plots.size()) == civilization.plot_count;
    }

    int32_t caravan_holds(int32_t goods_id) const {
        int32_t held = 0;
        for (const civsim_goods_stock_message& goods_stock : goods_stocks) {
            if (goods_stock.held_by == CIVSIM_GOODS_HELD_BY_CARAVAN && goods_stock.goods_id == goods_id) {
                held += goods_stock.amount;
            }
        }
        return held;
    }

    int32_t stockpiles_hold(int32_t goods_id) const {
        int32_t held = 0;
        for (const civsim_goods_stock_message& goods_stock : goods_stocks) {
            if (goods_stock.held_by != CIVSIM_GOODS_HELD_BY_CARAVAN && goods_stock.goods_id == goods_id) {
                held += goods_stock.amount;
            }
        }
        return held;
    }

    int32_t stock_in(int32_t stockpile_id) const {
        int32_t held = 0;
        for (const civsim_goods_stock_message& goods_stock : goods_stocks) {
            if (goods_stock.held_by == stockpile_id) {
                held += goods_stock.amount;
            }
        }
        return held;
    }

    bool caravan_is_gone() const {
        return std::none_of(goods_stocks.begin(), goods_stocks.end(), [](const civsim_goods_stock_message& goods_stock) {
            return goods_stock.held_by == CIVSIM_GOODS_HELD_BY_CARAVAN;
        });
    }

    int32_t carried(int32_t goods_id) const {
        int32_t carried = 0;
        for (const civsim_citizen_message& citizen : citizens) {
            if (citizen.carried_goods_id == goods_id) {
                carried += citizen.carried_amount;
            }
        }
        return carried;
    }

    int32_t wood_delivered_to_plots() const {
        int32_t wood_delivered = 0;
        for (const civsim_plot_message& plot : plots) {
            wood_delivered += plot.wood_delivered;
        }
        return wood_delivered;
    }

    int32_t wood_held_or_carried() const {
        return caravan_holds(WOOD_GOODS_ID) + stockpiles_hold(WOOD_GOODS_ID) + carried(WOOD_GOODS_ID);
    }

    const civsim_plot_message& house() const {
        auto house = std::find_if(plots.begin(), plots.end(),
            [](const civsim_plot_message& plot) { return plot.kind == CIVSIM_PLOT_KIND_HOUSE; });
        require(house != plots.end(), "the Civilization has no house Plot");
        return *house;
    }

    bool any_citizen_is(int32_t task) const {
        return std::any_of(citizens.begin(), citizens.end(),
            [task](const civsim_citizen_message& citizen) { return citizen.task == task; });
    }

    void print_citizens() const {
        for (const civsim_citizen_message& citizen : citizens) {
            std::printf("  Citizen %d at (%.2f, %.2f): job %d, task %d, carrying %d of Goods %d\n", citizen.citizen_id,
                citizen.x, citizen.z, citizen.job, citizen.task, citizen.carried_amount, citizen.carried_goods_id);
        }
    }

    void print_goods_stocks() const {
        for (const civsim_goods_stock_message& goods_stock : goods_stocks) {
            std::printf("  %s %d holds %d of Goods %d\n",
                goods_stock.held_by == CIVSIM_GOODS_HELD_BY_CARAVAN ? "Caravan" : "Stockpile Plot",
                goods_stock.held_by, goods_stock.amount, goods_stock.goods_id);
        }
    }
};

struct Host {
    std::map<std::pair<int32_t, int32_t>, int32_t> fake_land_trees_by_cell;
    std::vector<uint8_t> inbound_batch;
    std::vector<uint8_t> outbound_batch = std::vector<uint8_t>(1 << 20);
    std::deque<CivilizationReport> reports;
    std::vector<civsim_order_refused_message> refusals;
    std::vector<civsim_civilization_watched_message> watched_changes;
    std::vector<civsim_ruler_told_message> ruler_told;
    std::map<int32_t, int32_t> watched_citizen_reports_by_civilization;
    std::optional<int64_t> calendar_day;

    template <typename Payload>
    void send(int32_t kind, const Payload& payload) {
        civsim_message_header header{kind, static_cast<int32_t>(sizeof(Payload))};
        const uint8_t* header_bytes = reinterpret_cast<const uint8_t*>(&header);
        const uint8_t* payload_bytes = reinterpret_cast<const uint8_t*>(&payload);
        inbound_batch.insert(inbound_batch.end(), header_bytes, header_bytes + sizeof(header));
        inbound_batch.insert(inbound_batch.end(), payload_bytes, payload_bytes + sizeof(Payload));
    }

    int32_t fake_land_trees() const {
        int32_t trees = 0;
        for (const auto& [cell, trees_in_cell] : fake_land_trees_by_cell) {
            trees += trees_in_cell;
        }
        return trees;
    }

    void answer_from_fake_land(const civsim_land_request_message& request) {
        constexpr int32_t fake_biome = 1;
        constexpr int32_t fake_ground_height = 64;
        for (int32_t cell_z = request.cell_z; cell_z < request.cell_z + request.cells_deep; ++cell_z) {
            for (int32_t cell_x = request.cell_x; cell_x < request.cell_x + request.cells_wide; ++cell_x) {
                auto cell_with_trees = fake_land_trees_by_cell.find({cell_x, cell_z});
                int32_t trees = cell_with_trees == fake_land_trees_by_cell.end() ? 0 : cell_with_trees->second;
                send(CIVSIM_MESSAGE_LAND_CELL,
                    civsim_land_cell_message{cell_x, cell_z, fake_biome, fake_ground_height, trees, 0});
            }
        }
    }

    template <typename Payload>
    Payload read_payload(int32_t offset, const civsim_message_header& header) {
        require(header.payload_size == static_cast<int32_t>(sizeof(Payload)),
            "outbound message of kind " + std::to_string(header.kind) + " has payload size "
                + std::to_string(header.payload_size));
        Payload payload;
        std::memcpy(&payload, outbound_batch.data() + offset + sizeof(header), sizeof(Payload));
        return payload;
    }

    void exchange() {
        int32_t outbound_batch_size = 0;
        require_ok(
            civsim_engine_exchange(
                inbound_batch.data(),
                static_cast<int32_t>(inbound_batch.size()),
                outbound_batch.data(),
                static_cast<int32_t>(outbound_batch.size()),
                &outbound_batch_size),
            "civsim_engine_exchange");
        inbound_batch.clear();

        int32_t offset = 0;
        while (offset < outbound_batch_size) {
            civsim_message_header header;
            std::memcpy(&header, outbound_batch.data() + offset, sizeof(header));
            switch (header.kind) {
                case CIVSIM_MESSAGE_CALENDAR:
                    calendar_day = read_payload<civsim_calendar_message>(offset, header).day;
                    break;
                case CIVSIM_MESSAGE_LAND_REQUEST:
                    answer_from_fake_land(read_payload<civsim_land_request_message>(offset, header));
                    break;
                case CIVSIM_MESSAGE_CIVILIZATION:
                    reports.push_back({read_payload<civsim_civilization_message>(offset, header), {}, {}, {}});
                    break;
                case CIVSIM_MESSAGE_GOODS_STOCK:
                    reports.back().goods_stocks.push_back(read_payload<civsim_goods_stock_message>(offset, header));
                    break;
                case CIVSIM_MESSAGE_CITIZEN:
                    reports.back().citizens.push_back(read_payload<civsim_citizen_message>(offset, header));
                    break;
                case CIVSIM_MESSAGE_PLOT:
                    reports.back().plots.push_back(read_payload<civsim_plot_message>(offset, header));
                    break;
                case CIVSIM_MESSAGE_ORDER_REFUSED:
                    refusals.push_back(read_payload<civsim_order_refused_message>(offset, header));
                    break;
                case CIVSIM_MESSAGE_CIVILIZATION_WATCHED:
                    watched_changes.push_back(read_payload<civsim_civilization_watched_message>(offset, header));
                    break;
                case CIVSIM_MESSAGE_WATCHED_CITIZEN:
                    ++watched_citizen_reports_by_civilization[
                        read_payload<civsim_citizen_message>(offset, header).civilization_id];
                    break;
                case CIVSIM_MESSAGE_WATCHED_PLOT:
                    read_payload<civsim_plot_message>(offset, header);
                    break;
                case CIVSIM_MESSAGE_HARVESTED_LAND_CELL:
                    read_payload<civsim_harvested_land_cell_message>(offset, header);
                    break;
                case CIVSIM_MESSAGE_RULER_TOLD:
                    ruler_told.push_back(read_payload<civsim_ruler_told_message>(offset, header));
                    break;
                default:
                    fail("the engine sent unknown message kind " + std::to_string(header.kind));
            }
            offset += static_cast<int32_t>(sizeof(header)) + header.payload_size;
        }
    }

    CivilizationReport await_report() {
        Clock::time_point deadline = Clock::now() + REPLY_DEADLINE;
        while (reports.empty() || !reports.front().is_complete()) {
            require(Clock::now() < deadline, "no complete Civilization report came back before the deadline");
            exchange();
            std::this_thread::yield();
        }
        CivilizationReport report = reports.front();
        reports.pop_front();
        return report;
    }

    void take_step_while_paused() {
        exchange();
        require_ok(civsim_engine_step_while_paused(1), "civsim_engine_step_while_paused");
        exchange();
    }

    CivilizationReport take_report_of_last_step() {
        require(!reports.empty() && reports.front().is_complete(),
            "the step did not answer with a complete Civilization report");
        CivilizationReport report = reports.front();
        reports.pop_front();
        return report;
    }

    CivilizationReport observe_after_step_while_paused(int32_t civilization_id) {
        send(CIVSIM_MESSAGE_CIVILIZATION_REQUEST, civsim_civilization_request_message{civilization_id, 0});
        take_step_while_paused();
        return take_report_of_last_step();
    }

    CivilizationReport observe(int32_t civilization_id) {
        send(CIVSIM_MESSAGE_CIVILIZATION_REQUEST, civsim_civilization_request_message{civilization_id, 0});
        return await_report();
    }

    int64_t await_calendar_day() {
        Clock::time_point deadline = Clock::now() + REPLY_DEADLINE;
        calendar_day.reset();
        civsim_message_header calendar_request{CIVSIM_MESSAGE_CALENDAR_REQUEST, 0};
        const uint8_t* request_bytes = reinterpret_cast<const uint8_t*>(&calendar_request);
        inbound_batch.insert(inbound_batch.end(), request_bytes, request_bytes + sizeof(calendar_request));
        while (!calendar_day.has_value()) {
            require(Clock::now() < deadline, "no calendar message came back before the deadline");
            exchange();
            std::this_thread::yield();
        }
        return *calendar_day;
    }

    void send_watchers(const std::vector<civsim_watcher_message>& watchers) {
        send(CIVSIM_MESSAGE_WATCHERS, civsim_watchers_message{static_cast<int32_t>(watchers.size()), 0});
        for (const civsim_watcher_message& watcher : watchers) {
            send(CIVSIM_MESSAGE_WATCHER, watcher);
        }
    }

    CivilizationReport found_civilization_and_answer_its_land_request(
            int32_t x, int32_t z, int32_t ruler = CIVSIM_RULER_PLAYER) {
        send(CIVSIM_MESSAGE_FOUND_CIVILIZATION, civsim_found_civilization_message{x, z, ruler, 0});
        CivilizationReport founded = await_report();
        exchange();
        return founded;
    }

    int32_t found_civilization_while_paused(int32_t x, int32_t z, int32_t ruler = CIVSIM_RULER_PLAYER) {
        send(CIVSIM_MESSAGE_FOUND_CIVILIZATION, civsim_found_civilization_message{x, z, ruler, 0});
        take_step_while_paused();
        return take_report_of_last_step().civilization.civilization_id;
    }
};

void founding_at_a_coordinate_yields_the_settlers_and_goods_of_the_caravan_data_file() {
    constexpr int32_t start_site_x = 100;
    constexpr int32_t start_site_z = -40;

    start_engine(FAST_STEP, 1, nanoseconds(0));
    Host host;
    CivilizationReport founded = host.found_civilization_and_answer_its_land_request(start_site_x, start_site_z);

    std::printf("data files in %s\n", CIVSIM_HARNESS_DATA_DIRECTORY);
    std::printf("Civilization %d founded with its Settlement at (%d, %d): %d Citizens, the Caravan holds %d grain, "
        "%d wood\n", founded.civilization.civilization_id, founded.civilization.settlement_x,
        founded.civilization.settlement_z, founded.civilization.citizen_count, founded.caravan_holds(GRAIN_GOODS_ID),
        founded.caravan_holds(WOOD_GOODS_ID));
    founded.print_citizens();

    require(civsim_engine_civilization_count() == 1, "the engine does not count one Civilization");
    require(founded.civilization.settlement_x == start_site_x && founded.civilization.settlement_z == start_site_z,
        "the Settlement is not at the coordinate the Civilization was founded at");
    require(founded.civilization.citizen_count == CARAVAN_SETTLERS,
        "the Civilization does not have the Settlers of the Caravan data file");
    require(founded.civilization.goods_stock_count == 2, "the Caravan's Goods do not cover the Goods catalogue");
    require(founded.caravan_holds(GRAIN_GOODS_ID) == CARAVAN_GRAIN
            && founded.caravan_holds(WOOD_GOODS_ID) == CARAVAN_WOOD,
        "the Caravan does not hold the Goods of the Caravan data file");
    for (const civsim_citizen_message& citizen : founded.citizens) {
        require(citizen.x == start_site_x && citizen.z == start_site_z && citizen.task == CIVSIM_TASK_IDLE,
            "a Settler did not arrive idle at the Settlement");
    }

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void wood_gatherers_turn_the_trees_of_the_land_into_stored_wood() {
    constexpr int32_t wood_gatherers = 3;

    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    host.fake_land_trees_by_cell = {{{6, -3}, 3}, {{7, -3}, 4}, {{5, -4}, 2}};
    int32_t untouched_trees = host.fake_land_trees();
    int32_t civilization_id = host.found_civilization_while_paused(100, -40);
    host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
        civsim_set_job_citizens_message{civilization_id, CIVSIM_JOB_GATHER_WOOD, wood_gatherers, 0});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT,
        civsim_place_plot_message{civilization_id, 110, -50, CIVSIM_PLOT_KIND_STOCKPILE});

    int32_t last_printed_stored_wood = -1;
    for (int64_t step = 0;; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the wood gatherers did not fell every tree within the steps waited");
        CivilizationReport report = host.observe_after_step_while_paused(civilization_id);
        int32_t felled_trees = untouched_trees - report.civilization.land_trees;
        int32_t gathered_wood = report.wood_held_or_carried() - CARAVAN_WOOD;
        if (report.stockpiles_hold(WOOD_GOODS_ID) != last_printed_stored_wood) {
            last_printed_stored_wood = report.stockpiles_hold(WOOD_GOODS_ID);
            std::printf("wood in the Stockpile %d, with the Caravan %d (it brought %d), carried %d, trees on the Land "
                "%d of %d\n", report.stockpiles_hold(WOOD_GOODS_ID), report.caravan_holds(WOOD_GOODS_ID),
                CARAVAN_WOOD, report.carried(WOOD_GOODS_ID), report.civilization.land_trees, untouched_trees);
            report.print_citizens();
        }
        require(felled_trees == gathered_wood, "felled " + std::to_string(felled_trees)
            + " trees but gathered " + std::to_string(gathered_wood) + " wood");
        if (report.civilization.land_trees == 0 && report.carried(WOOD_GOODS_ID) == 0 && report.caravan_is_gone()) {
            require(report.stockpiles_hold(WOOD_GOODS_ID) == CARAVAN_WOOD + untouched_trees,
                "the stored wood is not the Caravan's wood and the trees the Land lost");
            break;
        }
    }

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void placed_plot_becomes_a_finished_house_and_its_wood_is_consumed() {
    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    host.fake_land_trees_by_cell = {{{6, -3}, 5}, {{7, -3}, 5}, {{6, -2}, 5}};
    int32_t untouched_trees = host.fake_land_trees();
    int32_t civilization_id = host.found_civilization_while_paused(100, -40);
    host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
        civsim_set_job_citizens_message{civilization_id, CIVSIM_JOB_GATHER_WOOD, 2, 0});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT,
        civsim_place_plot_message{civilization_id, 100, -50, CIVSIM_PLOT_KIND_STOCKPILE});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{civilization_id, 110, -34, CIVSIM_PLOT_KIND_HOUSE});

    int32_t last_printed_wood_delivered = -1;
    for (int64_t step = 0;; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the house was not finished within the steps waited");
        CivilizationReport report = host.observe_after_step_while_paused(civilization_id);
        require(report.plots.size() == 2, "the Civilization does not have exactly the Stockpile and the house");
        const civsim_plot_message& plot = report.house();
        bool house_is_finished = plot.labour_done == plot.labour_required;
        if (plot.wood_delivered != last_printed_wood_delivered || house_is_finished) {
            last_printed_wood_delivered = plot.wood_delivered;
            std::printf("house Plot at (%d, %d): wood %d of %d, labour %d of %d, stored wood %d\n", plot.x, plot.z,
                plot.wood_delivered, plot.wood_required, plot.labour_done, plot.labour_required,
                report.stockpiles_hold(WOOD_GOODS_ID));
        }
        require(plot.stall_reason == CIVSIM_STALL_NONE, "the house stalled on Land that has enough trees");
        require(plot.labour_done == 0 || plot.wood_delivered == plot.wood_required,
            "Citizens built before all the wood was at the Plot");
        if (house_is_finished) {
            int32_t felled_trees = untouched_trees - report.civilization.land_trees;
            int32_t wood_left = report.wood_held_or_carried();
            std::printf("house finished: Caravan wood %d + felled trees %d - wood left %d = %d consumed\n",
                CARAVAN_WOOD, felled_trees, wood_left, CARAVAN_WOOD + felled_trees - wood_left);
            require(plot.wood_required > CARAVAN_WOOD, "the house needed no gathered wood, so the test proved less");
            require(CARAVAN_WOOD + felled_trees - wood_left == plot.wood_required,
                "the wood the house required was not consumed");
            break;
        }
    }

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void house_on_land_without_trees_is_never_finished_and_says_why() {
    constexpr int64_t steps_to_keep_waiting = 50000;

    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    int32_t civilization_id = host.found_civilization_while_paused(100, -40);
    host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
        civsim_set_job_citizens_message{civilization_id, CIVSIM_JOB_GATHER_WOOD, 2, 0});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{civilization_id, 110, -34, CIVSIM_PLOT_KIND_HOUSE});

    for (int64_t step = 0; host.observe_after_step_while_paused(civilization_id).house().wood_delivered < CARAVAN_WOOD;
            ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the Caravan's wood did not reach the Plot within the steps waited");
    }
    require_ok(civsim_engine_step_while_paused(steps_to_keep_waiting), "civsim_engine_step_while_paused");

    CivilizationReport report = host.observe_after_step_while_paused(civilization_id);
    const civsim_plot_message& plot = report.house();
    std::printf("%lld steps after the Caravan's wood reached the Plot: wood %d of %d, labour %d of %d, "
        "wood with the Caravan %d, trees on the Land %d, stall reason %d\n",
        static_cast<long long>(steps_to_keep_waiting), plot.wood_delivered, plot.wood_required, plot.labour_done,
        plot.labour_required, report.caravan_holds(WOOD_GOODS_ID), report.civilization.land_trees, plot.stall_reason);
    report.print_citizens();
    require(plot.wood_required * 100 < steps_to_keep_waiting && plot.labour_required * 100 < steps_to_keep_waiting,
        "the wait was too short to call the house never finished");
    require(plot.labour_done < plot.labour_required, "the house was finished without the wood it requires");
    require(plot.wood_delivered == CARAVAN_WOOD, "the Plot holds wood that neither the Caravan nor the Land had");
    require(plot.stall_reason == CIVSIM_STALL_LAND_HAS_TOO_FEW_TREES,
        "the Plot does not say that the Land has too few trees");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void refused_order_is_named_with_its_reason_and_the_engine_carries_out_a_later_order() {
    constexpr int32_t unknown_civilization_id = 7;
    constexpr int32_t unknown_job = 99;
    constexpr int32_t unknown_plot_kind = 99;
    constexpr int32_t wood_gatherers = 2;

    start_engine(FAST_STEP, 1, nanoseconds(0));
    Host host;
    int32_t civilization_id =
        host.found_civilization_and_answer_its_land_request(100, -40).civilization.civilization_id;

    const std::vector<civsim_order_refused_message> expected_refusals{
        {CIVSIM_MESSAGE_SET_JOB_CITIZENS, unknown_civilization_id, CIVSIM_REFUSAL_UNKNOWN_CIVILIZATION, 0},
        {CIVSIM_MESSAGE_SET_JOB_CITIZENS, civilization_id, CIVSIM_REFUSAL_UNKNOWN_JOB, 0},
        {CIVSIM_MESSAGE_SET_JOB_CITIZENS, civilization_id, CIVSIM_REFUSAL_CITIZEN_COUNT_OUT_OF_RANGE, 0},
        {CIVSIM_MESSAGE_PLACE_PLOT, unknown_civilization_id, CIVSIM_REFUSAL_UNKNOWN_CIVILIZATION, 0},
        {CIVSIM_MESSAGE_PLACE_PLOT, civilization_id, CIVSIM_REFUSAL_UNKNOWN_PLOT_KIND, 0},
    };
    host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
        civsim_set_job_citizens_message{unknown_civilization_id, CIVSIM_JOB_GATHER_WOOD, wood_gatherers, 0});
    host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
        civsim_set_job_citizens_message{civilization_id, unknown_job, wood_gatherers, 0});
    host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
        civsim_set_job_citizens_message{civilization_id, CIVSIM_JOB_GATHER_WOOD, CARAVAN_SETTLERS + 1, 0});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT,
        civsim_place_plot_message{unknown_civilization_id, 110, -34, CIVSIM_PLOT_KIND_HOUSE});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{civilization_id, 110, -34, unknown_plot_kind});
    CivilizationReport after_refusals = host.observe(civilization_id);

    require(host.refusals.size() == expected_refusals.size(), "the engine refused "
        + std::to_string(host.refusals.size()) + " orders, expected " + std::to_string(expected_refusals.size()));
    for (size_t refusal_index = 0; refusal_index < expected_refusals.size(); ++refusal_index) {
        const civsim_order_refused_message& refusal = host.refusals[refusal_index];
        const civsim_order_refused_message& expected = expected_refusals[refusal_index];
        std::printf("refused order of kind %d for Civilization %d, reason %d\n", refusal.order_kind,
            refusal.civilization_id, refusal.reason);
        require(refusal.order_kind == expected.order_kind && refusal.civilization_id == expected.civilization_id,
            "refusal " + std::to_string(refusal_index) + " does not name the order that was refused");
        require(refusal.reason == expected.reason,
            "refusal " + std::to_string(refusal_index) + " does not give the reason the order was refused");
    }

    std::printf("after the refusals: %d Plots\n", after_refusals.civilization.plot_count);
    after_refusals.print_citizens();
    require(after_refusals.civilization.plot_count == 0, "a refused order placed a Plot");
    require(after_refusals.civilization.citizen_count == CARAVAN_SETTLERS, "a refused order changed the Citizens");
    for (const civsim_citizen_message& citizen : after_refusals.citizens) {
        require(citizen.job == CIVSIM_JOB_WORKER, "a refused order gave a Citizen a Job");
    }

    int64_t step_after_refusals = host.await_calendar_day();
    int64_t later_step = step_after_refusals;
    Clock::time_point deadline = Clock::now() + REPLY_DEADLINE;
    while (later_step == step_after_refusals) {
        require(Clock::now() < deadline, "the engine stopped advancing after it refused orders");
        later_step = host.await_calendar_day();
    }
    std::printf("the engine advanced from step %lld to step %lld after the refusals\n",
        static_cast<long long>(step_after_refusals), static_cast<long long>(later_step));

    host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
        civsim_set_job_citizens_message{civilization_id, CIVSIM_JOB_GATHER_WOOD, wood_gatherers, 0});
    CivilizationReport after_valid_order = host.observe(civilization_id);
    after_valid_order.print_citizens();
    int32_t citizens_gathering_wood = 0;
    for (const civsim_citizen_message& citizen : after_valid_order.citizens) {
        citizens_gathering_wood += citizen.job == CIVSIM_JOB_GATHER_WOOD ? 1 : 0;
    }
    require(citizens_gathering_wood == wood_gatherers, "the valid order sent after the refusals was not carried out");
    require(host.refusals.size() == expected_refusals.size(), "the engine refused the valid order");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void ai_ruler_finishes_a_house_on_fake_land_with_no_player_orders() {
    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    host.fake_land_trees_by_cell = {{{6, -3}, 5}, {{7, -3}, 5}, {{6, -2}, 5}};
    int32_t civilization_id = host.found_civilization_while_paused(100, -40, CIVSIM_RULER_AI);

    int32_t last_printed_wood_delivered = -1;
    for (int64_t step = 0;; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the AI Ruler's house was not finished within the steps waited");
        CivilizationReport report = host.observe_after_step_while_paused(civilization_id);
        if (report.plots.empty()) {
            continue;
        }
        require(report.plots.size() == 2 && report.plots[0].kind == CIVSIM_PLOT_KIND_STOCKPILE
                && report.plots[1].kind == CIVSIM_PLOT_KIND_HOUSE,
            "the AI Ruler did not mark exactly a Stockpile and then a house");
        const civsim_plot_message& plot = report.house();
        bool house_is_finished = plot.labour_done == plot.labour_required;
        if (plot.wood_delivered != last_printed_wood_delivered || house_is_finished) {
            last_printed_wood_delivered = plot.wood_delivered;
            std::printf("house Plot the AI Ruler marked at (%d, %d): wood %d of %d, labour %d of %d, stored wood %d\n",
                plot.x, plot.z, plot.wood_delivered, plot.wood_required, plot.labour_done, plot.labour_required,
                report.stockpiles_hold(WOOD_GOODS_ID));
        }
        require(plot.stall_reason == CIVSIM_STALL_NONE, "the AI Ruler's house stalled on Land that has enough trees");
        if (house_is_finished) {
            report.print_citizens();
            int32_t wood_gatherers = 0;
            for (const civsim_citizen_message& citizen : report.citizens) {
                wood_gatherers += citizen.job == CIVSIM_JOB_GATHER_WOOD ? 1 : 0;
            }
            require(wood_gatherers > 0, "the AI Ruler set no Citizens to gather wood");
            require(plot.wood_required > CARAVAN_WOOD, "the house needed no gathered wood, so the test proved less");
            break;
        }
    }
    require(host.refusals.empty(), "the engine refused an order of the AI Ruler");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void ai_led_civilization_run_watched_and_unwatched_finishes_the_same_house_with_comparable_wood() {
    constexpr int32_t watched_x = 100;
    constexpr int32_t unwatched_x = watched_x + 625 * CIVSIM_LAND_CELL_SIZE;
    constexpr int32_t settlement_z = -40;
    constexpr int32_t tolerated_wood_difference = 1;

    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    for (int32_t first_cell_x : {6, 631}) {
        host.fake_land_trees_by_cell[{first_cell_x, -3}] = 9;
        host.fake_land_trees_by_cell[{first_cell_x + 1, -3}] = 9;
        host.fake_land_trees_by_cell[{first_cell_x, -2}] = 9;
    }
    host.send(CIVSIM_MESSAGE_FOUND_CIVILIZATION,
        civsim_found_civilization_message{watched_x, settlement_z, CIVSIM_RULER_AI, 0});
    host.send(CIVSIM_MESSAGE_FOUND_CIVILIZATION,
        civsim_found_civilization_message{unwatched_x, settlement_z, CIVSIM_RULER_AI, 0});
    host.send_watchers({{static_cast<double>(watched_x), static_cast<double>(settlement_z)}});
    host.take_step_while_paused();
    int32_t watched_id = host.take_report_of_last_step().civilization.civilization_id;
    int32_t unwatched_id = host.take_report_of_last_step().civilization.civilization_id;

    auto house_is_finished = [](const CivilizationReport& report) {
        return !report.plots.empty() && report.house().labour_done == report.house().labour_required;
    };
    std::optional<int64_t> watched_finished_on_step;
    std::optional<int64_t> unwatched_finished_on_step;
    for (int64_t step = 0;; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the two houses were not both finished within the steps waited");
        host.send(CIVSIM_MESSAGE_CIVILIZATION_REQUEST, civsim_civilization_request_message{watched_id, 0});
        host.send(CIVSIM_MESSAGE_CIVILIZATION_REQUEST, civsim_civilization_request_message{unwatched_id, 0});
        host.take_step_while_paused();
        CivilizationReport watched = host.take_report_of_last_step();
        CivilizationReport unwatched = host.take_report_of_last_step();
        if (house_is_finished(watched) && !watched_finished_on_step.has_value()) {
            watched_finished_on_step = step;
        }
        if (house_is_finished(unwatched) && !unwatched_finished_on_step.has_value()) {
            unwatched_finished_on_step = step;
        }
        if (!watched_finished_on_step.has_value() || !unwatched_finished_on_step.has_value()) {
            continue;
        }
        std::printf("Watched house finished on step %lld, unwatched house on step %lld\n",
            static_cast<long long>(*watched_finished_on_step), static_cast<long long>(*unwatched_finished_on_step));
        std::printf("on step %lld: Watched wood %d (stored %d), %d trees left; unwatched wood %d (stored %d), "
            "%d trees left\n", static_cast<long long>(step), watched.wood_held_or_carried(),
            watched.stockpiles_hold(WOOD_GOODS_ID), watched.civilization.land_trees, unwatched.wood_held_or_carried(),
            unwatched.stockpiles_hold(WOOD_GOODS_ID), unwatched.civilization.land_trees);
        std::printf("Watched Civilization %d:\n", watched_id);
        watched.print_citizens();
        std::printf("unwatched Civilization %d:\n", unwatched_id);
        unwatched.print_citizens();
        require(std::abs(watched.wood_held_or_carried() - unwatched.wood_held_or_carried()) <= tolerated_wood_difference,
            "the Watched and unwatched Civilizations do not hold comparable wood");
        require(watched.civilization.land_trees > 0 && unwatched.civilization.land_trees > 0,
            "a Land ran out of trees, so the wood comparison proved less");
        break;
    }

    std::printf("watched changes: %zu, Watched Citizen reports: %d for the Watched Civilization, %d for the other\n",
        host.watched_changes.size(), host.watched_citizen_reports_by_civilization[watched_id],
        host.watched_citizen_reports_by_civilization[unwatched_id]);
    require(host.watched_changes.size() == 1 && host.watched_changes[0].civilization_id == watched_id
            && host.watched_changes[0].is_watched == 1,
        "exactly the Civilization next to the watcher should have become Watched");
    require(host.watched_citizen_reports_by_civilization[watched_id] > 0
            && host.watched_citizen_reports_by_civilization[unwatched_id] == 0,
        "only the Watched Civilization should have reported its Citizens as Watched");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void house_plot_receives_no_wood_and_no_build_labour_until_it_is_cleared_and_the_house_still_finishes() {
    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    host.fake_land_trees_by_cell = {{{6, -3}, 5}, {{7, -3}, 5}, {{6, -2}, 5}};
    int32_t untouched_trees = host.fake_land_trees();
    int32_t civilization_id = host.found_civilization_while_paused(100, -40);
    host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
        civsim_set_job_citizens_message{civilization_id, CIVSIM_JOB_GATHER_WOOD, 2, 0});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT,
        civsim_place_plot_message{civilization_id, 100, -50, CIVSIM_PLOT_KIND_STOCKPILE});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{civilization_id, 110, -34, CIVSIM_PLOT_KIND_HOUSE});

    bool saw_clearing_under_way = false;
    bool was_cleared = false;
    for (int64_t steps_taken = 0;; ++steps_taken) {
        require(steps_taken < STEPS_A_PAUSED_TEST_WAITS, "the house was not finished within the steps waited");
        CivilizationReport report = host.observe_after_step_while_paused(civilization_id);
        require(report.plots.size() == 2, "the Civilization does not have exactly the Stockpile and the house");
        const civsim_plot_message& plot = report.house();
        if (!is_cleared(plot)) {
            saw_clearing_under_way = saw_clearing_under_way || plot.clearing_labour_done > 0;
            require(plot.wood_delivered == 0 && plot.labour_done == 0,
                "the Plot received wood or build labour before it was Cleared");
            for (const civsim_citizen_message& citizen : report.citizens) {
                require(citizen.task != CIVSIM_TASK_WALKING_TO_FETCH_WOOD
                        && citizen.task != CIVSIM_TASK_CARRYING_WOOD_TO_PLOT
                        && citizen.task != CIVSIM_TASK_WALKING_TO_PLOT && citizen.task != CIVSIM_TASK_BUILDING,
                    "a Citizen fetched wood for or built on the Plot before it was Cleared");
            }
            int32_t felled_trees = untouched_trees - report.civilization.land_trees;
            int32_t grain_held_or_carried = report.caravan_holds(GRAIN_GOODS_ID)
                + report.stockpiles_hold(GRAIN_GOODS_ID) + report.carried(GRAIN_GOODS_ID);
            require(grain_held_or_carried == CARAVAN_GRAIN
                    && report.wood_held_or_carried() == CARAVAN_WOOD + felled_trees,
                "Clearing the Plot spent or gained Goods");
        }
        if (is_cleared(plot) && !was_cleared) {
            was_cleared = true;
            std::printf("Plot at (%d, %d) Cleared after %d labour: wood %d of %d, labour %d of %d\n", plot.x, plot.z,
                plot.clearing_labour_required, plot.wood_delivered, plot.wood_required, plot.labour_done,
                plot.labour_required);
            report.print_citizens();
        }
        if (plot.labour_done == plot.labour_required) {
            std::printf("house finished: wood %d of %d, labour %d of %d\n", plot.wood_delivered, plot.wood_required,
                plot.labour_done, plot.labour_required);
            require(saw_clearing_under_way, "Clearing was never seen under way, so the test proved less");
            break;
        }
    }

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void plot_overlapping_another_is_refused_with_its_reason_and_the_engine_carries_out_a_later_order() {
    start_engine(FAST_STEP, 1, nanoseconds(0));
    Host host;
    int32_t civilization_id =
        host.found_civilization_and_answer_its_land_request(100, -40).civilization.civilization_id;
    host.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{civilization_id, 110, -34, CIVSIM_PLOT_KIND_HOUSE});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{civilization_id, 114, -29, CIVSIM_PLOT_KIND_HOUSE});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT,
        civsim_place_plot_message{civilization_id, 110, -36, CIVSIM_PLOT_KIND_STOCKPILE});
    CivilizationReport after_refusals = host.observe(civilization_id);

    require(host.refusals.size() == 2, "the engine refused " + std::to_string(host.refusals.size())
        + " orders, expected the overlapping house and Stockpile");
    for (const civsim_order_refused_message& refusal : host.refusals) {
        std::printf("refused order of kind %d for Civilization %d, reason %d\n", refusal.order_kind,
            refusal.civilization_id, refusal.reason);
        require(refusal.order_kind == CIVSIM_MESSAGE_PLACE_PLOT && refusal.civilization_id == civilization_id,
            "the refusal does not name the order that was refused");
        require(refusal.reason == CIVSIM_REFUSAL_PLOT_OVERLAPS_PLOT,
            "the refusal does not say the Plot overlaps another");
    }
    require(after_refusals.civilization.plot_count == 1, "an overlapping Plot was marked");

    int64_t step_after_refusal = host.await_calendar_day();
    int64_t later_step = step_after_refusal;
    Clock::time_point deadline = Clock::now() + REPLY_DEADLINE;
    while (later_step == step_after_refusal) {
        require(Clock::now() < deadline, "the engine stopped advancing after it refused an order");
        later_step = host.await_calendar_day();
    }

    host.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{civilization_id, 115, -34, CIVSIM_PLOT_KIND_HOUSE});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{civilization_id, 110, -28, CIVSIM_PLOT_KIND_HOUSE});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT,
        civsim_place_plot_message{civilization_id, 110, -37, CIVSIM_PLOT_KIND_STOCKPILE});
    CivilizationReport after_valid_orders = host.observe(civilization_id);
    for (const civsim_plot_message& plot : after_valid_orders.plots) {
        std::printf("Plot %d of kind %d at (%d, %d)\n", plot.plot_id, plot.kind, plot.x, plot.z);
    }
    require(host.refusals.size() == 2, "the engine refused a Plot that only touches another");
    require(after_valid_orders.civilization.plot_count == 4, "the Plots marked after the refusals were not marked");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void watched_and_unwatched_runs_of_the_same_time_clear_the_same_plots() {
    constexpr int32_t watched_x = 100;
    constexpr int32_t unwatched_x = watched_x + 625 * CIVSIM_LAND_CELL_SIZE;
    constexpr int32_t settlement_z = -40;
    constexpr int32_t tolerated_clearing_labour_difference = 8;
    const std::vector<std::pair<int32_t, int32_t>> plot_offsets_from_settlement{{10, 6}, {16, 6}, {10, 13}};

    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    host.send(CIVSIM_MESSAGE_FOUND_CIVILIZATION,
        civsim_found_civilization_message{watched_x, settlement_z, CIVSIM_RULER_PLAYER, 0});
    host.send(CIVSIM_MESSAGE_FOUND_CIVILIZATION,
        civsim_found_civilization_message{unwatched_x, settlement_z, CIVSIM_RULER_PLAYER, 0});
    host.send_watchers({{static_cast<double>(watched_x), static_cast<double>(settlement_z)}});
    host.take_step_while_paused();
    int32_t watched_id = host.take_report_of_last_step().civilization.civilization_id;
    int32_t unwatched_id = host.take_report_of_last_step().civilization.civilization_id;
    for (auto [civilization_id, settlement_x] :
            {std::pair{watched_id, watched_x}, std::pair{unwatched_id, unwatched_x}}) {
        for (auto [offset_x, offset_z] : plot_offsets_from_settlement) {
            host.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{
                civilization_id, settlement_x + offset_x, settlement_z + offset_z, CIVSIM_PLOT_KIND_HOUSE});
        }
    }

    auto cleared_plots_of = [](const CivilizationReport& report) {
        int32_t cleared_plots = 0;
        for (const civsim_plot_message& plot : report.plots) {
            cleared_plots += plot.clearing_labour_done == plot.clearing_labour_required ? 1 : 0;
        }
        return cleared_plots;
    };
    int32_t plot_count = static_cast<int32_t>(plot_offsets_from_settlement.size());
    bool saw_some_but_not_all_cleared = false;
    for (int64_t step = 0;; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS,
            "the two Civilizations did not Clear every Plot within the steps waited");
        host.send(CIVSIM_MESSAGE_CIVILIZATION_REQUEST, civsim_civilization_request_message{watched_id, 0});
        host.send(CIVSIM_MESSAGE_CIVILIZATION_REQUEST, civsim_civilization_request_message{unwatched_id, 0});
        host.take_step_while_paused();
        CivilizationReport watched = host.take_report_of_last_step();
        CivilizationReport unwatched = host.take_report_of_last_step();
        require(static_cast<int32_t>(watched.plots.size()) == plot_count
                && static_cast<int32_t>(unwatched.plots.size()) == plot_count,
            "a Civilization does not have every marked Plot");
        for (int32_t plot_id = 0; plot_id < plot_count; ++plot_id) {
            int32_t watched_labour = watched.plots[plot_id].clearing_labour_done;
            int32_t unwatched_labour = unwatched.plots[plot_id].clearing_labour_done;
            require(std::abs(watched_labour - unwatched_labour) <= tolerated_clearing_labour_difference,
                "on step " + std::to_string(step) + " Plot " + std::to_string(plot_id) + " has "
                    + std::to_string(watched_labour) + " Clearing labour Watched but "
                    + std::to_string(unwatched_labour) + " unwatched");
        }
        int32_t watched_cleared_plots = cleared_plots_of(watched);
        int32_t unwatched_cleared_plots = cleared_plots_of(unwatched);
        if (watched_cleared_plots > 0 && watched_cleared_plots < plot_count) {
            saw_some_but_not_all_cleared = true;
        }
        if (watched_cleared_plots == plot_count && unwatched_cleared_plots == plot_count) {
            std::printf("both Civilizations Cleared all %d Plots by step %lld\n", plot_count,
                static_cast<long long>(step));
            require(saw_some_but_not_all_cleared,
                "no step was seen with only some Plots Cleared, so the test proved less");
            break;
        }
    }
    require(host.watched_changes.size() == 1 && host.watched_changes[0].civilization_id == watched_id,
        "exactly the Civilization next to the watcher should have become Watched");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}


void saved_civilization_carries_on_in_a_restarted_engine_and_still_finishes_its_house() {
    constexpr int32_t settlement_x = 100;
    constexpr int32_t settlement_z = -40;
    constexpr int32_t late_settlement_x = settlement_x + 625 * CIVSIM_LAND_CELL_SIZE;
    constexpr int32_t late_settlement_trees = 4;
    constexpr int32_t steps_compared_after_loading = 60;
    constexpr nanoseconds step_that_never_elapses = std::chrono::hours(1);
    const std::map<std::pair<int32_t, int32_t>, int32_t> fake_land_trees_by_cell{
        {{6, -3}, 5}, {{7, -3}, 5}, {{6, -2}, 5}, {{631, -3}, late_settlement_trees}};
    const std::string save_file = std::string(CIVSIM_HARNESS_SAVE_DIRECTORY) + "/saved_civilization.save";
    std::filesystem::remove(std::filesystem::path(save_file));

    auto request_calendar = [](Host& host) {
        civsim_message_header calendar_request{CIVSIM_MESSAGE_CALENDAR_REQUEST, 0};
        const uint8_t* request_bytes = reinterpret_cast<const uint8_t*>(&calendar_request);
        host.inbound_batch.insert(host.inbound_batch.end(), request_bytes, request_bytes + sizeof(calendar_request));
    };
    auto same_messages = [](const auto& first_messages, const auto& second_messages) {
        return first_messages.size() == second_messages.size()
            && std::memcmp(first_messages.data(), second_messages.data(),
                   first_messages.size() * sizeof(first_messages[0])) == 0;
    };
    auto is_walking = [](const civsim_citizen_message& citizen) {
        return citizen.task == CIVSIM_TASK_WALKING_TO_TREES || citizen.task == CIVSIM_TASK_CARRYING_WOOD_TO_STOCKPILE
            || citizen.task == CIVSIM_TASK_WALKING_TO_FETCH_WOOD || citizen.task == CIVSIM_TASK_CARRYING_WOOD_TO_PLOT
            || citizen.task == CIVSIM_TASK_WALKING_TO_PLOT || citizen.task == CIVSIM_TASK_WALKING_TO_CLEAR_PLOT
            || citizen.task == CIVSIM_TASK_WALKING_TO_CARAVAN || citizen.task == CIVSIM_TASK_HAULING_TO_STOCKPILE;
    };
    auto is_felling = [](const civsim_citizen_message& citizen) { return citizen.task == CIVSIM_TASK_FELLING_TREE; };
    auto is_carrying = [](const civsim_citizen_message& citizen) { return citizen.carried_amount > 0; };

    start_engine(step_that_never_elapses, 1, nanoseconds(0), save_file.c_str());
    require(civsim_engine_civilization_count() == 0, "an engine started on a save file that does not exist is not empty");
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host before_saving;
    before_saving.fake_land_trees_by_cell = fake_land_trees_by_cell;
    int32_t untouched_trees = before_saving.fake_land_trees() - late_settlement_trees;
    int32_t civilization_id = before_saving.found_civilization_while_paused(settlement_x, settlement_z);
    before_saving.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
        civsim_set_job_citizens_message{civilization_id, CIVSIM_JOB_GATHER_WOOD, 2, 0});
    before_saving.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{
        civilization_id, settlement_x + 4, settlement_z - 6, CIVSIM_PLOT_KIND_STOCKPILE});
    before_saving.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{
        civilization_id, settlement_x + 10, settlement_z + 6, CIVSIM_PLOT_KIND_HOUSE});

    auto is_partway = [&](const CivilizationReport& report) {
        return report.civilization.land_trees < untouched_trees && report.plots.size() == 2
            && report.house().clearing_labour_done > 0 && report.house().labour_done == 0
            && !report.caravan_is_gone() && report.stockpiles_hold(GRAIN_GOODS_ID) > 0
            && std::any_of(report.citizens.begin(), report.citizens.end(), is_carrying)
            && std::any_of(report.citizens.begin(), report.citizens.end(), is_walking)
            && std::any_of(report.citizens.begin(), report.citizens.end(), is_felling);
    };
    for (int64_t step = 0; !is_partway(before_saving.observe_after_step_while_paused(civilization_id)); ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the Civilization never got partway to its house");
    }
    int32_t late_civilization_id = before_saving.found_civilization_while_paused(late_settlement_x, settlement_z);
    require_ok(civsim_engine_save(), "civsim_engine_save");

    std::vector<CivilizationReport> reports_after_saving;
    request_calendar(before_saving);
    for (int32_t step = 0; step < steps_compared_after_loading; ++step) {
        reports_after_saving.push_back(before_saving.observe_after_step_while_paused(civilization_id));
    }
    require(is_partway(reports_after_saving[0]), "the saved Civilization was not partway, so the test proved less");
    reports_after_saving[0].print_goods_stocks();
    reports_after_saving[0].print_citizens();
    int64_t day_after_saving = before_saving.calendar_day.value();
    require_ok(civsim_engine_stop(), "civsim_engine_stop");

    start_engine(step_that_never_elapses, 1, nanoseconds(0), save_file.c_str());
    require(civsim_engine_civilization_count() == 2, "the restarted engine did not load both saved Civilizations");
    require_ok(civsim_engine_save(), "civsim_engine_save");
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host after_loading;
    after_loading.fake_land_trees_by_cell = fake_land_trees_by_cell;
    request_calendar(after_loading);
    for (int32_t step = 0; step < steps_compared_after_loading; ++step) {
        CivilizationReport loaded = after_loading.observe_after_step_while_paused(civilization_id);
        const CivilizationReport& saved = reports_after_saving[static_cast<size_t>(step)];
        if (std::memcmp(&loaded.civilization, &saved.civilization, sizeof(saved.civilization)) != 0
                || !same_messages(loaded.goods_stocks, saved.goods_stocks)
                || !same_messages(loaded.citizens, saved.citizens) || !same_messages(loaded.plots, saved.plots)) {
            std::printf("before saving:\n");
            saved.print_goods_stocks();
            saved.print_citizens();
            std::printf("after loading:\n");
            loaded.print_goods_stocks();
            loaded.print_citizens();
            fail("on step " + std::to_string(step) + " after loading the Civilization differs from the saved run");
        }
    }
    require(after_loading.calendar_day == day_after_saving, "the calendar did not carry on from the saved day");
    std::printf("the restarted engine matched the saved run for %d steps from day %lld\n",
        steps_compared_after_loading, static_cast<long long>(day_after_saving));
    require(after_loading.observe_after_step_while_paused(late_civilization_id).civilization.land_trees
            == late_settlement_trees,
        "the Civilization saved before its Land was answered did not ask for its Land again");

    for (int64_t step = 0;; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the house was not finished after loading within the steps waited");
        const civsim_plot_message plot = after_loading.observe_after_step_while_paused(civilization_id).house();
        if (plot.labour_done == plot.labour_required) {
            std::printf("house finished after loading: wood %d of %d, labour %d of %d\n", plot.wood_delivered,
                plot.wood_required, plot.labour_done, plot.labour_required);
            break;
        }
    }

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void wood_gatherers_never_set_out_without_a_stockpile_and_the_ruler_is_told_there_is_nowhere_to_store() {
    constexpr int64_t steps_watched = 2000;

    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    host.fake_land_trees_by_cell = {{{6, -3}, 5}, {{7, -3}, 5}};
    int32_t untouched_trees = host.fake_land_trees();
    int32_t civilization_id = host.found_civilization_while_paused(100, -40);
    host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
        civsim_set_job_citizens_message{civilization_id, CIVSIM_JOB_GATHER_WOOD, CARAVAN_SETTLERS, 0});

    for (int64_t step = 0; step < steps_watched; ++step) {
        CivilizationReport report = host.observe_after_step_while_paused(civilization_id);
        require(report.civilization.land_trees == untouched_trees, "a tree was felled with no Stockpile to store in");
        for (const civsim_citizen_message& citizen : report.citizens) {
            require(citizen.job == CIVSIM_JOB_GATHER_WOOD && citizen.task == CIVSIM_TASK_IDLE
                    && citizen.carried_amount == 0,
                "a wood gatherer set out with no Stockpile marked");
        }
    }

    std::printf("after %lld steps with no Stockpile no tree was felled and the Ruler was told %zu times\n",
        static_cast<long long>(steps_watched), host.ruler_told.size());
    require(host.ruler_told.size() == 1, "the Ruler was told " + std::to_string(host.ruler_told.size())
        + " times, expected once");
    require(host.ruler_told[0].civilization_id == civilization_id
            && host.ruler_told[0].reason == CIVSIM_TOLD_NOWHERE_TO_STORE,
        "the Ruler was not told that there is nowhere to store");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void caravan_goods_end_up_in_the_first_cleared_stockpile_and_the_caravan_is_gone() {
    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    int32_t civilization_id = host.found_civilization_while_paused(100, -40);
    host.send(CIVSIM_MESSAGE_PLACE_PLOT,
        civsim_place_plot_message{civilization_id, 110, -50, CIVSIM_PLOT_KIND_STOCKPILE});

    bool saw_hauling = false;
    for (int64_t step = 0;; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the Caravan was not emptied within the steps waited");
        CivilizationReport report = host.observe_after_step_while_paused(civilization_id);
        for (auto [goods_id, caravan_amount] :
                {std::pair{GRAIN_GOODS_ID, CARAVAN_GRAIN}, std::pair{WOOD_GOODS_ID, CARAVAN_WOOD}}) {
            require(report.caravan_holds(goods_id) + report.stockpiles_hold(goods_id) + report.carried(goods_id)
                    == caravan_amount,
                "on step " + std::to_string(step) + " Goods " + std::to_string(goods_id)
                    + " were lost or made while hauling the Caravan");
        }
        if (!is_cleared(report.plots.at(0))) {
            require(report.caravan_holds(GRAIN_GOODS_ID) == CARAVAN_GRAIN
                    && report.caravan_holds(WOOD_GOODS_ID) == CARAVAN_WOOD,
                "the Caravan's Goods left it before the Stockpile was Cleared");
        }
        saw_hauling = saw_hauling || report.any_citizen_is(CIVSIM_TASK_HAULING_TO_STOCKPILE);
        if (report.caravan_is_gone() && report.carried(GRAIN_GOODS_ID) + report.carried(WOOD_GOODS_ID) == 0) {
            std::printf("the Caravan is gone after step %lld:\n", static_cast<long long>(step));
            report.print_goods_stocks();
            require(saw_hauling, "no Citizen was seen hauling, so the test proved less");
            require(report.civilization.goods_stock_count == 2, "the report gives Goods held by the gone Caravan");
            require(report.stock_in(0) == CARAVAN_GRAIN + CARAVAN_WOOD
                    && report.stockpiles_hold(GRAIN_GOODS_ID) == CARAVAN_GRAIN
                    && report.stockpiles_hold(WOOD_GOODS_ID) == CARAVAN_WOOD,
                "the Stockpile does not hold the Caravan's Goods");
            break;
        }
    }

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void full_stockpile_stops_gathering_and_a_second_resumes_it_with_citizens_using_the_nearer_one_with_room() {
    constexpr int32_t wood_gatherers = 2;
    constexpr int64_t steps_watched_while_full = 2000;
    constexpr int32_t first_stockpile_id = 0;
    constexpr int32_t farther_stockpile_id = 1;
    constexpr int32_t nearer_stockpile_id = 2;

    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    host.fake_land_trees_by_cell = {{{9, -3}, 60}};
    int32_t civilization_id = host.found_civilization_while_paused(100, -40);
    host.send(CIVSIM_MESSAGE_PLACE_PLOT,
        civsim_place_plot_message{civilization_id, 70, -40, CIVSIM_PLOT_KIND_STOCKPILE});

    bool gatherers_were_set = false;
    CivilizationReport report;
    for (int64_t step = 0;; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the first Stockpile was not filled within the steps waited");
        report = host.observe_after_step_while_paused(civilization_id);
        const civsim_plot_message& first_stockpile = report.plots.at(first_stockpile_id);
        if (is_cleared(first_stockpile) && !gatherers_were_set) {
            host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
                civsim_set_job_citizens_message{civilization_id, CIVSIM_JOB_GATHER_WOOD, wood_gatherers, 0});
            gatherers_were_set = true;
        }
        if (report.stock_in(first_stockpile_id) == first_stockpile.stock_capacity) {
            break;
        }
    }
    int32_t trees_when_full = report.civilization.land_trees;
    std::printf("the first Stockpile is full with %d trees left:\n", trees_when_full);
    report.print_goods_stocks();
    for (int64_t step = 0; step < steps_watched_while_full; ++step) {
        report = host.observe_after_step_while_paused(civilization_id);
        require(report.civilization.land_trees == trees_when_full && report.carried(WOOD_GOODS_ID) == 0,
            "wood was gathered while the only Stockpile was full");
    }
    require(host.ruler_told.size() == 1 && host.ruler_told[0].reason == CIVSIM_TOLD_NOWHERE_TO_STORE,
        "the Ruler was not told once that there is nowhere to store");

    host.send(CIVSIM_MESSAGE_PLACE_PLOT,
        civsim_place_plot_message{civilization_id, 110, -60, CIVSIM_PLOT_KIND_STOCKPILE});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT,
        civsim_place_plot_message{civilization_id, 145, -30, CIVSIM_PLOT_KIND_STOCKPILE});
    std::optional<int32_t> farther_stock_when_nearer_was_cleared;
    for (int64_t step = 0;; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the nearer Stockpile was not filled within the steps waited");
        report = host.observe_after_step_while_paused(civilization_id);
        if (!farther_stock_when_nearer_was_cleared.has_value() && is_cleared(report.plots.at(nearer_stockpile_id))) {
            farther_stock_when_nearer_was_cleared = report.stock_in(farther_stockpile_id);
        }
        if (farther_stock_when_nearer_was_cleared.has_value()) {
            require(report.stock_in(farther_stockpile_id) <= *farther_stock_when_nearer_was_cleared + wood_gatherers,
                "wood set out for the farther Stockpile after the nearer one with room was Cleared");
        }
        if (report.stock_in(nearer_stockpile_id) == report.plots.at(nearer_stockpile_id).stock_capacity) {
            break;
        }
    }
    std::printf("the nearer Stockpile is full with %d trees left:\n", report.civilization.land_trees);
    report.print_goods_stocks();
    require(report.civilization.land_trees < trees_when_full, "gathering did not resume");
    require(report.stock_in(farther_stockpile_id) < report.plots.at(farther_stockpile_id).stock_capacity,
        "the farther Stockpile had no room left, so the test proved less");

    int32_t farther_stock_when_nearer_was_full = report.stock_in(farther_stockpile_id);
    for (int64_t step = 0; report.stock_in(farther_stockpile_id) == farther_stock_when_nearer_was_full; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS,
            "no wood went to the farther Stockpile with room once the nearer one was full");
        report = host.observe_after_step_while_paused(civilization_id);
    }
    std::printf("once the nearer Stockpile was full, wood went to the farther one with room:\n");
    report.print_goods_stocks();

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void house_is_built_from_caravan_wood_before_any_stockpile_exists_and_from_stockpile_wood_afterwards() {
    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    host.fake_land_trees_by_cell = {{{6, -3}, 5}, {{7, -3}, 5}};
    int32_t untouched_trees = host.fake_land_trees();
    int32_t civilization_id = host.found_civilization_while_paused(100, -40);
    host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
        civsim_set_job_citizens_message{civilization_id, CIVSIM_JOB_GATHER_WOOD, 2, 0});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{civilization_id, 110, -34, CIVSIM_PLOT_KIND_HOUSE});

    for (int64_t step = 0;; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the Caravan's wood did not reach the Plot within the steps waited");
        CivilizationReport report = host.observe_after_step_while_paused(civilization_id);
        require(report.civilization.land_trees == untouched_trees, "a tree was felled before any Stockpile existed");
        require(report.caravan_holds(WOOD_GOODS_ID) + report.carried(WOOD_GOODS_ID) + report.house().wood_delivered
                == CARAVAN_WOOD,
            "the house Plot received wood that did not come from the Caravan");
        if (report.house().wood_delivered == CARAVAN_WOOD) {
            std::printf("the Caravan's %d wood reached the house Plot with no Stockpile marked\n", CARAVAN_WOOD);
            break;
        }
    }

    host.send(CIVSIM_MESSAGE_PLACE_PLOT,
        civsim_place_plot_message{civilization_id, 100, -50, CIVSIM_PLOT_KIND_STOCKPILE});
    bool saw_wood_in_the_stockpile = false;
    for (int64_t step = 0;; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the house was not finished within the steps waited");
        CivilizationReport report = host.observe_after_step_while_paused(civilization_id);
        const civsim_plot_message& house = report.house();
        int32_t felled_trees = untouched_trees - report.civilization.land_trees;
        require(report.caravan_holds(WOOD_GOODS_ID) == 0, "the Caravan holds wood it did not bring");
        require(report.stockpiles_hold(WOOD_GOODS_ID) + report.carried(WOOD_GOODS_ID) + house.wood_delivered
                == CARAVAN_WOOD + felled_trees,
            "the house Plot received wood that did not come from the Stockpile");
        saw_wood_in_the_stockpile = saw_wood_in_the_stockpile || report.stockpiles_hold(WOOD_GOODS_ID) > 0;
        if (house.labour_done == house.labour_required) {
            std::printf("house finished: wood %d of %d, %d of it from the Caravan\n", house.wood_delivered,
                house.wood_required, CARAVAN_WOOD);
            require(saw_wood_in_the_stockpile, "no wood was ever seen in the Stockpile, so the test proved less");
            require(house.wood_delivered == house.wood_required, "the house was finished without all its wood");
            break;
        }
    }

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void goods_are_conserved_across_the_caravan_stockpiles_plots_and_citizens_hands_on_every_step() {
    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    host.fake_land_trees_by_cell = {{{6, -3}, 5}, {{7, -3}, 5}, {{6, -2}, 5}};
    int32_t untouched_trees = host.fake_land_trees();
    int32_t civilization_id = host.found_civilization_while_paused(100, -40);
    host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
        civsim_set_job_citizens_message{civilization_id, CIVSIM_JOB_GATHER_WOOD, 2, 0});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT,
        civsim_place_plot_message{civilization_id, 100, -50, CIVSIM_PLOT_KIND_STOCKPILE});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{civilization_id, 110, -34, CIVSIM_PLOT_KIND_HOUSE});

    bool saw_hauling = false;
    for (int64_t step = 0;; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the house was not finished within the steps waited");
        CivilizationReport report = host.observe_after_step_while_paused(civilization_id);
        int32_t felled_trees = untouched_trees - report.civilization.land_trees;
        int32_t grain_everywhere = report.caravan_holds(GRAIN_GOODS_ID) + report.stockpiles_hold(GRAIN_GOODS_ID)
            + report.carried(GRAIN_GOODS_ID);
        int32_t wood_everywhere = report.wood_held_or_carried() + report.wood_delivered_to_plots();
        require(grain_everywhere == CARAVAN_GRAIN, "on step " + std::to_string(step) + " there is "
            + std::to_string(grain_everywhere) + " grain, but the Caravan brought " + std::to_string(CARAVAN_GRAIN));
        require(wood_everywhere == CARAVAN_WOOD + felled_trees, "on step " + std::to_string(step) + " there is "
            + std::to_string(wood_everywhere) + " wood, but the Caravan brought " + std::to_string(CARAVAN_WOOD)
            + " and " + std::to_string(felled_trees) + " trees were felled");
        saw_hauling = saw_hauling || report.any_citizen_is(CIVSIM_TASK_HAULING_TO_STOCKPILE);
        const civsim_plot_message& house = report.house();
        if (house.labour_done == house.labour_required && report.caravan_is_gone()) {
            std::printf("on step %lld the house is finished and the Caravan gone: %d trees felled, %d wood at Plots\n",
                static_cast<long long>(step), felled_trees, report.wood_delivered_to_plots());
            report.print_goods_stocks();
            require(saw_hauling, "no Citizen was seen hauling, so the test proved less");
            require(felled_trees > 0, "no tree was felled, so the test proved less");
            break;
        }
    }

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

const civsim_plot_message& first_plot_of_kind(const CivilizationReport& report, int32_t kind) {
    auto plot = std::find_if(report.plots.begin(), report.plots.end(),
        [kind](const civsim_plot_message& plot) { return plot.kind == kind; });
    require(plot != report.plots.end(), "the Civilization has no Plot of kind " + std::to_string(kind));
    return *plot;
}

int32_t citizens_with_job(const CivilizationReport& report, int32_t job) {
    return static_cast<int32_t>(std::count_if(report.citizens.begin(), report.citizens.end(),
        [job](const civsim_citizen_message& citizen) { return citizen.job == job; }));
}

int32_t found_civilization_with_a_cleared_stockpile_and_farm(Host& host, int32_t settlement_x, int32_t settlement_z) {
    int32_t civilization_id = host.found_civilization_while_paused(settlement_x, settlement_z);
    host.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{
        civilization_id, settlement_x + 10, settlement_z - 10, CIVSIM_PLOT_KIND_STOCKPILE});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{
        civilization_id, settlement_x + 10, settlement_z + 10, CIVSIM_PLOT_KIND_STOCKPILE});
    host.send(CIVSIM_MESSAGE_PLACE_PLOT, civsim_place_plot_message{
        civilization_id, settlement_x - 10, settlement_z, CIVSIM_PLOT_KIND_FARM});
    for (int64_t step = 0;; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the Plots were not Cleared and the Caravan hauled in time");
        CivilizationReport report = host.observe_after_step_while_paused(civilization_id);
        bool plots_are_cleared = std::all_of(report.plots.begin(), report.plots.end(),
            [](const civsim_plot_message& plot) { return is_cleared(plot); });
        if (plots_are_cleared && report.caravan_is_gone() && report.carried(GRAIN_GOODS_ID) == 0
                && report.carried(WOOD_GOODS_ID) == 0) {
            return civilization_id;
        }
    }
}

void farmer_on_a_cleared_farm_stores_grain_cycle_after_cycle() {
    constexpr int32_t cycles_awaited = 3;

    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    int32_t civilization_id = found_civilization_with_a_cleared_stockpile_and_farm(host, 100, -40);
    host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
        civsim_set_job_citizens_message{civilization_id, CIVSIM_JOB_FARM, 1, 0});

    int32_t cycles = 0;
    int32_t last_grain_harvested = 0;
    int32_t grain_per_harvest = 0;
    for (int64_t step = 0; cycles < cycles_awaited; ++step) {
        require(step < STEPS_A_PAUSED_TEST_WAITS, "the Farm did not finish its cycles within the steps waited");
        CivilizationReport report = host.observe_after_step_while_paused(civilization_id);
        const civsim_plot_message& farm = first_plot_of_kind(report, CIVSIM_PLOT_KIND_FARM);
        grain_per_harvest = farm.grain_per_harvest;
        if (farm.grain_harvested < last_grain_harvested) {
            require(last_grain_harvested == farm.grain_per_harvest - 1 && farm.grain_harvested == 0
                    && farm.sowing_labour_done == 0 && farm.growing_steps_done == 0,
                "the Farm's harvest went backwards without starting a new cycle");
            ++cycles;
            std::printf("cycle %d finished on step %lld:\n", cycles, static_cast<long long>(step));
            report.print_goods_stocks();
        }
        last_grain_harvested = farm.grain_harvested;
        int32_t grain_everywhere = report.stockpiles_hold(GRAIN_GOODS_ID) + report.carried(GRAIN_GOODS_ID);
        require(grain_everywhere == CARAVAN_GRAIN + cycles * farm.grain_per_harvest + farm.grain_harvested,
            "on step " + std::to_string(step) + " there is " + std::to_string(grain_everywhere)
                + " grain after " + std::to_string(cycles) + " cycles and " + std::to_string(farm.grain_harvested)
                + " grain harvested this cycle");
        require(farm.growing_steps_done == 0 || farm.sowing_labour_done == farm.sowing_labour_required,
            "the Farm grew before it was sown");
    }
    CivilizationReport report = host.observe_after_step_while_paused(civilization_id);
    require(report.stockpiles_hold(GRAIN_GOODS_ID) + report.carried(GRAIN_GOODS_ID)
            == CARAVAN_GRAIN + cycles_awaited * grain_per_harvest,
        "the Stockpiles did not gain the grain of every cycle");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void unsown_farm_produces_nothing_and_a_farm_with_no_farmers_stays_as_it_is() {
    constexpr int64_t steps_watched = 3000;

    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    int32_t civilization_id = found_civilization_with_a_cleared_stockpile_and_farm(host, 100, -40);

    CivilizationReport before = host.observe_after_step_while_paused(civilization_id);
    const civsim_plot_message farm_before = first_plot_of_kind(before, CIVSIM_PLOT_KIND_FARM);
    for (int64_t step = 0; step < steps_watched; ++step) {
        CivilizationReport report = host.observe_after_step_while_paused(civilization_id);
        const civsim_plot_message& farm = first_plot_of_kind(report, CIVSIM_PLOT_KIND_FARM);
        require(std::memcmp(&farm, &farm_before, sizeof(farm)) == 0, "a Farm with no farmers changed");
        require(farm.sowing_labour_done == 0 && farm.growing_steps_done == 0,
            "an unsown Farm was sown or grew with no farmers");
        require(report.stockpiles_hold(GRAIN_GOODS_ID) == CARAVAN_GRAIN, "an unsown Farm produced grain");
    }
    std::printf("after %lld steps with no farmers the Farm is unsown and the Stockpiles hold the Caravan's %d grain\n",
        static_cast<long long>(steps_watched), CARAVAN_GRAIN);

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void watched_and_unwatched_farms_of_the_same_time_end_with_comparable_grain() {
    constexpr int32_t watched_x = 100;
    constexpr int32_t unwatched_x = watched_x + 625 * CIVSIM_LAND_CELL_SIZE;
    constexpr int32_t settlement_z = -40;
    constexpr int32_t farmers = 2;
    constexpr int64_t steps_farmed = 6000;
    constexpr int32_t tolerated_grain_difference = 2;

    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    host.send_watchers({{static_cast<double>(watched_x), static_cast<double>(settlement_z)}});
    int32_t watched_id = found_civilization_with_a_cleared_stockpile_and_farm(host, watched_x, settlement_z);
    int32_t unwatched_id = found_civilization_with_a_cleared_stockpile_and_farm(host, unwatched_x, settlement_z);
    require(host.watched_changes.size() == 1 && host.watched_changes[0].civilization_id == watched_id,
        "exactly the Civilization next to the watcher should have become Watched");
    for (int32_t civilization_id : {watched_id, unwatched_id}) {
        host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
            civsim_set_job_citizens_message{civilization_id, CIVSIM_JOB_FARM, farmers, 0});
    }

    auto grain_of = [](const CivilizationReport& report) {
        return report.stockpiles_hold(GRAIN_GOODS_ID) + report.carried(GRAIN_GOODS_ID);
    };
    CivilizationReport watched;
    CivilizationReport unwatched;
    for (int64_t step = 0; step < steps_farmed; ++step) {
        host.send_watchers({{static_cast<double>(watched_x), static_cast<double>(settlement_z)}});
        host.send(CIVSIM_MESSAGE_CIVILIZATION_REQUEST, civsim_civilization_request_message{watched_id, 0});
        host.send(CIVSIM_MESSAGE_CIVILIZATION_REQUEST, civsim_civilization_request_message{unwatched_id, 0});
        host.take_step_while_paused();
        watched = host.take_report_of_last_step();
        unwatched = host.take_report_of_last_step();
        require(watched.civilization.is_watched == 1 && unwatched.civilization.is_watched == 0,
            "the Civilizations did not stay Watched and unwatched");
        require(std::abs(grain_of(watched) - grain_of(unwatched)) <= tolerated_grain_difference,
            "on step " + std::to_string(step) + " there is " + std::to_string(grain_of(watched))
                + " grain Watched but " + std::to_string(grain_of(unwatched)) + " unwatched");
    }
    std::printf("after %lld steps of farming: %d grain Watched, %d unwatched, the Caravan brought %d\n",
        static_cast<long long>(steps_farmed), grain_of(watched), grain_of(unwatched), CARAVAN_GRAIN);
    require(grain_of(watched) > CARAVAN_GRAIN && grain_of(unwatched) > CARAVAN_GRAIN,
        "no grain was farmed, so the test proved less");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void wood_gatherers_and_farmers_are_set_independently_and_refused_beyond_the_citizens() {
    constexpr int32_t wood_gatherers = 1;
    constexpr int32_t farmers = 2;

    start_engine(FAST_STEP, 1, nanoseconds(0));
    require_ok(civsim_engine_pause(), "civsim_engine_pause");
    Host host;
    int32_t civilization_id = host.found_civilization_while_paused(100, -40);
    auto set = [&](int32_t job, int32_t citizen_count) {
        host.send(CIVSIM_MESSAGE_SET_JOB_CITIZENS,
            civsim_set_job_citizens_message{civilization_id, job, citizen_count, 0});
        return host.observe_after_step_while_paused(civilization_id);
    };
    auto require_jobs = [&](const CivilizationReport& report, int32_t expected_wood_gatherers,
            int32_t expected_farmers, const std::string& after) {
        report.print_citizens();
        require(citizens_with_job(report, CIVSIM_JOB_GATHER_WOOD) == expected_wood_gatherers
                && citizens_with_job(report, CIVSIM_JOB_FARM) == expected_farmers,
            "after " + after + " there are " + std::to_string(citizens_with_job(report, CIVSIM_JOB_GATHER_WOOD))
                + " wood gatherers and " + std::to_string(citizens_with_job(report, CIVSIM_JOB_FARM)) + " farmers");
    };

    require_jobs(set(CIVSIM_JOB_GATHER_WOOD, wood_gatherers), wood_gatherers, 0, "setting wood gatherers");
    require_jobs(set(CIVSIM_JOB_FARM, farmers), wood_gatherers, farmers, "setting farmers");
    require(host.refusals.empty(), "a count within the Citizens was refused");

    require_jobs(set(CIVSIM_JOB_FARM, CARAVAN_SETTLERS - wood_gatherers + 1), wood_gatherers, farmers,
        "setting too many farmers");
    require_jobs(set(CIVSIM_JOB_GATHER_WOOD, CARAVAN_SETTLERS - farmers + 1), wood_gatherers, farmers,
        "setting too many wood gatherers");
    require(host.refusals.size() == 2, "the engine refused " + std::to_string(host.refusals.size())
        + " orders, expected 2");
    for (const civsim_order_refused_message& refusal : host.refusals) {
        require(refusal.order_kind == CIVSIM_MESSAGE_SET_JOB_CITIZENS
                && refusal.reason == CIVSIM_REFUSAL_CITIZEN_COUNT_OUT_OF_RANGE,
            "a count beyond the Citizens was not refused as out of range");
    }

    require_jobs(set(CIVSIM_JOB_GATHER_WOOD, 0), 0, farmers, "setting no wood gatherers");
    require_jobs(set(CIVSIM_JOB_FARM, CARAVAN_SETTLERS), 0, CARAVAN_SETTLERS, "setting every Citizen to farm");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

const std::map<std::string, void (*)()> TESTS{
    {"calendar_advances_at_the_fixed_step_regardless_of_exchange_frequency",
        calendar_advances_at_the_fixed_step_regardless_of_exchange_frequency},
    {"inbound_message_is_observed_and_answered_in_a_later_exchange",
        inbound_message_is_observed_and_answered_in_a_later_exchange},
    {"slow_step_does_not_block_exchange", slow_step_does_not_block_exchange},
    {"stop_joins_the_thread_and_starting_twice_is_an_error", stop_joins_the_thread_and_starting_twice_is_an_error},
    {"paused_engine_keeps_its_day_and_resumes_without_catching_up",
        paused_engine_keeps_its_day_and_resumes_without_catching_up},
    {"founding_at_a_coordinate_yields_the_settlers_and_goods_of_the_caravan_data_file",
        founding_at_a_coordinate_yields_the_settlers_and_goods_of_the_caravan_data_file},
    {"wood_gatherers_turn_the_trees_of_the_land_into_stored_wood",
        wood_gatherers_turn_the_trees_of_the_land_into_stored_wood},
    {"placed_plot_becomes_a_finished_house_and_its_wood_is_consumed",
        placed_plot_becomes_a_finished_house_and_its_wood_is_consumed},
    {"house_on_land_without_trees_is_never_finished_and_says_why",
        house_on_land_without_trees_is_never_finished_and_says_why},
    {"refused_order_is_named_with_its_reason_and_the_engine_carries_out_a_later_order",
        refused_order_is_named_with_its_reason_and_the_engine_carries_out_a_later_order},
    {"ai_ruler_finishes_a_house_on_fake_land_with_no_player_orders",
        ai_ruler_finishes_a_house_on_fake_land_with_no_player_orders},
    {"ai_led_civilization_run_watched_and_unwatched_finishes_the_same_house_with_comparable_wood",
        ai_led_civilization_run_watched_and_unwatched_finishes_the_same_house_with_comparable_wood},
    {"house_plot_receives_no_wood_and_no_build_labour_until_it_is_cleared_and_the_house_still_finishes",
        house_plot_receives_no_wood_and_no_build_labour_until_it_is_cleared_and_the_house_still_finishes},
    {"plot_overlapping_another_is_refused_with_its_reason_and_the_engine_carries_out_a_later_order",
        plot_overlapping_another_is_refused_with_its_reason_and_the_engine_carries_out_a_later_order},
    {"watched_and_unwatched_runs_of_the_same_time_clear_the_same_plots",
        watched_and_unwatched_runs_of_the_same_time_clear_the_same_plots},
    {"saved_civilization_carries_on_in_a_restarted_engine_and_still_finishes_its_house",
        saved_civilization_carries_on_in_a_restarted_engine_and_still_finishes_its_house},
    {"wood_gatherers_never_set_out_without_a_stockpile_and_the_ruler_is_told_there_is_nowhere_to_store",
        wood_gatherers_never_set_out_without_a_stockpile_and_the_ruler_is_told_there_is_nowhere_to_store},
    {"caravan_goods_end_up_in_the_first_cleared_stockpile_and_the_caravan_is_gone",
        caravan_goods_end_up_in_the_first_cleared_stockpile_and_the_caravan_is_gone},
    {"full_stockpile_stops_gathering_and_a_second_resumes_it_with_citizens_using_the_nearer_one_with_room",
        full_stockpile_stops_gathering_and_a_second_resumes_it_with_citizens_using_the_nearer_one_with_room},
    {"house_is_built_from_caravan_wood_before_any_stockpile_exists_and_from_stockpile_wood_afterwards",
        house_is_built_from_caravan_wood_before_any_stockpile_exists_and_from_stockpile_wood_afterwards},
    {"goods_are_conserved_across_the_caravan_stockpiles_plots_and_citizens_hands_on_every_step",
        goods_are_conserved_across_the_caravan_stockpiles_plots_and_citizens_hands_on_every_step},
    {"farmer_on_a_cleared_farm_stores_grain_cycle_after_cycle",
        farmer_on_a_cleared_farm_stores_grain_cycle_after_cycle},
    {"unsown_farm_produces_nothing_and_a_farm_with_no_farmers_stays_as_it_is",
        unsown_farm_produces_nothing_and_a_farm_with_no_farmers_stays_as_it_is},
    {"watched_and_unwatched_farms_of_the_same_time_end_with_comparable_grain",
        watched_and_unwatched_farms_of_the_same_time_end_with_comparable_grain},
    {"wood_gatherers_and_farmers_are_set_independently_and_refused_beyond_the_citizens",
        wood_gatherers_and_farmers_are_set_independently_and_refused_beyond_the_citizens},
};

}

int main(int argument_count, char** arguments) {
    if (argument_count != 2 || TESTS.find(arguments[1]) == TESTS.end()) {
        std::fprintf(stderr, "usage: civsim_engine_harness <test name>\navailable tests:\n");
        for (const auto& [name, test] : TESTS) {
            std::fprintf(stderr, "  %s\n", name.c_str());
        }
        return 2;
    }
    TESTS.at(arguments[1])();
    std::printf("PASSED: %s\n", arguments[1]);
    return 0;
}
