# runtime - Quarkus Extension Runtime Module

**Artifact:** `quarkus-libpostal`
**Packaging:** JAR

## Purpose

This is the runtime module of the Quarkus libpostal extension. It is the single dependency that application developers add to their `pom.xml` to use libpostal in a Quarkus project. It contains:

- **LibPostal** - The public Java API class with JNI native method declarations
- **NativeLibraryLoader** - Platform-aware extraction and loading of the JNI bridge library from JAR resources
- **LibPostalRecorder** - A Quarkus `@Recorder` that loads the JNI library and initializes libpostal during application startup
- **LibPostalConfig** - Runtime configuration interface exposing `quarkus.libpostal.*` properties
- **Native binaries** - Platform-specific JNI bridge libraries bundled in JAR resources
- **JNI bridge C source** - The C implementation and CMakeLists.txt for building the native bridge
- **Extension metadata** - The `quarkus-extension.yaml` descriptor

## Architecture

```
runtime/
├── pom.xml
├── CMakeLists.txt                                # CMake build for JNI bridge
└── src/main/
    ├── c/
    │   ├── postal4j_jni.c                        # JNI C implementation
    │   └── postal4j_jni.h                        # JNI function declarations
    ├── include/
    │   └── libpostal.h                           # libpostal API header
    ├── java/io/quarkiverse/libpostal/
    │   ├── LibPostal.java                        # Public JNI API
    │   ├── NativeLibraryLoader.java              # Platform-aware native loader
    │   └── quarkus/runtime/
    │       ├── LibPostalRecorder.java            # Startup initialization
    │       └── LibPostalConfig.java              # Runtime configuration
    └── resources/
        ├── META-INF/quarkus-extension.yaml       # Extension descriptor
        └── io/quarkiverse/libpostal/native/      # Platform-specific binaries
            ├── linux/
            │   ├── x86_64/libpostal4j_jni.so
            │   └── aarch64/libpostal4j_jni.so
            ├── osx/
            │   ├── x86_64/libpostal4j_jni.dylib
            │   └── aarch64/libpostal4j_jni.dylib
            └── windows/
                └── x86_64/postal4j_jni.dll
```

## Java API Reference

### LibPostal

All methods are `public static native` and backed by JNI calls to the C bridge library.

#### Initialization

```java
// Initialize with default data directory
LibPostal.setup();

// Initialize with custom data directory
LibPostal.setup("/path/to/libpostal/data");

// Tear down and free resources
LibPostal.teardown();
```

#### Address Parsing

Parses an address string into labeled components (house number, street, city, state, etc.):

```java
// Parse with default options
Map<String, String> components = LibPostal.parseAddress(
    "781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA"
);
// {house_number=781, road=franklin ave, suburb=crown heights, ...}

// Parse with language and country hints
Map<String, String> components = LibPostal.parseAddress(
    "781 Franklin Ave Brooklyn NY", "en", "us"
);
```

#### Address Expansion

Expands an address into normalized variations (abbreviation expansion, transliteration, etc.):

```java
// Expand with default options
String[] expansions = LibPostal.expandAddress("123 Main St Apt 4");
// ["123 main street apartment 4", ...]

// Expand with full control over normalization options
String[] expansions = LibPostal.expandAddress(
    "123 Main St",
    new String[]{"en"},  // languages
    true,   // latinAscii
    true,   // transliterate
    true,   // stripAccents
    true,   // decompose
    true,   // lowercase
    true,   // trimString
    true,   // dropParentheticals
    true,   // replaceNumericHyphens
    true,   // deleteNumericHyphens
    true,   // splitAlphaFromNumeric
    true,   // replaceWordHyphens
    true,   // deleteWordHyphens
    true,   // deleteFinalPeriods
    true,   // deleteAcronymPeriods
    true,   // dropEnglishPossessives
    true,   // deleteApostrophes
    true,   // expandNumex
    true,   // romanNumerals
    LibPostal.ADDRESS_ALL  // address components bitmask
);
```

#### Root Address Expansion

Same as `expandAddress` but uses `libpostal_expand_address_root()` internally:

```java
String[] roots = LibPostal.expandRootAddress("123 Main St");
```

### Address Component Constants

Bitmask constants for the `addressComponents` parameter:

| Constant | Value | Description |
|----------|-------|-------------|
| `ADDRESS_NONE` | `0` | No components |
| `ADDRESS_ANY` | `1` | Any component |
| `ADDRESS_NAME` | `2` | Name/place name |
| `ADDRESS_HOUSE_NUMBER` | `4` | House/building number |
| `ADDRESS_STREET` | `8` | Street name |
| `ADDRESS_UNIT` | `16` | Unit/apartment |
| `ADDRESS_LEVEL` | `32` | Floor/level |
| `ADDRESS_STAIRCASE` | `64` | Staircase |
| `ADDRESS_ENTRANCE` | `128` | Entrance |
| `ADDRESS_CATEGORY` | `256` | Category |
| `ADDRESS_NEAR` | `512` | Near/intersection |
| `ADDRESS_TOPONYM` | `8192` | Toponym |
| `ADDRESS_POSTAL_CODE` | `16384` | Postal code |
| `ADDRESS_PO_BOX` | `32768` | PO Box |
| `ADDRESS_ALL` | `65535` | All components |

## NativeLibraryLoader

The `NativeLibraryLoader` handles platform detection and native library extraction.

### How It Works

1. **Platform detection** - Determines OS (Linux, macOS, Windows) and architecture (x86_64, aarch64) from system properties
2. **Resource path construction** - Maps to `/io/quarkiverse/libpostal/native/{os}/{arch}/{libname}`
3. **Extraction** - Copies the native library from the JAR to a temporary directory
4. **Loading** - Calls `System.load()` with the absolute path to the extracted library
5. **Cleanup** - Registers a shutdown hook to delete the temp directory (non-Windows)

### Thread Safety

Uses the initialization-on-demand holder pattern (`LocalLoader` -> `Holder`) for thread-safe singleton loading. The JVM guarantees that `Holder.INSTANCE` is initialized exactly once, even under concurrent access.

### GraalVM Native Image

For native image builds, the following classes must be initialized at runtime (not build time):
- `NativeLibraryLoader`
- `NativeLibraryLoader$LocalLoader`
- `NativeLibraryLoader$LocalLoader$Holder`
- `LibPostal`

This is handled automatically by the `deployment` module's `LibPostalProcessor`.

## Quarkus Integration

### LibPostalRecorder

A Quarkus `@Recorder` class invoked by the deployment module's build steps at `RUNTIME_INIT` phase. It performs two operations in sequence:

1. **`loadLibrary()`** - Calls `NativeLibraryLoader.load()` to extract and load the platform-specific JNI bridge library
2. **`initializeLibPostal(LibPostalConfig config)`** - Calls `LibPostal.setup()` with an optional custom data directory from configuration

### LibPostalConfig

A Quarkus `@ConfigMapping` interface with `@ConfigRoot(phase = ConfigPhase.RUN_TIME)`:

| Property | Type | Default | Description |
|----------|------|---------|-------------|
| `quarkus.libpostal.data-dir` | `String` | (none) | Path to the libpostal data directory. If not set, libpostal uses its compiled-in default. |

### Extension Descriptor

The `META-INF/quarkus-extension.yaml` causes the extension to appear in the Quarkus startup log:

```
Installed features: [cdi, libpostal, micrometer, rest, rest-jackson, ...]
```

## JNI Bridge (C Source)

The C source files under `src/main/c/` implement the JNI bridge between Java and libpostal.

### JNI Function Name Mangling

All JNI functions follow the standard naming convention matching the Java class `io.quarkiverse.libpostal.LibPostal`:

```
Java_io_quarkiverse_libpostal_LibPostal_<methodName>
```

### Key Implementation Details

**Cached JNI References:** On first use, `initialize()` caches global references to frequently-used Java classes (`HashMap`, `String`, `RuntimeException`) and method IDs. This avoids repeated `FindClass`/`GetMethodID` calls.

**Thread Safety:** Uses a `volatile int initialized` flag checked before each JNI call.

**Memory Management:** All libpostal C results are freed after copying data into Java objects. The `cleanup()` function deletes global JNI references.

### Building the JNI Bridge

Activate the `native-build` profile to compile the C source via CMake:

```bash
mvn clean install -Dnative-build
```

This produces `target/cmake-build/libpostal4j_jni.dylib` (macOS) or `libpostal4j_jni.so` (Linux).

**Requirements:**
- CMake 3.10+
- C compiler (gcc/clang)
- JDK with JNI headers
- libpostal shared library and headers

After building, copy the output to the appropriate platform resource directory:

```bash
# macOS Apple Silicon
cp target/cmake-build/libpostal4j_jni.dylib \
   src/main/resources/io/quarkiverse/libpostal/native/osx/aarch64/

# Linux x86_64
cp target/cmake-build/libpostal4j_jni.so \
   src/main/resources/io/quarkiverse/libpostal/native/linux/x86_64/
```

Then rebuild the module to package the updated binary.

### CMake Configuration

The `CMakeLists.txt` at the module root configures:

- **Library type:** `MODULE` (dynamically loaded plugin, correct for JNI `System.load()`)
- **macOS fix:** Sets `.dylib` extension (CMake defaults MODULE libraries to `.bundle` on macOS)
- **Compiler flags:** `-fvisibility=hidden -fPIC -ffunction-sections -fdata-sections`
- **Linker flags:** `-Wl,-dead_strip` (macOS) or `-Wl,--gc-sections` (Linux)
- **Linking:** Links against system-installed `libpostal`

## How the Extension Links Together

```
┌─────────────────────┐    calls at RUNTIME_INIT    ┌──────────────────────┐
│     deployment      │ ───────────────────────────▶ │      runtime         │
│  LibPostalProcessor │                              │  LibPostalRecorder   │
│  (build steps)      │                              │  LibPostalConfig     │
└─────────────────────┘                              │  NativeLibraryLoader │
                                                     │  LibPostal (JNI)     │
                                                     └──────────────────────┘
```

## Dependencies

- `io.quarkus:quarkus-arc` - CDI / dependency injection support

## Building

```bash
# Build the runtime JAR (uses pre-built native binaries from resources)
mvn clean install

# Build including JNI bridge compilation from C source
mvn clean install -Dnative-build
```
