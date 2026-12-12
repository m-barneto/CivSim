#ifndef CIVSIM_ENGINE_INTERNAL_H
#define CIVSIM_ENGINE_INTERNAL_H

#include "civsim_engine.h"
#include "message_batch.h"
#include "simulation.h"

#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <filesystem>
#include <mutex>
#include <optional>
#include <string>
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
    void pause();
    void resume();
    void step_while_paused(int64_t step_count);
    void set_step_length(std::chrono::nanoseconds new_step_length);
    void save();
    int32_t civilization_count() const;

private:
    void run();
    bool wait_for_next_step(std::unique_lock<std::mutex>& lock, std::chrono::steady_clock::time_point& next_step_time);
    void step(const std::vector<uint8_t>& inbound_batch);
    void stop_after_failed_step(const std::string& failure);
    void publish_messages_emitted_during_step();

    std::chrono::nanoseconds step_length;
    const int64_t steps_per_day;
    const std::chrono::nanoseconds artificial_step_delay;
    const std::optional<std::filesystem::path> save_file;

    int64_t steps_taken = 0;
    Simulation simulation;
    MessageBatch emitted_during_step;
    std::atomic<int32_t> founded_civilization_count{0};

    std::mutex exchange_mutex;
    std::condition_variable wake_signal;
    std::condition_variable tick_thread_finished_step_signal;
    bool tick_thread_is_stepping = false;
    bool stop_requested = false;
    bool paused = false;
    bool step_length_changed = false;
    std::vector<uint8_t> pending_inbound;
    std::vector<uint8_t> pending_outbound;
    std::string step_failure;

    std::thread tick_thread;
};

#endif
