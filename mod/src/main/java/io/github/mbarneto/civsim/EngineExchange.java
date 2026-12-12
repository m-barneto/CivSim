package io.github.mbarneto.civsim;

import com.mojang.logging.LogUtils;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.time.Duration;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

public final class EngineExchange {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Duration STEP_LENGTH = Duration.ofMillis(50);
    private static final long STEPS_PER_DAY = 1200;
    private static final long BATCH_CAPACITY = 64 * 1024;
    private static final long HEADER_SIZE = Engine.MESSAGE_HEADER_LAYOUT.byteSize();
    private static final long NO_DAY_LOGGED = -1;

    private final Engine engine;
    private Arena batchArena;
    private MemorySegment inboundBatch;
    private MemorySegment outboundBatch;
    private MemorySegment outboundBatchSize;
    private long lastLoggedDay;

    public EngineExchange(Engine engine) {
        this.engine = engine;
    }

    public void onServerStarted(ServerStartedEvent event) {
        engine.start(STEP_LENGTH, STEPS_PER_DAY);
        batchArena = Arena.ofConfined();
        inboundBatch = batchArena.allocate(BATCH_CAPACITY, Long.BYTES);
        outboundBatch = batchArena.allocate(BATCH_CAPACITY, Long.BYTES);
        outboundBatchSize = batchArena.allocate(ValueLayout.JAVA_INT);
        lastLoggedDay = NO_DAY_LOGGED;
        LOGGER.info("Engine started: one step every {} ms, {} steps per day", STEP_LENGTH.toMillis(), STEPS_PER_DAY);
    }

    public void onServerTick(ServerTickEvent.Post event) {
        inboundBatch.set(ValueLayout.JAVA_INT, 0, Engine.MESSAGE_CALENDAR_REQUEST);
        inboundBatch.set(ValueLayout.JAVA_INT, Integer.BYTES, 0);
        int receivedSize = engine.exchange(inboundBatch, Math.toIntExact(HEADER_SIZE), outboundBatch,
                outboundBatchSize);

        long offset = 0;
        while (offset < receivedSize) {
            int kind = outboundBatch.get(ValueLayout.JAVA_INT, offset);
            int payloadSize = outboundBatch.get(ValueLayout.JAVA_INT, offset + Integer.BYTES);
            long payloadOffset = offset + HEADER_SIZE;
            if (kind != Engine.MESSAGE_CALENDAR || payloadSize != Engine.CALENDAR_MESSAGE_LAYOUT.byteSize()) {
                throw new IllegalStateException("CivSim engine sent an unknown message of kind " + kind
                        + " with payload size " + payloadSize);
            }
            logDayOnceItChanges(outboundBatch.get(ValueLayout.JAVA_LONG, payloadOffset));
            offset = payloadOffset + payloadSize;
        }
    }

    public void onServerStopped(ServerStoppedEvent event) {
        engine.stop();
        batchArena.close();
        LOGGER.info("Engine stopped on day {}", lastLoggedDay);
    }

    private void logDayOnceItChanges(long day) {
        if (day != lastLoggedDay) {
            lastLoggedDay = day;
            LOGGER.info("Engine calendar: day {}", day);
        }
    }
}
