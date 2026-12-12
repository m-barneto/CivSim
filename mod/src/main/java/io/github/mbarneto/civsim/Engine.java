package io.github.mbarneto.civsim;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Engine {
    private static final int EXPECTED_INTERFACE_VERSION = 1;
    private static final String LIBRARY_DIRECTORY_PROPERTY = "civsim.engine.dir";
    private static final String LIBRARY_NAME = "civsim_engine";
    private static final FunctionDescriptor RETURNS_INT = FunctionDescriptor.of(ValueLayout.JAVA_INT);

    private final MethodHandle civilizationCountFunction;

    private Engine(MethodHandle civilizationCountFunction) {
        this.civilizationCountFunction = civilizationCountFunction;
    }

    public static Engine load() {
        Path libraryPath = locateLibrary();
        SymbolLookup library = SymbolLookup.libraryLookup(libraryPath, Arena.global());

        int interfaceVersion = callReturningInt(bind(library, "civsim_engine_interface_version"));
        if (interfaceVersion != EXPECTED_INTERFACE_VERSION) {
            throw new IllegalStateException("CivSim engine library " + libraryPath + " has interface version "
                    + interfaceVersion + ", but this mod requires interface version " + EXPECTED_INTERFACE_VERSION);
        }

        return new Engine(bind(library, "civsim_engine_civilization_count"));
    }

    public int civilizationCount() {
        return callReturningInt(civilizationCountFunction);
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

    private static MethodHandle bind(SymbolLookup library, String functionName) {
        return Linker.nativeLinker().downcallHandle(library.findOrThrow(functionName), RETURNS_INT);
    }

    private static int callReturningInt(MethodHandle function) {
        try {
            return (int) function.invokeExact();
        } catch (Throwable failure) {
            throw new IllegalStateException("Call into the CivSim engine failed", failure);
        }
    }
}
