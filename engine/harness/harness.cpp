#include "civsim_engine.h"

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <map>
#include <optional>
#include <string>
#include <thread>
#include <vector>

namespace {

using Clock = std::chrono::steady_clock;
using std::chrono::milliseconds;
using std::chrono::nanoseconds;

constexpr milliseconds REPLY_DEADLINE{10000};

[[noreturn]] void fail(const std::string& reason) {
    std::fprintf(stderr, "FAILED: %s\n", reason.c_str());
    std::exit(1);
}

void require(bool condition, const std::string& reason) {
    if (!condition) {
        fail(reason);
    }
}

void require_ok(int32_t status, const char* call) {
    if (status != CIVSIM_ENGINE_OK) {
        fail(std::string(call) + " failed: " + civsim_engine_last_error());
    }
}

void start_engine(nanoseconds step_length, int64_t steps_per_day, nanoseconds artificial_step_delay) {
    civsim_engine_config config{step_length.count(), steps_per_day, artificial_step_delay.count()};
    require_ok(civsim_engine_start(&config), "civsim_engine_start");
}

std::optional<int64_t> exchange(bool request_calendar) {
    civsim_message_header calendar_request{CIVSIM_MESSAGE_CALENDAR_REQUEST, 0};
    uint8_t outbound_batch[256];
    int32_t outbound_batch_size = 0;
    require_ok(
        civsim_engine_exchange(
            reinterpret_cast<const uint8_t*>(&calendar_request),
            request_calendar ? static_cast<int32_t>(sizeof(calendar_request)) : 0,
            outbound_batch,
            static_cast<int32_t>(sizeof(outbound_batch)),
            &outbound_batch_size),
        "civsim_engine_exchange");

    if (outbound_batch_size == 0) {
        return std::nullopt;
    }
    civsim_message_header header;
    civsim_calendar_message calendar;
    require(outbound_batch_size == static_cast<int32_t>(sizeof(header) + sizeof(calendar)),
        "expected exactly one calendar message, got an outbound batch of "
            + std::to_string(outbound_batch_size) + " bytes");
    std::memcpy(&header, outbound_batch, sizeof(header));
    require(header.kind == CIVSIM_MESSAGE_CALENDAR && header.payload_size == static_cast<int32_t>(sizeof(calendar)),
        "outbound message is not a calendar message");
    std::memcpy(&calendar, outbound_batch + sizeof(header), sizeof(calendar));
    return calendar.day;
}

int64_t await_calendar_day() {
    Clock::time_point deadline = Clock::now() + REPLY_DEADLINE;
    while (Clock::now() < deadline) {
        if (std::optional<int64_t> day = exchange(false)) {
            return *day;
        }
        std::this_thread::yield();
    }
    fail("no calendar message came back before the deadline");
}

void calendar_advances_at_the_fixed_step_regardless_of_exchange_frequency() {
    constexpr nanoseconds step_length = milliseconds(1);
    constexpr int64_t steps_per_day = 5;
    constexpr nanoseconds day_length = step_length * steps_per_day;
    constexpr milliseconds phase_length{300};
    constexpr int64_t tolerated_days_behind = 20;

    Clock::time_point before_start = Clock::now();
    start_engine(step_length, steps_per_day, nanoseconds(0));
    Clock::time_point after_start = Clock::now();

    auto require_day_matches_elapsed_time = [&](const char* phase) {
        Clock::time_point request_time = Clock::now();
        require(!exchange(true).has_value(), "calendar message came back before it was requested");
        int64_t day = await_calendar_day();
        int64_t latest_possible_day = (Clock::now() - before_start) / day_length;
        int64_t earliest_acceptable_day = (request_time - after_start) / day_length - tolerated_days_behind;
        std::printf("%s: day %lld, acceptable range [%lld, %lld]\n", phase, static_cast<long long>(day),
            static_cast<long long>(earliest_acceptable_day), static_cast<long long>(latest_possible_day));
        require(day >= earliest_acceptable_day && day <= latest_possible_day,
            std::string(phase) + ": day count does not match the elapsed time");
        return day;
    };

    int64_t exchanges_while_hammering = 0;
    Clock::time_point hammering_end = Clock::now() + phase_length;
    while (Clock::now() < hammering_end) {
        exchange(false);
        ++exchanges_while_hammering;
    }
    std::printf("host exchanged %lld times in %lld ms\n", static_cast<long long>(exchanges_while_hammering),
        static_cast<long long>(phase_length.count()));
    int64_t day_after_hammering = require_day_matches_elapsed_time("exchanging constantly");

    std::this_thread::sleep_for(phase_length);
    int64_t day_after_silence = require_day_matches_elapsed_time("not exchanging at all");

    require(day_after_silence > day_after_hammering, "the calendar did not advance while the host was silent");
    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void inbound_message_is_observed_and_answered_in_a_later_exchange() {
    start_engine(milliseconds(1), 1, nanoseconds(0));

    for (int exchange_index = 0; exchange_index < 50; ++exchange_index) {
        require(!exchange(false).has_value(), "the engine sent a calendar message nobody requested");
        std::this_thread::sleep_for(milliseconds(1));
    }

    require(!exchange(true).has_value(), "the reply came back in the same exchange as the request");
    int64_t day = await_calendar_day();
    std::printf("calendar request answered in a later exchange with day %lld\n", static_cast<long long>(day));
    require(day > 0, "the calendar had not advanced when the engine answered");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void slow_step_does_not_block_exchange() {
    constexpr milliseconds step_duration{300};
    constexpr milliseconds longest_acceptable_exchange{50};

    start_engine(milliseconds(1), 1, step_duration);

    Clock::time_point request_time = Clock::now();
    nanoseconds longest_exchange{0};
    int64_t exchanges_before_reply = 0;
    std::optional<int64_t> day = exchange(true);
    while (!day.has_value()) {
        require(Clock::now() - request_time < REPLY_DEADLINE, "no calendar message came back before the deadline");
        Clock::time_point exchange_start = Clock::now();
        day = exchange(false);
        longest_exchange = std::max(longest_exchange, nanoseconds(Clock::now() - exchange_start));
        ++exchanges_before_reply;
    }
    nanoseconds time_to_reply = Clock::now() - request_time;

    std::printf("step takes %lld ms; %lld exchanges before the reply, longest took %lld us, reply after %lld ms\n",
        static_cast<long long>(step_duration.count()),
        static_cast<long long>(exchanges_before_reply),
        static_cast<long long>(std::chrono::duration_cast<std::chrono::microseconds>(longest_exchange).count()),
        static_cast<long long>(std::chrono::duration_cast<milliseconds>(time_to_reply).count()));
    require(time_to_reply >= step_duration - milliseconds(50), "the step was not slow, so the test proved nothing");
    require(longest_exchange < longest_acceptable_exchange, "an exchange was blocked by the slow step");

    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

void stop_joins_the_thread_and_starting_twice_is_an_error() {
    constexpr std::chrono::hours step_length{1};
    constexpr milliseconds longest_acceptable_stop{2000};

    start_engine(step_length, 1, nanoseconds(0));

    civsim_engine_config config{nanoseconds(step_length).count(), 1, 0};
    require(civsim_engine_start(&config) == CIVSIM_ENGINE_ERROR, "starting twice was not an error");
    std::printf("second start reported: %s\n", civsim_engine_last_error());
    require(std::strstr(civsim_engine_last_error(), "already started") != nullptr,
        "starting twice did not say the engine is already started");

    Clock::time_point stop_start = Clock::now();
    require_ok(civsim_engine_stop(), "civsim_engine_stop");
    nanoseconds stop_duration = Clock::now() - stop_start;
    std::printf("stop joined the thread in %lld us while it waited for a step one hour away\n",
        static_cast<long long>(std::chrono::duration_cast<std::chrono::microseconds>(stop_duration).count()));
    require(stop_duration < longest_acceptable_stop, "stop did not join the thread promptly");

    require(civsim_engine_stop() == CIVSIM_ENGINE_ERROR, "stopping a stopped engine was not an error");

    start_engine(milliseconds(1), 1, nanoseconds(0));
    require(!exchange(true).has_value(), "the reply came back in the same exchange as the request");
    await_calendar_day();
    require_ok(civsim_engine_stop(), "civsim_engine_stop");
}

const std::map<std::string, void (*)()> TESTS{
    {"calendar_advances_at_the_fixed_step_regardless_of_exchange_frequency",
        calendar_advances_at_the_fixed_step_regardless_of_exchange_frequency},
    {"inbound_message_is_observed_and_answered_in_a_later_exchange",
        inbound_message_is_observed_and_answered_in_a_later_exchange},
    {"slow_step_does_not_block_exchange", slow_step_does_not_block_exchange},
    {"stop_joins_the_thread_and_starting_twice_is_an_error", stop_joins_the_thread_and_starting_twice_is_an_error},
};

}

int main(int argument_count, char** arguments) {
    if (argument_count != 2 || TESTS.find(arguments[1]) == TESTS.end()) {
        std::fprintf(stderr, "usage: civsim_engine_harness <test name>\navailable tests:\n");
        for (const auto& [name, test] : TESTS) {
            std::fprintf(stderr, "  %s\n", name.c_str());
        }
        return 2;
    }
    TESTS.at(arguments[1])();
    std::printf("PASSED: %s\n", arguments[1]);
    return 0;
}
