package io.github.mbarneto.civsim;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

public final class EngineExchange {
    public interface OutboundMessageReceiver {
        void receive(MinecraftServer server, MemorySegment payload);
    }

    private record RegisteredReceiver(long payloadSize, OutboundMessageReceiver receiver) {}

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Duration STEP_LENGTH_AT_NORMAL_SPEED = Duration.ofMillis(50);
    private static final double NORMAL_SPEED = 1;
    private static final long STEPS_PER_DAY = 1200;
    private static final long BATCH_CAPACITY = 64 * 1024;
    private static final long HEADER_SIZE = Engine.MESSAGE_HEADER_LAYOUT.byteSize();
    private static final long NO_DAY_LOGGED = -1;
    private static final int TICKS_PER_SECOND = 20;
    private static final String SAVE_FILE_DIRECTORY = "civsim";
    private static final String SAVE_FILE_NAME = "engine.txt";

    private final Engine engine;
    private final Map<Integer, RegisteredReceiver> receiversByKind = new HashMap<>();
    private Path saveFile;
    private Arena batchArena;
    private MemorySegment inboundBatch;
    private MemorySegment outboundBatch;
    private MemorySegment outboundBatchSize;
    private long queuedInboundSize;
    private long lastLoggedDay;
    private boolean enginePaused;
    private double speed;

    public EngineExchange(Engine engine) {
        this.engine = engine;
        receive(Engine.MESSAGE_CALENDAR, Engine.CALENDAR_MESSAGE_LAYOUT,
                (server, calendar) -> logDayOnceItChanges(calendar.get(ValueLayout.JAVA_LONG, 0)));
    }

    public void receive(int outboundKind, StructLayout payloadLayout, OutboundMessageReceiver receiver) {
        RegisteredReceiver alreadyRegistered = receiversByKind.putIfAbsent(outboundKind,
                new RegisteredReceiver(payloadLayout.byteSize(), receiver));
        if (alreadyRegistered != null) {
            throw new IllegalStateException("Outbound message kind " + outboundKind + " already has a receiver");
        }
    }

    public MemorySegment queue(int inboundKind, StructLayout payloadLayout) {
        MemorySegment payload = queueMessage(inboundKind, payloadLayout.byteSize());
        payload.fill((byte) 0);
        return payload;
    }

    public void start(MinecraftServer server) {
        saveFile = server.getWorldPath(LevelResource.ROOT).resolve(SAVE_FILE_DIRECTORY).resolve(SAVE_FILE_NAME)
                .toAbsolutePath().normalize();
        try {
            Files.createDirectories(saveFile.getParent());
        } catch (IOException failure) {
            throw new UncheckedIOException("The CivSim engine save folder " + saveFile.getParent()
                    + " cannot be created", failure);
        }
        engine.start(STEP_LENGTH_AT_NORMAL_SPEED, STEPS_PER_DAY, saveFile);
        speed = NORMAL_SPEED;
        batchArena = Arena.ofConfined();
        inboundBatch = batchArena.allocate(BATCH_CAPACITY, Long.BYTES);
        outboundBatch = batchArena.allocate(BATCH_CAPACITY, Long.BYTES);
        outboundBatchSize = batchArena.allocate(ValueLayout.JAVA_INT);
        startNextInboundBatch();
        lastLoggedDay = NO_DAY_LOGGED;
        enginePaused = false;
        LOGGER.info("Engine started with save file {}: one step every {} ms, {} steps per day", saveFile,
                STEP_LENGTH_AT_NORMAL_SPEED.toMillis(), STEPS_PER_DAY);
    }

    public void saveWithTheOverworld(LevelEvent.Save event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD
                || !isEngineRunning()) {
            return;
        }
        engine.save();
        LOGGER.info("Engine saved to {} with the Overworld on day {}", saveFile, lastLoggedDay);
    }

    public void setSpeed(double newSpeed) {
        if (!(newSpeed > 0)) {
            throw new IllegalArgumentException("Engine speed must be positive, got " + newSpeed);
        }
        Duration stepLength = Duration.ofNanos(Math.round(STEP_LENGTH_AT_NORMAL_SPEED.toNanos() / newSpeed));
        engine.setStepLength(stepLength);
        speed = newSpeed;
        LOGGER.info("Engine speed set to {}x on day {}: one step every {} ms", newSpeed, lastLoggedDay,
                stepLength.toNanos() / 1_000_000.0);
    }

    public double speed() {
        return speed;
    }

    public long calendarDay() {
        return lastLoggedDay;
    }

    public void onServerTick(ServerTickEvent.Post event) {
        if (enginePaused) {
            engine.resume();
            enginePaused = false;
            LOGGER.info("Engine resumed on day {}: the server ticks again", lastLoggedDay);
        }

        int receivedSize = engine.exchange(inboundBatch, Math.toIntExact(queuedInboundSize), outboundBatch,
                outboundBatchSize);
        startNextInboundBatch();

        long offset = 0;
        while (offset < receivedSize) {
            int kind = outboundBatch.get(ValueLayout.JAVA_INT, offset);
            int payloadSize = outboundBatch.get(ValueLayout.JAVA_INT, offset + Integer.BYTES);
            long payloadOffset = offset + HEADER_SIZE;
            RegisteredReceiver registered = receiversByKind.get(kind);
            if (registered == null || registered.payloadSize() != payloadSize) {
                throw new IllegalStateException("CivSim engine sent a message of kind " + kind
                        + " with payload size " + payloadSize + ", which no part of the mod receives");
            }
            registered.receiver().receive(event.getServer(), outboundBatch.asSlice(payloadOffset, payloadSize));
            offset = payloadOffset + payloadSize;
        }

        if (pausesBeforeItsNextTick(event.getServer())) {
            engine.pause();
            enginePaused = true;
            LOGGER.info("Engine paused on day {}: the server is empty and stops ticking", lastLoggedDay);
        }
    }

    public void onServerStopped(ServerStoppedEvent event) {
        engine.stop();
        batchArena.close();
        inboundBatch = null;
        saveFile = null;
        LOGGER.info("Engine stopped on day {}", lastLoggedDay);
    }

    private boolean isEngineRunning() {
        return inboundBatch != null;
    }

    private void startNextInboundBatch() {
        queuedInboundSize = 0;
        queueMessage(Engine.MESSAGE_CALENDAR_REQUEST, 0);
    }

    private MemorySegment queueMessage(int inboundKind, long payloadSize) {
        if (!isEngineRunning()) {
            throw new IllegalStateException("Message of kind " + inboundKind
                    + " cannot be queued for the CivSim engine: no server is running");
        }
        long payloadOffset = queuedInboundSize + HEADER_SIZE;
        if (payloadOffset + payloadSize > BATCH_CAPACITY) {
            throw new IllegalStateException("Message of kind " + inboundKind + " does not fit the inbound batch: "
                    + queuedInboundSize + " of " + BATCH_CAPACITY + " bytes are already queued for the next exchange");
        }
        inboundBatch.set(ValueLayout.JAVA_INT, queuedInboundSize, inboundKind);
        inboundBatch.set(ValueLayout.JAVA_INT, queuedInboundSize + Integer.BYTES, Math.toIntExact(payloadSize));
        queuedInboundSize = payloadOffset + payloadSize;
        return inboundBatch.asSlice(payloadOffset, payloadSize);
    }

    private static boolean pausesBeforeItsNextTick(MinecraftServer server) {
        int emptyTicksBeforePause = server.pauseWhenEmptySeconds() * TICKS_PER_SECOND;
        return emptyTicksBeforePause > 0
                && server.getPlayerCount() == 0
                && !server.tickRateManager().isSprinting()
                && server.emptyTicks + 1 >= emptyTicksBeforePause;
    }

    private void logDayOnceItChanges(long day) {
        if (day != lastLoggedDay) {
            lastLoggedDay = day;
            LOGGER.info("Engine calendar: day {}", day);
        }
    }
}
