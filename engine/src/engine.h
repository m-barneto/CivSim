#ifndef CIVSIM_ENGINE_INTERNAL_H
#define CIVSIM_ENGINE_INTERNAL_H

#include "civsim_engine.h"

#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <mutex>
#include <thread>
#include <vector>

class Engine {
public:
    explicit Engine(const civsim_engine_config& config);
    ~Engine();

    Engine(const Engine&) = delete;
    Engine& operator=(const Engine&) = delete;

    void exchange(
        const uint8_t* inbound_batch,
        int32_t inbound_batch_size,
        uint8_t* outbound_batch,
        int32_t outbound_batch_capacity,
        int32_t* outbound_batch_size);

private:
    void run();
    void step(const std::vector<uint8_t>& inbound_batch);
    void emit(int32_t kind, const void* payload, int32_t payload_size);

    const std::chrono::nanoseconds step_length;
    const int64_t steps_per_day;
    const std::chrono::nanoseconds artificial_step_delay;

    int64_t steps_taken = 0;
    std::vector<uint8_t> emitted_during_step;

    std::mutex exchange_mutex;
    std::condition_variable stop_signal;
    bool stop_requested = false;
    std::vector<uint8_t> pending_inbound;
    std::vector<uint8_t> pending_outbound;

    std::thread tick_thread;
};

#endif
