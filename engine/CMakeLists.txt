cmake_minimum_required(VERSION 3.20)
project(civsim_engine LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)

add_library(civsim_engine SHARED
    src/civsim_engine.cpp
    src/engine.cpp
)

find_package(Threads REQUIRED)
target_link_libraries(civsim_engine PRIVATE Threads::Threads)

target_include_directories(civsim_engine PUBLIC include)
target_compile_definitions(civsim_engine PRIVATE CIVSIM_ENGINE_EXPORTS)

if(MSVC)
    target_compile_options(civsim_engine PRIVATE /W4 /permissive-)
else()
    target_compile_options(civsim_engine PRIVATE -Wall -Wextra -Wpedantic)
endif()

set(CIVSIM_ENGINE_OUTPUT_DIR "${CMAKE_BINARY_DIR}/bin")
add_executable(civsim_engine_harness
    harness/harness.cpp
)
target_link_libraries(civsim_engine_harness PRIVATE civsim_engine Threads::Threads)

set_target_properties(civsim_engine civsim_engine_harness PROPERTIES
    RUNTIME_OUTPUT_DIRECTORY "${CIVSIM_ENGINE_OUTPUT_DIR}"
    LIBRARY_OUTPUT_DIRECTORY "${CIVSIM_ENGINE_OUTPUT_DIR}"
    RUNTIME_OUTPUT_DIRECTORY_RELEASE "${CIVSIM_ENGINE_OUTPUT_DIR}"
    LIBRARY_OUTPUT_DIRECTORY_RELEASE "${CIVSIM_ENGINE_OUTPUT_DIR}"
)

enable_testing()
foreach(harness_test
    calendar_advances_at_the_fixed_step_regardless_of_exchange_frequency
    inbound_message_is_observed_and_answered_in_a_later_exchange
    slow_step_does_not_block_exchange
    stop_joins_the_thread_and_starting_twice_is_an_error
)
    add_test(NAME ${harness_test} COMMAND civsim_engine_harness ${harness_test})
endforeach()
