# Foreign Function & Memory API instead of JNI

Java reaches the engine through the Foreign Function & Memory API against a plain C interface, not JNI. NeoForge 26.4 runs on Java 25 where the API is final, it shares off-heap buffers without copying (which suits batched exchanges), and a C interface lets the engine be driven by a test harness with no JVM; the MinecraftWarMod project uses the same approach on the same versions.

## Consequences

- The JVM must be started with `--enable-native-access`, which JNI would not need; getting that flag onto players' launchers and servers is an unsolved distribution problem.
- Struct layouts are written by hand on both sides, so the library's interface version and struct sizes must be checked when it loads.
