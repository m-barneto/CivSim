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
    public static final int MESSAGE_FOUND_CIVILIZATION = 3;
    public static final int MESSAGE_LAND_REQUEST = 4;
    public static final int MESSAGE_LAND_CELL = 5;
    public static final int MESSAGE_SET_JOB_CITIZENS = 6;
    public static final int MESSAGE_PLACE_PLOT = 7;
    public static final int MESSAGE_CIVILIZATION_REQUEST = 8;
    public static final int MESSAGE_CIVILIZATION = 9;
    public static final int MESSAGE_GOODS_STOCK = 10;
    public static final int MESSAGE_CITIZEN = 11;
    public static final int MESSAGE_PLOT = 12;
    public static final int MESSAGE_ORDER_REFUSED = 13;
    public static final int MESSAGE_WATCHERS = 14;
    public static final int MESSAGE_WATCHER = 15;
    public static final int MESSAGE_CIVILIZATION_WATCHED = 16;
    public static final int MESSAGE_WATCHED_CITIZEN = 17;
    public static final int MESSAGE_WATCHED_PLOT = 18;
    public static final int MESSAGE_HARVESTED_LAND_CELL = 19;
    public static final int MESSAGE_RULER_TOLD = 20;

    public static final int LAND_CELL_SIZE = 16;

    public static final int RULER_PLAYER = 1;
    public static final int RULER_AI = 2;

    public static final int JOB_WORKER = 0;
    public static final int JOB_GATHER_WOOD = 1;
    public static final int JOB_FARM = 2;

    public static final int TASK_IDLE = 0;
    public static final int TASK_WALKING_TO_TREES = 1;
    public static final int TASK_FELLING_TREE = 2;
    public static final int TASK_CARRYING_WOOD_TO_STOCKPILE = 3;
    public static final int TASK_WALKING_TO_FETCH_WOOD = 4;
    public static final int TASK_CARRYING_WOOD_TO_PLOT = 5;
    public static final int TASK_WALKING_TO_PLOT = 6;
    public static final int TASK_BUILDING = 7;
    public static final int TASK_WALKING_TO_CLEAR_PLOT = 8;
    public static final int TASK_CLEARING_PLOT = 9;
    public static final int TASK_WALKING_TO_CARAVAN = 10;
    public static final int TASK_HAULING_TO_STOCKPILE = 11;
    public static final int TASK_WALKING_TO_SOW = 12;
    public static final int TASK_SOWING = 13;
    public static final int TASK_WALKING_TO_HARVEST = 14;
    public static final int TASK_HARVESTING = 15;

    public static final int STALL_NONE = 0;
    public static final int STALL_LAND_HAS_TOO_FEW_TREES = 1;

    public static final int TOLD_NOWHERE_TO_STORE = 1;

    public static final int REFUSAL_UNKNOWN_CIVILIZATION = 1;
    public static final int REFUSAL_UNKNOWN_JOB = 2;
    public static final int REFUSAL_CITIZEN_COUNT_OUT_OF_RANGE = 3;
    public static final int REFUSAL_PLOT_OVERLAPS_PLOT = 4;
    public static final int REFUSAL_PLOT_OUTSIDE_TERRITORY = 5;
    public static final int REFUSAL_PLOT_IN_RIVAL_TERRITORY = 6;
    public static final int REFUSAL_UNKNOWN_PLOT_KIND = 7;

    public static final int PLOT_KIND_HOUSE = 1;
    public static final int PLOT_KIND_STOCKPILE = 2;
    public static final int PLOT_KIND_FARM = 3;

    public static final int GOODS_NONE = -1;
    public static final int GOODS_HELD_BY_CARAVAN = -1;

    public static final StructLayout MESSAGE_HEADER_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("kind"),
            ValueLayout.JAVA_INT.withName("payload_size"));
    public static final StructLayout CALENDAR_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_LONG.withName("day"));
    public static final StructLayout FOUND_CIVILIZATION_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("x"),
            ValueLayout.JAVA_INT.withName("z"),
            ValueLayout.JAVA_INT.withName("ruler"),
            ValueLayout.JAVA_INT.withName("padding"));
    public static final StructLayout LAND_REQUEST_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("cell_x"),
            ValueLayout.JAVA_INT.withName("cell_z"),
            ValueLayout.JAVA_INT.withName("cells_wide"),
            ValueLayout.JAVA_INT.withName("cells_deep"));
    public static final StructLayout LAND_CELL_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("cell_x"),
            ValueLayout.JAVA_INT.withName("cell_z"),
            ValueLayout.JAVA_INT.withName("biome"),
            ValueLayout.JAVA_INT.withName("ground_height"),
            ValueLayout.JAVA_INT.withName("trees"),
            ValueLayout.JAVA_INT.withName("padding"));
    public static final StructLayout SET_JOB_CITIZENS_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("civilization_id"),
            ValueLayout.JAVA_INT.withName("job"),
            ValueLayout.JAVA_INT.withName("citizen_count"),
            ValueLayout.JAVA_INT.withName("padding"));
    public static final StructLayout PLACE_PLOT_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("civilization_id"),
            ValueLayout.JAVA_INT.withName("x"),
            ValueLayout.JAVA_INT.withName("z"),
            ValueLayout.JAVA_INT.withName("kind"));
    public static final StructLayout CIVILIZATION_REQUEST_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("civilization_id"),
            ValueLayout.JAVA_INT.withName("padding"));
    public static final StructLayout CIVILIZATION_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("civilization_id"),
            ValueLayout.JAVA_INT.withName("settlement_x"),
            ValueLayout.JAVA_INT.withName("settlement_z"),
            ValueLayout.JAVA_INT.withName("land_trees"),
            ValueLayout.JAVA_INT.withName("goods_stock_count"),
            ValueLayout.JAVA_INT.withName("citizen_count"),
            ValueLayout.JAVA_INT.withName("plot_count"),
            ValueLayout.JAVA_INT.withName("is_watched"));
    public static final StructLayout GOODS_STOCK_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("civilization_id"),
            ValueLayout.JAVA_INT.withName("goods_id"),
            ValueLayout.JAVA_INT.withName("amount"),
            ValueLayout.JAVA_INT.withName("held_by"));
    public static final StructLayout CITIZEN_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("civilization_id"),
            ValueLayout.JAVA_INT.withName("citizen_id"),
            ValueLayout.JAVA_DOUBLE.withName("x"),
            ValueLayout.JAVA_DOUBLE.withName("z"),
            ValueLayout.JAVA_INT.withName("job"),
            ValueLayout.JAVA_INT.withName("task"),
            ValueLayout.JAVA_INT.withName("carried_goods_id"),
            ValueLayout.JAVA_INT.withName("carried_amount"));
    public static final StructLayout PLOT_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("civilization_id"),
            ValueLayout.JAVA_INT.withName("plot_id"),
            ValueLayout.JAVA_INT.withName("x"),
            ValueLayout.JAVA_INT.withName("z"),
            ValueLayout.JAVA_INT.withName("wood_delivered"),
            ValueLayout.JAVA_INT.withName("wood_required"),
            ValueLayout.JAVA_INT.withName("labour_done"),
            ValueLayout.JAVA_INT.withName("labour_required"),
            ValueLayout.JAVA_INT.withName("stall_reason"),
            ValueLayout.JAVA_INT.withName("kind"),
            ValueLayout.JAVA_INT.withName("clearing_labour_done"),
            ValueLayout.JAVA_INT.withName("clearing_labour_required"),
            ValueLayout.JAVA_INT.withName("stock_capacity"),
            ValueLayout.JAVA_INT.withName("sowing_labour_done"),
            ValueLayout.JAVA_INT.withName("sowing_labour_required"),
            ValueLayout.JAVA_INT.withName("growing_steps_done"),
            ValueLayout.JAVA_INT.withName("growing_steps_required"),
            ValueLayout.JAVA_INT.withName("grain_harvested"),
            ValueLayout.JAVA_INT.withName("grain_per_harvest"),
            ValueLayout.JAVA_INT.withName("padding"));
    public static final StructLayout ORDER_REFUSED_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("order_kind"),
            ValueLayout.JAVA_INT.withName("civilization_id"),
            ValueLayout.JAVA_INT.withName("reason"),
            ValueLayout.JAVA_INT.withName("padding"));
    public static final StructLayout WATCHERS_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("watcher_count"),
            ValueLayout.JAVA_INT.withName("padding"));
    public static final StructLayout WATCHER_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_DOUBLE.withName("x"),
            ValueLayout.JAVA_DOUBLE.withName("z"));
    public static final StructLayout CIVILIZATION_WATCHED_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("civilization_id"),
            ValueLayout.JAVA_INT.withName("is_watched"));
    public static final StructLayout HARVESTED_LAND_CELL_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("cell_x"),
            ValueLayout.JAVA_INT.withName("cell_z"),
            ValueLayout.JAVA_INT.withName("trees_harvested"),
            ValueLayout.JAVA_INT.withName("padding"));
    public static final StructLayout RULER_TOLD_MESSAGE_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_INT.withName("civilization_id"),
            ValueLayout.JAVA_INT.withName("reason"));

    private static final StructLayout CONFIG_LAYOUT = MemoryLayout.structLayout(
            ValueLayout.JAVA_LONG.withName("step_nanoseconds"),
            ValueLayout.JAVA_LONG.withName("steps_per_day"),
            ValueLayout.JAVA_LONG.withName("artificial_step_delay_nanoseconds"),
            ValueLayout.ADDRESS.withName("data_directory_utf8"),
            ValueLayout.ADDRESS.withName("save_file_utf8"));

    private static final int EXPECTED_INTERFACE_VERSION = 13;
    private static final int STATUS_OK = 0;
    private static final String LIBRARY_DIRECTORY_PROPERTY = "civsim.engine.dir";
    private static final String DATA_DIRECTORY_PROPERTY = "civsim.data.dir";
    private static final String LIBRARY_NAME = "civsim_engine";
    private static final FunctionDescriptor RETURNS_INT = FunctionDescriptor.of(ValueLayout.JAVA_INT);

    private final MethodHandle civilizationCountFunction;
    private final MethodHandle startFunction;
    private final MethodHandle stopFunction;
    private final MethodHandle pauseFunction;
    private final MethodHandle resumeFunction;
    private final MethodHandle setStepNanosecondsFunction;
    private final MethodHandle saveFunction;
    private final MethodHandle exchangeFunction;
    private final MethodHandle lastErrorFunction;

    private Engine(SymbolLookup library) {
        civilizationCountFunction = bind(library, "civsim_engine_civilization_count", RETURNS_INT);
        startFunction = bind(library, "civsim_engine_start",
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        stopFunction = bind(library, "civsim_engine_stop", RETURNS_INT);
        pauseFunction = bind(library, "civsim_engine_pause", RETURNS_INT);
        resumeFunction = bind(library, "civsim_engine_resume", RETURNS_INT);
        setStepNanosecondsFunction = bind(library, "civsim_engine_set_step_nanoseconds",
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG));
        saveFunction = bind(library, "civsim_engine_save", RETURNS_INT);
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
        requireSameSize(libraryPath, library, "civsim_found_civilization_message_size", FOUND_CIVILIZATION_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_land_request_message_size", LAND_REQUEST_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_land_cell_message_size", LAND_CELL_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_set_job_citizens_message_size", SET_JOB_CITIZENS_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_place_plot_message_size", PLACE_PLOT_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_civilization_request_message_size", CIVILIZATION_REQUEST_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_civilization_message_size", CIVILIZATION_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_goods_stock_message_size", GOODS_STOCK_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_citizen_message_size", CITIZEN_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_plot_message_size", PLOT_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_order_refused_message_size", ORDER_REFUSED_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_watchers_message_size", WATCHERS_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_watcher_message_size", WATCHER_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_civilization_watched_message_size", CIVILIZATION_WATCHED_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_harvested_land_cell_message_size", HARVESTED_LAND_CELL_MESSAGE_LAYOUT);
        requireSameSize(libraryPath, library, "civsim_ruler_told_message_size", RULER_TOLD_MESSAGE_LAYOUT);

        return new Engine(library);
    }

    public static int getInt(MemorySegment payload, StructLayout layout, String fieldName) {
        return payload.get(ValueLayout.JAVA_INT, fieldOffset(layout, fieldName));
    }

    public static double getDouble(MemorySegment payload, StructLayout layout, String fieldName) {
        return payload.get(ValueLayout.JAVA_DOUBLE, fieldOffset(layout, fieldName));
    }

    public static void setInt(MemorySegment payload, StructLayout layout, String fieldName, int value) {
        payload.set(ValueLayout.JAVA_INT, fieldOffset(layout, fieldName), value);
    }

    public static void setDouble(MemorySegment payload, StructLayout layout, String fieldName, double value) {
        payload.set(ValueLayout.JAVA_DOUBLE, fieldOffset(layout, fieldName), value);
    }

    public static Path dataDirectory() {
        String dataDirectory = System.getProperty(DATA_DIRECTORY_PROPERTY);
        if (dataDirectory == null) {
            throw new IllegalStateException("CivSim engine data files cannot be located: system property "
                    + DATA_DIRECTORY_PROPERTY + " is not set");
        }
        return Path.of(dataDirectory).toAbsolutePath();
    }

    public int civilizationCount() {
        return callReturningInt(civilizationCountFunction);
    }

    public void start(Duration stepLength, long stepsPerDay, Path saveFile) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment config = arena.allocate(CONFIG_LAYOUT);
            config.set(ValueLayout.JAVA_LONG, fieldOffset(CONFIG_LAYOUT, "step_nanoseconds"), stepLength.toNanos());
            config.set(ValueLayout.JAVA_LONG, fieldOffset(CONFIG_LAYOUT, "steps_per_day"), stepsPerDay);
            config.set(ValueLayout.JAVA_LONG, fieldOffset(CONFIG_LAYOUT, "artificial_step_delay_nanoseconds"), 0L);
            config.set(ValueLayout.ADDRESS, fieldOffset(CONFIG_LAYOUT, "data_directory_utf8"),
                    arena.allocateFrom(dataDirectory().toString()));
            config.set(ValueLayout.ADDRESS, fieldOffset(CONFIG_LAYOUT, "save_file_utf8"),
                    arena.allocateFrom(saveFile.toString()));
            requireOk((int) startFunction.invokeExact(config));
        } catch (Throwable failure) {
            throw callFailed(failure);
        }
    }

    public void stop() {
        requireOk(callReturningInt(stopFunction));
    }

    public void save() {
        requireOk(callReturningInt(saveFunction));
    }

    public void pause() {
        requireOk(callReturningInt(pauseFunction));
    }

    public void resume() {
        requireOk(callReturningInt(resumeFunction));
    }

    public void setStepLength(Duration stepLength) {
        try {
            requireOk((int) setStepNanosecondsFunction.invokeExact(stepLength.toNanos()));
        } catch (Throwable failure) {
            throw callFailed(failure);
        }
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

    private static long fieldOffset(StructLayout layout, String fieldName) {
        return layout.byteOffset(MemoryLayout.PathElement.groupElement(fieldName));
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
