#include "civsim_engine.h"

#include "engine.h"

#include <cstdio>
#include <exception>
#include <mutex>
#include <stdexcept>
#include <string>

namespace {

std::mutex host_mutex;
Engine* running_engine = nullptr;
thread_local std::string last_error;

template <typename Operation>
int32_t report_failure_of(const char* function_name, Operation operation) {
    try {
        std::lock_guard<std::mutex> lock(host_mutex);
        operation();
        return CIVSIM_ENGINE_OK;
    } catch (const std::exception& failure) {
        last_error = std::string(function_name) + ": " + failure.what();
        std::fprintf(stderr, "[civsim_engine] %s\n", last_error.c_str());
        std::fflush(stderr);
        return CIVSIM_ENGINE_ERROR;
    }
}

}

int32_t civsim_engine_interface_version(void) {
    return CIVSIM_ENGINE_INTERFACE_VERSION;
}

int32_t civsim_engine_config_size(void) {
    return static_cast<int32_t>(sizeof(civsim_engine_config));
}

int32_t civsim_message_header_size(void) {
    return static_cast<int32_t>(sizeof(civsim_message_header));
}

int32_t civsim_calendar_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_calendar_message));
}

int32_t civsim_found_civilization_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_found_civilization_message));
}

int32_t civsim_land_request_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_land_request_message));
}

int32_t civsim_land_cell_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_land_cell_message));
}

int32_t civsim_set_job_citizens_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_set_job_citizens_message));
}

int32_t civsim_place_plot_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_place_plot_message));
}

int32_t civsim_civilization_request_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_civilization_request_message));
}

int32_t civsim_civilization_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_civilization_message));
}

int32_t civsim_goods_stock_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_goods_stock_message));
}

int32_t civsim_citizen_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_citizen_message));
}

int32_t civsim_plot_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_plot_message));
}

int32_t civsim_order_refused_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_order_refused_message));
}

int32_t civsim_watchers_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_watchers_message));
}

int32_t civsim_watcher_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_watcher_message));
}

int32_t civsim_civilization_watched_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_civilization_watched_message));
}

int32_t civsim_harvested_land_cell_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_harvested_land_cell_message));
}

int32_t civsim_ruler_told_message_size(void) {
    return static_cast<int32_t>(sizeof(civsim_ruler_told_message));
}

int32_t civsim_engine_civilization_count(void) {
    std::lock_guard<std::mutex> lock(host_mutex);
    return running_engine == nullptr ? 0 : running_engine->civilization_count();
}

int32_t civsim_engine_start(const civsim_engine_config* config) {
    return report_failure_of("civsim_engine_start", [config] {
        if (running_engine != nullptr) {
            throw std::logic_error("the engine is already started");
        }
        if (config == nullptr) {
            throw std::invalid_argument("config must not be null");
        }
        running_engine = new Engine(*config);
    });
}

int32_t civsim_engine_stop(void) {
    return report_failure_of("civsim_engine_stop", [] {
        if (running_engine == nullptr) {
            throw std::logic_error("the engine is not started");
        }
        delete running_engine;
        running_engine = nullptr;
    });
}

int32_t civsim_engine_pause(void) {
    return report_failure_of("civsim_engine_pause", [] {
        if (running_engine == nullptr) {
            throw std::logic_error("the engine is not started");
        }
        running_engine->pause();
    });
}

int32_t civsim_engine_resume(void) {
    return report_failure_of("civsim_engine_resume", [] {
        if (running_engine == nullptr) {
            throw std::logic_error("the engine is not started");
        }
        running_engine->resume();
    });
}

int32_t civsim_engine_step_while_paused(int64_t step_count) {
    return report_failure_of("civsim_engine_step_while_paused", [step_count] {
        if (running_engine == nullptr) {
            throw std::logic_error("the engine is not started");
        }
        running_engine->step_while_paused(step_count);
    });
}

int32_t civsim_engine_set_step_nanoseconds(int64_t step_nanoseconds) {
    return report_failure_of("civsim_engine_set_step_nanoseconds", [step_nanoseconds] {
        if (running_engine == nullptr) {
            throw std::logic_error("the engine is not started");
        }
        running_engine->set_step_length(std::chrono::nanoseconds(step_nanoseconds));
    });
}

int32_t civsim_engine_save(void) {
    return report_failure_of("civsim_engine_save", [] {
        if (running_engine == nullptr) {
            throw std::logic_error("the engine is not started");
        }
        running_engine->save();
    });
}

int32_t civsim_engine_exchange(
    const uint8_t* inbound_batch,
    int32_t inbound_batch_size,
    uint8_t* outbound_batch,
    int32_t outbound_batch_capacity,
    int32_t* outbound_batch_size) {
    return report_failure_of("civsim_engine_exchange", [=] {
        if (running_engine == nullptr) {
            throw std::logic_error("the engine is not started");
        }
        running_engine->exchange(
            inbound_batch, inbound_batch_size, outbound_batch, outbound_batch_capacity, outbound_batch_size);
    });
}

const char* civsim_engine_last_error(void) {
    return last_error.c_str();
}
