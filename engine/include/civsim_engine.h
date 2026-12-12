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

#define CIVSIM_ENGINE_INTERFACE_VERSION 2

#define CIVSIM_ENGINE_OK 0
#define CIVSIM_ENGINE_ERROR 1

#define CIVSIM_MESSAGE_CALENDAR_REQUEST 1
#define CIVSIM_MESSAGE_CALENDAR 2

#ifdef __cplusplus
extern "C" {
#endif

typedef struct civsim_engine_config {
    int64_t step_nanoseconds;
    int64_t steps_per_day;
    int64_t artificial_step_delay_nanoseconds;
} civsim_engine_config;

typedef struct civsim_message_header {
    int32_t kind;
    int32_t payload_size;
} civsim_message_header;

typedef struct civsim_calendar_message {
    int64_t day;
} civsim_calendar_message;

CIVSIM_ENGINE_API int32_t civsim_engine_interface_version(void);
CIVSIM_ENGINE_API int32_t civsim_engine_config_size(void);
CIVSIM_ENGINE_API int32_t civsim_message_header_size(void);
CIVSIM_ENGINE_API int32_t civsim_calendar_message_size(void);

CIVSIM_ENGINE_API int32_t civsim_engine_civilization_count(void);

CIVSIM_ENGINE_API int32_t civsim_engine_start(const civsim_engine_config* config);
CIVSIM_ENGINE_API int32_t civsim_engine_stop(void);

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
