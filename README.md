# Quarkiverse LibPostal

A Quarkus extension providing Java JNI bindings for [libpostal](https://github.com/openvenues/libpostal), the C library for parsing and normalizing street addresses around the world. Works in both JVM and GraalVM native image modes.

**Version:** 1.1.4
**Quarkus:** 3.17.8 (LTS)
**Java:** 21

## Prerequisites

**libpostal must be installed on your system before using this extension.** The extension provides a JNI bridge that calls into the system-installed libpostal library at runtime. It does not bundle libpostal itself.

Install libpostal following the [official instructions](https://github.com/openvenues/libpostal#installation). For example, on macOS:

```bash
brew install libpostal
```

On Ubuntu/Debian:

```bash
git clone https://github.com/openvenues/libpostal
cd libpostal
./bootstrap.sh
./configure
make -j$(nproc)
sudo make install
sudo ldconfig
```

Verify the installation:

```bash
# The shared library should be findable
ls /usr/local/lib/libpostal.* 2>/dev/null || ls /opt/homebrew/lib/libpostal.* 2>/dev/null
```

## Using the Extension in Your Quarkus Project

### 1. Add the Dependency

Add the Quarkus runtime module to your project's `pom.xml`:

```xml
<dependency>
    <groupId>io.quarkiverse.libpostal</groupId>
    <artifactId>quarkus-libpostal</artifactId>
    <version>1.1.4</version>
</dependency>
```

This single dependency includes the Java API, JNI bridge binaries, and Quarkus integration.

### 2. Configure the Data Directory (Optional)

If your libpostal data is in a non-default location, set it in `application.properties`:

```properties
quarkus.libpostal.data-dir=/path/to/libpostal/data
```

If omitted, libpostal uses its compiled-in default data path.

### 3. Use the API

The extension automatically loads the JNI library and initializes libpostal at startup. Use the `LibPostal` class directly:

```java
import io.quarkiverse.libpostal.LibPostal;
import java.util.Map;

// Parse an address into components
Map<String, String> components = LibPostal.parseAddress(
    "781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA"
);
// components = {house_number=781, road=franklin ave, suburb=crown heights,
//               city_district=brooklyn, city=nyc, state=ny,
//               postcode=11216, country=usa}

// Parse with language/country hints
Map<String, String> hinted = LibPostal.parseAddress(
    "781 Franklin Ave Brooklyn NY", "en", "us"
);

// Expand an address into normalized variations
String[] expansions = LibPostal.expandAddress("123 Main St Apt 4");
// expansions = ["123 main street apartment 4", ...]
```

### 4. Native Mode

The extension works with GraalVM native images out of the box. Build your application with:

```bash
mvn package -Dnative
```

The deployment module automatically handles:
- Including the platform-specific JNI bridge library in the native image
- Deferring class initialization to runtime
- Registering JNI-accessible classes (HashMap, String, RuntimeException)

## Building the Project

### Build Core Modules

```bash
mvn clean install
```

This builds the three core modules: `runtime`, `deployment`, and `quarkus-libpostal-rest`, plus integration tests.

### Build the JNI Native Library

The JNI bridge library (`libpostal4j_jni.dylib` / `.so`) must be built from C source using CMake. This is only needed if you're modifying the JNI bridge code or building for a new platform:

```bash
mvn clean install -Dnative-build
```

This activates the native-build profile inside the `runtime` module, which runs CMake to compile `postal4j_jni.c` and link it against the system-installed libpostal.

**Requirements for native library build:**
- CMake 3.10+
- A C compiler (gcc/clang)
- JDK with JNI headers (included in GraalVM JDK 21)
- libpostal development headers and shared library

The built library is output to `runtime/target/cmake-build/libpostal4j_jni.dylib` (macOS) or `libpostal4j_jni.so` (Linux). Copy it to the appropriate platform directory:

```
runtime/src/main/resources/io/quarkiverse/libpostal/native/{os}/{arch}/
```

### Build Everything (Including JNI Compilation)

```bash
mvn clean install -Dnative-build
```

## Quarkus LibPostal REST Application

The `quarkus-libpostal-rest` module is a standalone Quarkus application that exposes libpostal functionality via REST endpoints with health checks and Prometheus metrics.

### Endpoints

| Method | Path | Description |
|--------|------|-------------|
| POST | `/address/parse` | Parse an address into labeled components |
| POST | `/address/expand` | Expand an address into normalized variations |
| POST | `/address/combined` | Parse and expand in a single call |
| GET | `/q/health/ready` | Readiness health check (verifies libpostal is operational) |
| GET | `/q/metrics` | Prometheus metrics |

All POST endpoints accept JSON:

```json
{"address": "781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA"}
```

### Example Responses

**Parse:**
```json
{
  "address": "781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA",
  "components": {
    "house_number": "781",
    "road": "franklin ave",
    "suburb": "crown heights",
    "city_district": "brooklyn",
    "city": "nyc",
    "state": "ny",
    "postcode": "11216",
    "country": "usa"
  }
}
```

**Expand:**
```json
{
  "address": "781 Franklin Ave",
  "expansions": [
    "781 franklin avenue",
    "781 franklin ave"
  ]
}
```

**Combined:**
```json
{
  "address": "781 Franklin Ave Crown Heights Brooklyn NYC NY 11216 USA",
  "components": { "house_number": "781", "road": "franklin ave", "..." : "..." },
  "expansions": ["781 franklin avenue crown heights brooklyn nyc ny 11216 usa", "..."]
}
```

### Running in JVM Mode

```bash
cd quarkus-libpostal-rest
mvn clean package
java -jar target/quarkus-app/quarkus-run.jar
```

Or with Quarkus dev mode:

```bash
mvn quarkus:dev
```

### Building and Running in Native Mode

Requires GraalVM JDK 21 (set as `JAVA_HOME`):

```bash
cd quarkus-libpostal-rest
mvn clean package -Dnative
./target/quarkus-libpostal-rest-1.1.4-runner
```

To also run the native integration tests:

```bash
mvn clean verify -Dnative
```

### Testing

```bash
# JVM tests only
mvn test

# JVM tests + native build + native integration tests
mvn clean verify -Dnative
```

### Metrics

After making requests, Prometheus metrics are available at `/q/metrics`:

- `libpostal_parse_count_total` - Total parse requests
- `libpostal_parse_timer_seconds` - Parse request duration
- `libpostal_expand_count_total` - Total expand requests
- `libpostal_expand_timer_seconds` - Expand request duration
- `libpostal_combined_count_total` - Total combined requests
- `libpostal_combined_timer_seconds` - Combined request duration

## Module Overview

```
quarkus-libpostal-parent/
├── runtime/                 # Java API + JNI bridge + native loader + Quarkus runtime
├── deployment/              # Quarkus build steps + native image config
├── quarkus-libpostal-rest/  # Standalone REST application
└── integration-tests/       # Extension integration tests
```

| Module | Artifact | Description |
|--------|----------|-------------|
| [runtime](runtime/) | `quarkus-libpostal` | The Quarkus extension runtime module. Contains the `LibPostal` Java API, platform-aware `NativeLibraryLoader`, `LibPostalRecorder` for startup initialization, `LibPostalConfig` for `quarkus.libpostal.*` configuration, JNI bridge C source and CMakeLists.txt, and bundled platform-specific native libraries. |
| [deployment](deployment/) | `quarkus-libpostal-deployment` | The Quarkus extension deployment module. Contains `LibPostalProcessor` with build steps for feature registration, native image configuration (JNI class registration, runtime-initialized classes, native library resources), and startup initialization. |
| [quarkus-libpostal-rest](quarkus-libpostal-rest/) | `quarkus-libpostal-rest` | Standalone Quarkus REST application with three POST endpoints for address parsing/expansion, a readiness health check, and Prometheus metrics. |
| [integration-tests](integration-tests/) | `quarkus-libpostal-integration-tests` | Extension-level integration tests that exercise the LibPostal API through GET and POST REST endpoints in both JVM and native modes. |

## Supported Platforms

| OS | Architecture | Library |
|----|-------------|---------|
| Linux | x86_64 | `libpostal4j_jni.so` |
| Linux | aarch64 | `libpostal4j_jni.so` |
| macOS | x86_64 | `libpostal4j_jni.dylib` |
| macOS | aarch64 (Apple Silicon) | `libpostal4j_jni.dylib` |
| Windows | x86_64 | `postal4j_jni.dll` |

## License

This project wraps [libpostal](https://github.com/openvenues/libpostal), which is licensed under the MIT License.
