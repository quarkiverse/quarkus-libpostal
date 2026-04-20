# deployment - Quarkus Extension Deployment Module

**Artifact:** `quarkus-libpostal-deployment`
**Packaging:** JAR

## Purpose

This is the deployment (build-time) half of the Quarkus libpostal extension. It contains the `@BuildStep` processor that configures the extension for both JVM and GraalVM native image modes. This module is only used at build time and is never included in the runtime classpath.

## Architecture

```
deployment/
├── pom.xml
└── src/main/java/io/quarkiverse/libpostal/quarkus/deployment/
    ├── LibPostalProcessor.java    # Build-step processor
    └── NativeLibraryUtil.java     # Build-time platform detection utility
```

## Components

### LibPostalProcessor

The main build-step processor with three `@BuildStep` methods:

#### 1. `feature()` - Feature Registration

Registers the extension as `"libpostal"` so it appears in the Quarkus startup log:

```
Installed features: [cdi, libpostal, rest, rest-jackson, ...]
```

#### 2. `configureNativeImage()` - Native Image Configuration

**Only runs during native builds** (`@BuildStep(onlyIf = NativeOrNativeSourcesBuild.class)`).

Produces three types of build items:

**A. NativeImageResourceBuildItem** - Includes the correct platform-specific JNI bridge library in the native image. Uses `NativeLibraryUtil` to determine the resource path based on whether it's a container build (assumes Linux x86_64) or a local build (detects current platform).

**B. RuntimeInitializedClassBuildItem** - Defers class initialization to runtime for classes that load native libraries in their static initializers:
- `io.quarkiverse.libpostal.NativeLibraryLoader`
- `io.quarkiverse.libpostal.NativeLibraryLoader$LocalLoader`
- `io.quarkiverse.libpostal.NativeLibraryLoader$LocalLoader$Holder`
- `io.quarkiverse.libpostal.LibPostal`

This is critical because GraalVM by default initializes classes at build time. Classes that call `System.load()` or `System.loadLibrary()` in static initializers would fail during the native image build.

**C. JniRuntimeAccessBuildItem** - Registers Java classes used from native code via `FindClass()`:
- `java.util.HashMap` (constructors, methods, fields)
- `java.lang.String` (constructors, methods, fields)
- `java.lang.RuntimeException` (constructors, methods, fields)

Without this, the JNI C code's `FindClass("java/util/HashMap")` calls would fail in native mode.

#### 3. `loadLibrary()` - Runtime Initialization

Runs at `RUNTIME_INIT` in **both** JVM and native modes:

```java
@BuildStep
@Record(ExecutionTime.RUNTIME_INIT)
void loadLibrary(LibPostalRecorder recorder, LibPostalConfig config) {
    recorder.loadLibrary();
    recorder.initializeLibPostal(config);
}
```

This records bytecode that the Quarkus runtime will execute during application startup to load the JNI bridge and initialize libpostal.

### NativeLibraryUtil

A build-time utility that mirrors `NativeLibraryLoader`'s platform detection logic but is safe to call during Quarkus augmentation (build phase). It does not trigger any class initialization or native library loading.

Contains:
- `OS` enum (LINUX, OSX, WINDOWS) with `getCurrent()` detection
- `Arch` enum (X86_64, AARCH64) with `getCurrent()` detection
- `getNativeResourcePath(OS, Arch)` - Returns the classpath resource path for the given platform

## Dependencies

- `io.quarkus:quarkus-arc-deployment` - Build-time Quarkus infrastructure
- `io.quarkiverse.libpostal:quarkus-libpostal` - The runtime module
- `io.quarkus:quarkus-junit5-internal` (test scope)

## Native Image Build Flow

```
Native Build (-Dnative)
│
├── 1. feature() → FeatureBuildItem("libpostal")
│
├── 2. configureNativeImage()
│   ├── Detect platform (container → Linux x86_64, local → detected)
│   ├── → NativeImageResourceBuildItem (include .so/.dylib in image)
│   ├── → RuntimeInitializedClassBuildItem x4 (defer to runtime)
│   └── → JniRuntimeAccessBuildItem (HashMap, String, RuntimeException)
│
└── 3. loadLibrary() → @Record(RUNTIME_INIT)
    ├── recorder.loadLibrary()         → NativeLibraryLoader.load()
    └── recorder.initializeLibPostal() → LibPostal.setup(dataDir)
```

## Building

```bash
mvn clean install
```

This module is built as part of the standard reactor build. It uses the `quarkus-extension-processor` annotation processor for build item discovery.
