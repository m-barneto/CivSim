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

#define CIVSIM_ENGINE_INTERFACE_VERSION 1

#ifdef __cplusplus
extern "C" {
#endif

CIVSIM_ENGINE_API int32_t civsim_engine_interface_version(void);

CIVSIM_ENGINE_API int32_t civsim_engine_civilization_count(void);

#ifdef __cplusplus
}
#endif

#endif
