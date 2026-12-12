package io.github.mbarneto.civsim;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

public final class Engine {
    public static final int MESSAGE_CALENDAR_REQUEST = 1;
    public static final int MESSAGE_CALENDAR = 2;

    public static final StructLayout MESSAGE_HEADER_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("kind"),
            ValueLayout.JAVA_INT.withName("payload_size"));
    public static final StructLayout CALENDAR_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_LONG.withName("day"));

    private static final StructLayout CONFIG_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_LONG.withName("step_nanoseconds"),
            ValueLayout.JAVA_LONG.withName("steps_per_day"),
            ValueLayout.JAVA_LONG.withName("artificial_step_delay_nanoseconds"));

    private static final int EXPECTED_INTERFACE_VERSION = 2;
    private static final int STATUS_OK = 0;
    private static final String LIBRARY_DIRECTORY_PROPERTY = "civsim.engine.dir";
    private static final String LIBRARY_NAME = "civsim_engine";
    private static final FunctionDescriptor RETURNS_INT = FunctionDescriptor.of(ValueLayout.JAVA_INT);

    private final MethodHandle civilizationCountFunction;
    private final MethodHandle startFunction;
    private final MethodHandle stopFunction;
    private final MethodHandle exchangeFunction;
    private final MethodHandle lastErrorFunction;

    private Engine(SymbolLookup library) {
        civilizationCountFunction = bind(library, "civsim_engine_civilization_count", RETURNS_INT);
        startFunction = bind(library, "civsim_engine_start",
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        stopFunction = bind(library, "civsim_engine_stop", RETURNS_INT);
        exchangeFunction = bind(library, "civsim_engine_exchange",
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        lastErrorFunction = bind(library, "civsim_engine_last_error", FunctionDescriptor.of(ValueLayout.ADDRESS));
    }

    public static Engine load() {
        Path libraryPath = locateLibrary();
        SymbolLookup library = SymbolLookup.libraryLookup(libraryPath, Arena.global());

        requireMatch(libraryPath, "interface version", EXPECTED_INTERFACE_VERSION,
                callReturningInt(bind(library, "civsim_engine_interface_version", RETURNS_INT)));
        requireSameSize(libraryPath, library, "civsim_engine_config_size", CONFIG_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_message_header_size", MESSAGE_HEADER_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_calendar_message_size", CALENDAR_MESSAGE_LAYOUT);

        return new Engine(library);
    }

    public int civilizationCount() {
        return callReturningInt(civilizationCountFunction);
    }

    public void start(Duration stepLength, long stepsPerDay) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment config = arena.allocate(CONFIG_LAYOUT);
            config.set(ValueLayout.JAVA_LONG, 0, stepLength.toNanos());
            config.set(ValueLayout.JAVA_LONG, 8, stepsPerDay);
            config.set(ValueLayout.JAVA_LONG, 16, 0L);
            requireOk((int) startFunction.invokeExact(config));
        } catch (Throwable failure) {
            throw callFailed(failure);
        }
    }

    public void stop() {
        requireOk(callReturningInt(stopFunction));
    }

    public int exchange(MemorySegment inboundBatch, int inboundBatchSize, MemorySegment outboundBatch,
            MemorySegment outboundBatchSize) {
        try {
            requireOk((int) exchangeFunction.invokeExact(inboundBatch, inboundBatchSize, outboundBatch,
                    Math.toIntExact(outboundBatch.byteSize()), outboundBatchSize));
        } catch (Throwable failure) {
            throw callFailed(failure);
        }
        return outboundBatchSize.get(ValueLayout.JAVA_INT, 0);
    }

    private void requireOk(int status) {
        if (status == STATUS_OK) {
            return;
        }
        String lastError;
        try {
            lastError = ((MemorySegment) lastErrorFunction.invokeExact()).reinterpret(Long.MAX_VALUE).getString(0);
        } catch (Throwable failure) {
            throw callFailed(failure);
        }
        throw new IllegalStateException("CivSim engine reported an error: " + lastError);
    }

    private static void requireSameSize(Path libraryPath, SymbolLookup library, String sizeFunctionName,
            StructLayout layout) {
        requireMatch(libraryPath, sizeFunctionName, Math.toIntExact(layout.byteSize()),
                callReturningInt(bind(library, sizeFunctionName, RETURNS_INT)));
    }

    private static void requireMatch(Path libraryPath, String description, int expected, int actual) {
        if (actual != expected) {
            throw new IllegalStateException("CivSim engine library " + libraryPath + " reports " + description
                    + " " + actual + ", but this mod requires " + expected);
        }
    }

    private static Path locateLibrary() {
        String libraryDirectory = System.getProperty(LIBRARY_DIRECTORY_PROPERTY);
        if (libraryDirectory == null) {
            throw new IllegalStateException("CivSim engine library cannot be located: system property "
                    + LIBRARY_DIRECTORY_PROPERTY + " is not set");
        }
        Path libraryPath = Path.of(libraryDirectory, System.mapLibraryName(LIBRARY_NAME)).toAbsolutePath();
        if (!Files.isRegularFile(libraryPath)) {
            throw new IllegalStateException("CivSim engine library not found at " + libraryPath
                    + " (directory taken from system property " + LIBRARY_DIRECTORY_PROPERTY + ")");
        }
        return libraryPath;
    }

    private static MethodHandle bind(SymbolLookup library, String functionName, FunctionDescriptor descriptor) {
        return Linker.nativeLinker().downcallHandle(library.findOrThrow(functionName), descriptor);
    }

    private static int callReturningInt(MethodHandle function) {
        try {
            return (int) function.invokeExact();
        } catch (Throwable failure) {
            throw callFailed(failure);
        }
    }

    private static IllegalStateException callFailed(Throwable failure) {
        if (failure instanceof IllegalStateException engineError) {
            return engineError;
        }
        return new IllegalStateException("Call into the CivSim engine failed", failure);
    }
}
