cmake_minimum_required(VERSION 3.20)
project(civsim_engine LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)

add_library(civsim_engine SHARED
    src/civsim_engine.cpp
    src/data_files.cpp
    src/engine.cpp
    src/save_file.cpp
    src/simulation.cpp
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
target_compile_definitions(civsim_engine_harness PRIVATE
    CIVSIM_HARNESS_DATA_DIRECTORY="${CMAKE_CURRENT_SOURCE_DIR}/harness/data"
    CIVSIM_HARNESS_SAVE_DIRECTORY="${CMAKE_CURRENT_BINARY_DIR}")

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
    paused_engine_keeps_its_day_and_resumes_without_catching_up
    founding_at_a_coordinate_yields_the_settlers_and_goods_of_the_caravan_data_file
    wood_gatherers_turn_the_trees_of_the_land_into_stored_wood
    placed_plot_becomes_a_finished_house_and_its_wood_is_consumed
    house_on_land_without_trees_is_never_finished_and_says_why
    refused_order_is_named_with_its_reason_and_the_engine_carries_out_a_later_order
    ai_ruler_finishes_a_house_on_fake_land_with_no_player_orders
    ai_led_civilization_run_watched_and_unwatched_finishes_the_same_house_with_comparable_wood
    house_plot_receives_no_wood_and_no_build_labour_until_it_is_cleared_and_the_house_still_finishes
    plot_overlapping_another_is_refused_with_its_reason_and_the_engine_carries_out_a_later_order
    watched_and_unwatched_runs_of_the_same_time_clear_the_same_plots
    saved_civilization_carries_on_in_a_restarted_engine_and_still_finishes_its_house
    wood_gatherers_never_set_out_without_a_stockpile_and_the_ruler_is_told_there_is_nowhere_to_store
    caravan_goods_end_up_in_the_first_cleared_stockpile_and_the_caravan_is_gone
    full_stockpile_stops_gathering_and_a_second_resumes_it_with_citizens_using_the_nearer_one_with_room
    house_is_built_from_caravan_wood_before_any_stockpile_exists_and_from_stockpile_wood_afterwards
    goods_are_conserved_across_the_caravan_stockpiles_plots_and_citizens_hands_on_every_step
    farmer_on_a_cleared_farm_stores_grain_cycle_after_cycle
    unsown_farm_produces_nothing_and_a_farm_with_no_farmers_stays_as_it_is
    watched_and_unwatched_farms_of_the_same_time_end_with_comparable_grain
    wood_gatherers_and_farmers_are_set_independently_and_refused_beyond_the_citizens
)
    add_test(NAME ${harness_test} COMMAND civsim_engine_harness ${harness_test})
endforeach()
