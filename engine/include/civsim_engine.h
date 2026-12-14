#ifndef CIVSIM_ENGINE_H
#define CIVSIM_ENGINE_H

#include <stdint.h>

#ifdef _WIN32
  #ifdef CIVSIM_ENGINE_EXPORTS
    #define CIVSIM_ENGINE_API __declspec(dllexport)
  #else
    #define CIVSIM_ENGINE_API __declspec(dllimport)
  #endif
#else
  #define CIVSIM_ENGINE_API __attribute__((visibility("default")))
#endif

#define CIVSIM_ENGINE_INTERFACE_VERSION 13

#define CIVSIM_ENGINE_OK 0
#define CIVSIM_ENGINE_ERROR 1

#define CIVSIM_MESSAGE_CALENDAR_REQUEST 1
#define CIVSIM_MESSAGE_CALENDAR 2
#define CIVSIM_MESSAGE_FOUND_CIVILIZATION 3
#define CIVSIM_MESSAGE_LAND_REQUEST 4
#define CIVSIM_MESSAGE_LAND_CELL 5
#define CIVSIM_MESSAGE_SET_JOB_CITIZENS 6
#define CIVSIM_MESSAGE_PLACE_PLOT 7
#define CIVSIM_MESSAGE_CIVILIZATION_REQUEST 8
#define CIVSIM_MESSAGE_CIVILIZATION 9
#define CIVSIM_MESSAGE_GOODS_STOCK 10
#define CIVSIM_MESSAGE_CITIZEN 11
#define CIVSIM_MESSAGE_PLOT 12
#define CIVSIM_MESSAGE_ORDER_REFUSED 13
#define CIVSIM_MESSAGE_WATCHERS 14
#define CIVSIM_MESSAGE_WATCHER 15
#define CIVSIM_MESSAGE_CIVILIZATION_WATCHED 16
#define CIVSIM_MESSAGE_WATCHED_CITIZEN 17
#define CIVSIM_MESSAGE_WATCHED_PLOT 18
#define CIVSIM_MESSAGE_HARVESTED_LAND_CELL 19
#define CIVSIM_MESSAGE_RULER_TOLD 20

#define CIVSIM_LAND_CELL_SIZE 16

#define CIVSIM_RULER_PLAYER 1
#define CIVSIM_RULER_AI 2

#define CIVSIM_JOB_WORKER 0
#define CIVSIM_JOB_GATHER_WOOD 1
#define CIVSIM_JOB_FARM 2

#define CIVSIM_TASK_IDLE 0
#define CIVSIM_TASK_WALKING_TO_TREES 1
#define CIVSIM_TASK_FELLING_TREE 2
#define CIVSIM_TASK_CARRYING_WOOD_TO_STOCKPILE 3
#define CIVSIM_TASK_WALKING_TO_FETCH_WOOD 4
#define CIVSIM_TASK_CARRYING_WOOD_TO_PLOT 5
#define CIVSIM_TASK_WALKING_TO_PLOT 6
#define CIVSIM_TASK_BUILDING 7
#define CIVSIM_TASK_WALKING_TO_CLEAR_PLOT 8
#define CIVSIM_TASK_CLEARING_PLOT 9
#define CIVSIM_TASK_WALKING_TO_CARAVAN 10
#define CIVSIM_TASK_HAULING_TO_STOCKPILE 11
#define CIVSIM_TASK_WALKING_TO_SOW 12
#define CIVSIM_TASK_SOWING 13
#define CIVSIM_TASK_WALKING_TO_HARVEST 14
#define CIVSIM_TASK_HARVESTING 15

#define CIVSIM_PLOT_KIND_HOUSE 1
#define CIVSIM_PLOT_KIND_STOCKPILE 2
#define CIVSIM_PLOT_KIND_FARM 3

#define CIVSIM_GOODS_NONE (-1)
#define CIVSIM_GOODS_HELD_BY_CARAVAN (-1)

#define CIVSIM_STALL_NONE 0
#define CIVSIM_STALL_LAND_HAS_TOO_FEW_TREES 1

#define CIVSIM_TOLD_NOWHERE_TO_STORE 1

#define CIVSIM_REFUSAL_UNKNOWN_CIVILIZATION 1
#define CIVSIM_REFUSAL_UNKNOWN_JOB 2
#define CIVSIM_REFUSAL_CITIZEN_COUNT_OUT_OF_RANGE 3
#define CIVSIM_REFUSAL_PLOT_OVERLAPS_PLOT 4
#define CIVSIM_REFUSAL_PLOT_OUTSIDE_TERRITORY 5
#define CIVSIM_REFUSAL_PLOT_IN_RIVAL_TERRITORY 6
#define CIVSIM_REFUSAL_UNKNOWN_PLOT_KIND 7

#ifdef __cplusplus
extern "C" {
#endif

typedef struct civsim_engine_config {
    int64_t step_nanoseconds;
    int64_t steps_per_day;
    int64_t artificial_step_delay_nanoseconds;
    const char* data_directory_utf8;
    const char* save_file_utf8;
} civsim_engine_config;

typedef struct civsim_message_header {
    int32_t kind;
    int32_t payload_size;
} civsim_message_header;

typedef struct civsim_calendar_message {
    int64_t day;
} civsim_calendar_message;

typedef struct civsim_found_civilization_message {
    int32_t x;
    int32_t z;
    int32_t ruler;
    int32_t padding;
} civsim_found_civilization_message;

typedef struct civsim_land_request_message {
    int32_t cell_x;
    int32_t cell_z;
    int32_t cells_wide;
    int32_t cells_deep;
} civsim_land_request_message;

typedef struct civsim_land_cell_message {
    int32_t cell_x;
    int32_t cell_z;
    int32_t biome;
    int32_t ground_height;
    int32_t trees;
    int32_t padding;
} civsim_land_cell_message;

typedef struct civsim_set_job_citizens_message {
    int32_t civilization_id;
    int32_t job;
    int32_t citizen_count;
    int32_t padding;
} civsim_set_job_citizens_message;

typedef struct civsim_place_plot_message {
    int32_t civilization_id;
    int32_t x;
    int32_t z;
    int32_t kind;
} civsim_place_plot_message;

typedef struct civsim_civilization_request_message {
    int32_t civilization_id;
    int32_t padding;
} civsim_civilization_request_message;

typedef struct civsim_civilization_message {
    int32_t civilization_id;
    int32_t settlement_x;
    int32_t settlement_z;
    int32_t land_trees;
    int32_t goods_stock_count;
    int32_t citizen_count;
    int32_t plot_count;
    int32_t is_watched;
} civsim_civilization_message;

typedef struct civsim_goods_stock_message {
    int32_t civilization_id;
    int32_t goods_id;
    int32_t amount;
    int32_t held_by;
} civsim_goods_stock_message;

typedef struct civsim_citizen_message {
    int32_t civilization_id;
    int32_t citizen_id;
    double x;
    double z;
    int32_t job;
    int32_t task;
    int32_t carried_goods_id;
    int32_t carried_amount;
} civsim_citizen_message;

typedef struct civsim_plot_message {
    int32_t civilization_id;
    int32_t plot_id;
    int32_t x;
    int32_t z;
    int32_t wood_delivered;
    int32_t wood_required;
    int32_t labour_done;
    int32_t labour_required;
    int32_t stall_reason;
    int32_t kind;
    int32_t clearing_labour_done;
    int32_t clearing_labour_required;
    int32_t stock_capacity;
    int32_t sowing_labour_done;
    int32_t sowing_labour_required;
    int32_t growing_steps_done;
    int32_t growing_steps_required;
    int32_t grain_harvested;
    int32_t grain_per_harvest;
    int32_t padding;
} civsim_plot_message;

typedef struct civsim_order_refused_message {
    int32_t order_kind;
    int32_t civilization_id;
    int32_t reason;
    int32_t padding;
} civsim_order_refused_message;

typedef struct civsim_watchers_message {
    int32_t watcher_count;
    int32_t padding;
} civsim_watchers_message;

typedef struct civsim_watcher_message {
    double x;
    double z;
} civsim_watcher_message;

typedef struct civsim_civilization_watched_message {
    int32_t civilization_id;
    int32_t is_watched;
} civsim_civilization_watched_message;

typedef struct civsim_harvested_land_cell_message {
    int32_t cell_x;
    int32_t cell_z;
    int32_t trees_harvested;
    int32_t padding;
} civsim_harvested_land_cell_message;

typedef struct civsim_ruler_told_message {
    int32_t civilization_id;
    int32_t reason;
} civsim_ruler_told_message;

CIVSIM_ENGINE_API int32_t civsim_engine_interface_version(void);
CIVSIM_ENGINE_API int32_t civsim_engine_config_size(void);
CIVSIM_ENGINE_API int32_t civsim_message_header_size(void);
CIVSIM_ENGINE_API int32_t civsim_calendar_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_found_civilization_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_land_request_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_land_cell_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_set_job_citizens_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_place_plot_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_civilization_request_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_civilization_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_goods_stock_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_citizen_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_plot_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_order_refused_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_watchers_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_watcher_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_civilization_watched_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_harvested_land_cell_message_size(void);
CIVSIM_ENGINE_API int32_t civsim_ruler_told_message_size(void);

CIVSIM_ENGINE_API int32_t civsim_engine_civilization_count(void);

CIVSIM_ENGINE_API int32_t civsim_engine_start(const civsim_engine_config* config);
CIVSIM_ENGINE_API int32_t civsim_engine_stop(void);
CIVSIM_ENGINE_API int32_t civsim_engine_pause(void);
CIVSIM_ENGINE_API int32_t civsim_engine_resume(void);
CIVSIM_ENGINE_API int32_t civsim_engine_step_while_paused(int64_t step_count);
CIVSIM_ENGINE_API int32_t civsim_engine_set_step_nanoseconds(int64_t step_nanoseconds);
CIVSIM_ENGINE_API int32_t civsim_engine_save(void);

CIVSIM_ENGINE_API int32_t civsim_engine_exchange(
    const uint8_t* inbound_batch,
    int32_t inbound_batch_size,
    uint8_t* outbound_batch,
    int32_t outbound_batch_capacity,
    int32_t* outbound_batch_size);

CIVSIM_ENGINE_API const char* civsim_engine_last_error(void);

#ifdef __cplusplus
}
#endif

#endif
