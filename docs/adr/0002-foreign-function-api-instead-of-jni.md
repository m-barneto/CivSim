# Foreign Function & Memory API instead of JNI

Java reaches the engine through the Foreign Function & Memory API against a plain C interface, not JNI. NeoForge 26.4 runs on Java 25 where the API is final, it shares off-heap buffers without copying (which suits batched exchanges), and a C interface lets the engine be driven by a test harness with no JVM; the MinecraftWarMod project uses the same approach on the same versions on its `phase-5-26.4-vulkan` branch (its `main` is still on NeoForge 21.1 for Minecraft 1.21.1).

## Consequences

- On Java 25 native access is not required, only warned about: without it the JVM prints a restricted-method warning once and the call proceeds. Under `--illegal-native-access=deny`, which the JDK has announced as a future default, loading the engine fails with `IllegalCallerException`.
- The mod's code runs in the named module `civsim` (its mod id), in a module layer NeoForge builds at runtime, so `--enable-native-access` cannot grant it access: `=civsim` is rejected at startup as an unknown module, and the `=ALL-UNNAMED` that the generated dev run arguments already contain does not cover a named module. The dev run also passes `--illegal-native-access=allow` to silence the warning; granting the module access once the JDK denies by default is unsolved.
- Struct layouts are written by hand on both sides, so the library's interface version and struct sizes must be checked when it loads.
