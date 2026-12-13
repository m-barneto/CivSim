#include "engine.h"

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <filesystem>
#include <limits>
#include <stdexcept>
#include <string>
#include <utility>

namespace {

constexpr int32_t HEADER_SIZE = static_cast<int32_t>(sizeof(civsim_message_header));
constexpr int32_t PAYLOAD_ALIGNMENT = 8;
static_assert(sizeof(civsim_calendar_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_found_civilization_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_land_request_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_land_cell_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_set_job_citizens_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_place_plot_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_civilization_request_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_civilization_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_goods_stock_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_citizen_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_plot_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_order_refused_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_watchers_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_watcher_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_civilization_watched_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_harvested_land_cell_message) % PAYLOAD_ALIGNMENT == 0);
static_assert(sizeof(civsim_ruler_told_message) % PAYLOAD_ALIGNMENT == 0);

int32_t expected_inbound_payload_size(int32_t kind) {
    switch (kind) {
        case CIVSIM_MESSAGE_CALENDAR_REQUEST:
            return 0;
        case CIVSIM_MESSAGE_FOUND_CIVILIZATION:
            return sizeof(civsim_found_civilization_message);
        case CIVSIM_MESSAGE_LAND_CELL:
            return sizeof(civsim_land_cell_message);
        case CIVSIM_MESSAGE_SET_JOB_CITIZENS:
            return sizeof(civsim_set_job_citizens_message);
        case CIVSIM_MESSAGE_PLACE_PLOT:
            return sizeof(civsim_place_plot_message);
        case CIVSIM_MESSAGE_CIVILIZATION_REQUEST:
            return sizeof(civsim_civilization_request_message);
        case CIVSIM_MESSAGE_WATCHERS:
            return sizeof(civsim_watchers_message);
        case CIVSIM_MESSAGE_WATCHER:
            return sizeof(civsim_watcher_message);
        default:
            throw std::invalid_argument("inbound batch contains unknown message kind " + std::to_string(kind));
    }
}

void validate_inbound_batch(const uint8_t* batch, int32_t batch_size) {
    if (batch_size < 0) {
        throw std::invalid_argument("inbound batch size " + std::to_string(batch_size) + " is negative");
    }
    if (batch_size > 0 && batch == nullptr) {
        throw std::invalid_argument("inbound batch is null but its size is " + std::to_string(batch_size));
    }
    int32_t offset = 0;
    while (offset < batch_size) {
        if (batch_size - offset < HEADER_SIZE) {
            throw std::invalid_argument("inbound batch ends inside a message header at offset "
                + std::to_string(offset));
        }
        civsim_message_header header;
        std::memcpy(&header, batch + offset, HEADER_SIZE);
        int32_t expected_payload_size = expected_inbound_payload_size(header.kind);
        if (header.payload_size != expected_payload_size) {
            throw std::invalid_argument("inbound message of kind " + std::to_string(header.kind)
                + " at offset " + std::to_string(offset) + " has payload size "
                + std::to_string(header.payload_size) + ", expected " + std::to_string(expected_payload_size));
        }
        if (batch_size - offset - HEADER_SIZE < header.payload_size) {
            throw std::invalid_argument("inbound batch ends inside the payload of the message at offset "
                + std::to_string(offset));
        }
        offset += HEADER_SIZE + header.payload_size;
    }
}

int32_t size_of_whole_messages_that_fit(const std::vector<uint8_t>& batch, int32_t capacity) {
    size_t fitting_size = 0;
    while (fitting_size < batch.size()) {
        civsim_message_header header;
        std::memcpy(&header, batch.data() + fitting_size, HEADER_SIZE);
        size_t message_size = static_cast<size_t>(HEADER_SIZE) + static_cast<size_t>(header.payload_size);
        if (fitting_size + message_size > static_cast<size_t>(capacity)) {
            if (fitting_size == 0) {
                throw std::invalid_argument("outbound batch capacity " + std::to_string(capacity)
                    + " cannot hold the next outbound message of " + std::to_string(message_size) + " bytes");
            }
            break;
        }
        fitting_size += message_size;
    }
    return static_cast<int32_t>(fitting_size);
}

std::filesystem::path data_directory_of(const civsim_engine_config& config) {
    if (config.data_directory_utf8 == nullptr) {
        throw std::invalid_argument("data_directory_utf8 must not be null");
    }
    std::string directory(config.data_directory_utf8);
    return std::filesystem::path(std::u8string(directory.begin(), directory.end()));
}

std::optional<std::filesystem::path> save_file_of(const civsim_engine_config& config) {
    if (config.save_file_utf8 == nullptr) {
        return std::nullopt;
    }
    std::string save_file(config.save_file_utf8);
    if (save_file.empty()) {
        throw std::invalid_argument("save_file_utf8 must not be empty; pass null to start without a save file");
    }
    return std::filesystem::path(std::u8string(save_file.begin(), save_file.end()));
}

}

Engine::Engine(const civsim_engine_config& config)
    : step_length(config.step_nanoseconds),
      steps_per_day(config.steps_per_day),
      artificial_step_delay(config.artificial_step_delay_nanoseconds),
      save_file(save_file_of(config)),
      simulation(data_directory_of(config)) {
    if (config.step_nanoseconds <= 0) {
        throw std::invalid_argument("step_nanoseconds must be positive, got "
            + std::to_string(config.step_nanoseconds));
    }
    if (config.steps_per_day <= 0) {
        throw std::invalid_argument("steps_per_day must be positive, got "
            + std::to_string(config.steps_per_day));
    }
    if (config.artificial_step_delay_nanoseconds < 0) {
        throw std::invalid_argument("artificial_step_delay_nanoseconds must not be negative, got "
            + std::to_string(config.artificial_step_delay_nanoseconds));
    }
    if (save_file.has_value() && std::filesystem::exists(*save_file)) {
        SaveFileReader reader(*save_file);
        steps_taken = reader.read_int64("steps_taken", 0, std::numeric_limits<int64_t>::max());
        simulation.load_state(reader);
        reader.expect_end();
        founded_civilization_count = simulation.civilization_count();
    }
    tick_thread = std::thread(&Engine::run, this);
}

Engine::~Engine() {
    {
        std::lock_guard<std::mutex> lock(exchange_mutex);
        stop_requested = true;
    }
    wake_signal.notify_all();
    tick_thread.join();
}

void Engine::exchange(
    const uint8_t* inbound_batch,
    int32_t inbound_batch_size,
    uint8_t* outbound_batch,
    int32_t outbound_batch_capacity,
    int32_t* outbound_batch_size) {
    validate_inbound_batch(inbound_batch, inbound_batch_size);
    if (outbound_batch == nullptr || outbound_batch_size == nullptr) {
        throw std::invalid_argument("outbound batch and outbound batch size must not be null");
    }
    if (outbound_batch_capacity < 0) {
        throw std::invalid_argument("outbound batch capacity " + std::to_string(outbound_batch_capacity)
            + " is negative");
    }

    std::lock_guard<std::mutex> lock(exchange_mutex);
    if (!step_failure.empty()) {
        throw std::runtime_error("the engine stopped because " + step_failure);
    }
    int32_t delivered_size = size_of_whole_messages_that_fit(pending_outbound, outbound_batch_capacity);
    auto delivered_end = pending_outbound.begin() + delivered_size;
    std::copy(pending_outbound.begin(), delivered_end, outbound_batch);
    pending_outbound.erase(pending_outbound.begin(), delivered_end);
    *outbound_batch_size = delivered_size;
    pending_inbound.insert(pending_inbound.end(), inbound_batch, inbound_batch + inbound_batch_size);
}

void Engine::pause() {
    std::lock_guard<std::mutex> lock(exchange_mutex);
    if (paused) {
        throw std::logic_error("the engine is already paused");
    }
    paused = true;
    wake_signal.notify_all();
}

void Engine::resume() {
    std::lock_guard<std::mutex> lock(exchange_mutex);
    if (!paused) {
        throw std::logic_error("the engine is not paused");
    }
    paused = false;
    wake_signal.notify_all();
}

void Engine::step_while_paused(int64_t step_count) {
    if (step_count <= 0) {
        throw std::invalid_argument("step count must be positive, got " + std::to_string(step_count));
    }
    std::unique_lock<std::mutex> lock(exchange_mutex);
    if (!paused) {
        throw std::logic_error("the engine is not paused");
    }
    tick_thread_finished_step_signal.wait(lock, [this] { return !tick_thread_is_stepping; });
    if (!step_failure.empty()) {
        throw std::runtime_error("the engine stopped because " + step_failure);
    }
    std::vector<uint8_t> inbound_batch;
    for (int64_t step_index = 0; step_index < step_count; ++step_index) {
        inbound_batch.clear();
        inbound_batch.swap(pending_inbound);
        step(inbound_batch);
        publish_messages_emitted_during_step();
    }
}

void Engine::save() {
    if (!save_file.has_value()) {
        throw std::logic_error("the engine was started without a save file");
    }
    std::unique_lock<std::mutex> lock(exchange_mutex);
    tick_thread_finished_step_signal.wait(lock, [this] { return !tick_thread_is_stepping; });
    if (!step_failure.empty()) {
        throw std::runtime_error("the engine stopped because " + step_failure);
    }
    SaveFileWriter writer(*save_file);
    writer.write_integer("steps_taken", steps_taken);
    simulation.save_state(writer);
    writer.replace_save_file();
}

void Engine::publish_messages_emitted_during_step() {
    pending_outbound.insert(pending_outbound.end(),
        emitted_during_step.bytes.begin(), emitted_during_step.bytes.end());
    emitted_during_step.bytes.clear();
}

void Engine::set_step_length(std::chrono::nanoseconds new_step_length) {
    if (new_step_length.count() <= 0) {
        throw std::invalid_argument("step length must be positive, got "
            + std::to_string(new_step_length.count()) + " nanoseconds");
    }
    std::lock_guard<std::mutex> lock(exchange_mutex);
    step_length = new_step_length;
    step_length_changed = true;
    wake_signal.notify_all();
}

bool Engine::wait_for_next_step(
    std::unique_lock<std::mutex>& lock, std::chrono::steady_clock::time_point& next_step_time) {
    while (wake_signal.wait_until(lock, next_step_time,
               [this] { return stop_requested || paused || step_length_changed; })) {
        if (std::exchange(step_length_changed, false)) {
            next_step_time = std::chrono::steady_clock::now() + step_length;
            continue;
        }
        wake_signal.wait(lock, [this] { return stop_requested || !paused; });
        if (stop_requested) {
            return false;
        }
        next_step_time = std::chrono::steady_clock::now() + step_length;
    }
    return true;
}

void Engine::run() {
    auto next_step_time = std::chrono::steady_clock::now();
    std::vector<uint8_t> inbound_batch;
    while (true) {
        {
            std::unique_lock<std::mutex> lock(exchange_mutex);
            next_step_time += step_length;
            if (!wait_for_next_step(lock, next_step_time)) {
                return;
            }
            inbound_batch.clear();
            inbound_batch.swap(pending_inbound);
            tick_thread_is_stepping = true;
        }

        try {
            step(inbound_batch);
        } catch (const std::exception& failure) {
            stop_after_failed_step(failure.what());
            return;
        }

        std::lock_guard<std::mutex> lock(exchange_mutex);
        publish_messages_emitted_during_step();
        tick_thread_is_stepping = false;
        tick_thread_finished_step_signal.notify_all();
    }
}

void Engine::stop_after_failed_step(const std::string& failure) {
    std::lock_guard<std::mutex> lock(exchange_mutex);
    step_failure = "step " + std::to_string(steps_taken) + " failed: " + failure;
    std::fprintf(stderr, "[civsim_engine] %s\n", step_failure.c_str());
    std::fflush(stderr);
    tick_thread_is_stepping = false;
    tick_thread_finished_step_signal.notify_all();
}

int32_t Engine::civilization_count() const {
    return founded_civilization_count;
}

void Engine::step(const std::vector<uint8_t>& inbound_batch) {
    size_t offset = 0;
    while (offset < inbound_batch.size()) {
        civsim_message_header header;
        std::memcpy(&header, inbound_batch.data() + offset, HEADER_SIZE);
        if (header.kind == CIVSIM_MESSAGE_CALENDAR_REQUEST) {
            emitted_during_step.append(CIVSIM_MESSAGE_CALENDAR, civsim_calendar_message{steps_taken / steps_per_day});
        } else {
            simulation.handle_inbound(header.kind, inbound_batch.data() + offset + HEADER_SIZE, emitted_during_step);
        }
        offset += static_cast<size_t>(HEADER_SIZE) + static_cast<size_t>(header.payload_size);
    }

    simulation.advance(emitted_during_step);
    founded_civilization_count = simulation.civilization_count();

    std::this_thread::sleep_for(artificial_step_delay);
    ++steps_taken;
}
