#include "engine.h"

#include <algorithm>
#include <cstring>
#include <stdexcept>
#include <string>

namespace {

constexpr int32_t HEADER_SIZE = static_cast<int32_t>(sizeof(civsim_message_header));
constexpr int32_t PAYLOAD_ALIGNMENT = 8;
static_assert(sizeof(civsim_calendar_message) % PAYLOAD_ALIGNMENT == 0);

int32_t expected_inbound_payload_size(int32_t kind) {
    switch (kind) {
        case CIVSIM_MESSAGE_CALENDAR_REQUEST:
            return 0;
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

}

Engine::Engine(const civsim_engine_config& config)
    : step_length(config.step_nanoseconds),
      steps_per_day(config.steps_per_day),
      artificial_step_delay(config.artificial_step_delay_nanoseconds) {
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
    tick_thread = std::thread(&Engine::run, this);
}

Engine::~Engine() {
    {
        std::lock_guard<std::mutex> lock(exchange_mutex);
        stop_requested = true;
    }
    stop_signal.notify_all();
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
    int32_t delivered_size = size_of_whole_messages_that_fit(pending_outbound, outbound_batch_capacity);
    auto delivered_end = pending_outbound.begin() + delivered_size;
    std::copy(pending_outbound.begin(), delivered_end, outbound_batch);
    pending_outbound.erase(pending_outbound.begin(), delivered_end);
    *outbound_batch_size = delivered_size;
    pending_inbound.insert(pending_inbound.end(), inbound_batch, inbound_batch + inbound_batch_size);
}

void Engine::run() {
    auto next_step_time = std::chrono::steady_clock::now();
    std::vector<uint8_t> inbound_batch;
    while (true) {
        next_step_time += step_length;
        {
            std::unique_lock<std::mutex> lock(exchange_mutex);
            if (stop_signal.wait_until(lock, next_step_time, [this] { return stop_requested; })) {
                return;
            }
            inbound_batch.clear();
            inbound_batch.swap(pending_inbound);
        }

        step(inbound_batch);

        std::lock_guard<std::mutex> lock(exchange_mutex);
        pending_outbound.insert(pending_outbound.end(), emitted_during_step.begin(), emitted_during_step.end());
        emitted_during_step.clear();
    }
}

void Engine::step(const std::vector<uint8_t>& inbound_batch) {
    size_t offset = 0;
    while (offset < inbound_batch.size()) {
        civsim_message_header header;
        std::memcpy(&header, inbound_batch.data() + offset, HEADER_SIZE);
        if (header.kind == CIVSIM_MESSAGE_CALENDAR_REQUEST) {
            civsim_calendar_message calendar{steps_taken / steps_per_day};
            emit(CIVSIM_MESSAGE_CALENDAR, &calendar, sizeof(calendar));
        }
        offset += static_cast<size_t>(HEADER_SIZE) + static_cast<size_t>(header.payload_size);
    }

    std::this_thread::sleep_for(artificial_step_delay);
    ++steps_taken;
}

void Engine::emit(int32_t kind, const void* payload, int32_t payload_size) {
    civsim_message_header header{kind, payload_size};
    const uint8_t* header_bytes = reinterpret_cast<const uint8_t*>(&header);
    const uint8_t* payload_bytes = static_cast<const uint8_t*>(payload);
    emitted_during_step.insert(emitted_during_step.end(), header_bytes, header_bytes + HEADER_SIZE);
    emitted_during_step.insert(emitted_during_step.end(), payload_bytes, payload_bytes + payload_size);
}
