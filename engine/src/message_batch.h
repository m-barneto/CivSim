#ifndef CIVSIM_MESSAGE_BATCH_H
#define CIVSIM_MESSAGE_BATCH_H

#include "civsim_engine.h"

#include <cstdint>
#include <vector>

struct MessageBatch {
    std::vector<uint8_t> bytes;

    template <typename Payload>
    void append(int32_t kind, const Payload& payload) {
        static_assert(sizeof(Payload) % 8 == 0);
        civsim_message_header header{kind, static_cast<int32_t>(sizeof(Payload))};
        const uint8_t* header_bytes = reinterpret_cast<const uint8_t*>(&header);
        const uint8_t* payload_bytes = reinterpret_cast<const uint8_t*>(&payload);
        bytes.insert(bytes.end(), header_bytes, header_bytes + sizeof(header));
        bytes.insert(bytes.end(), payload_bytes, payload_bytes + sizeof(Payload));
    }
};

#endif
