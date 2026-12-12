# Native C++ engine behind a Java boundary

The simulation engine is written in C++ and owns all simulation state; a Java project in the same repo holds the boundary to Minecraft. We chose compiled code because most Civilizations are far from any player and are simulated without touching Minecraft at all, so the boundary is crossed mainly for what is near a player and the bulk of the work never pays that cost.

## Considered Options

- **Java first, native later if profiling demands it**: rejected. It avoids per-platform binaries and JVM-killing native crashes, but the owner wants compiled simulation logic from the start rather than a rewrite later.

## Consequences

- A native binary must be built and shipped for every supported OS and architecture.
- A crash in the engine takes the whole server down, so the engine must fail fast with its own diagnostics.
- The boundary has to stay coarse: batched exchanges, not a call per Citizen or per block.
