cmake_minimum_required(VERSION 3.20)
project(civsim_engine LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)

add_library(civsim_engine SHARED
    src/civsim_engine.cpp
)

target_include_directories(civsim_engine PUBLIC include)
target_compile_definitions(civsim_engine PRIVATE CIVSIM_ENGINE_EXPORTS)

if(MSVC)
    target_compile_options(civsim_engine PRIVATE /W4 /permissive-)
else()
    target_compile_options(civsim_engine PRIVATE -Wall -Wextra -Wpedantic)
endif()

set(CIVSIM_ENGINE_OUTPUT_DIR "${CMAKE_BINARY_DIR}/bin")
set_target_properties(civsim_engine PROPERTIES
    RUNTIME_OUTPUT_DIRECTORY "${CIVSIM_ENGINE_OUTPUT_DIR}"
    LIBRARY_OUTPUT_DIRECTORY "${CIVSIM_ENGINE_OUTPUT_DIR}"
    RUNTIME_OUTPUT_DIRECTORY_RELEASE "${CIVSIM_ENGINE_OUTPUT_DIR}"
    LIBRARY_OUTPUT_DIRECTORY_RELEASE "${CIVSIM_ENGINE_OUTPUT_DIR}"
)
