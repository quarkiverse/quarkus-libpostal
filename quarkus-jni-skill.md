# Quarkus JNI Extension Skill: From C Header to Native-Compatible Quarkus Module

This document contains all technical knowledge required to take a C header file, build a multi-architecture JNI implementation around it, and package it as a Quarkus extension that works in both JVM and GraalVM native mode -- all within a single Maven multi-module build.

This knowledge is derived from a complete analysis of three real-world projects:
- **opencv-4.9.0**: The OpenCV source with its JNI generation pipeline (C++ headers → Python generator → Java classes + C++ JNI bridge → `libopencv_java490.dylib` + `opencv-490.jar`)
- **opencv** (org.openpnp:opencv:4.9.0-0): Multi-arch packaging of OpenCV JNI binaries into a single Maven artifact with platform-detection-based runtime loading
- **quarkus-opencv** (io.quarkiverse.opencv): Quarkus extension wrapping the OpenPnP artifact for both JVM and GraalVM native mode

---

## Table of Contents

1. [Maven Multi-Module Project Structure](#1-maven-multi-module-project-structure)
2. [Module: native-lib (C/C++ JNI Implementation)](#2-module-native-lib)
3. [Module: java-lib (Java API + Multi-Arch Packaging)](#3-module-java-lib)
4. [Module: quarkus-runtime](#4-module-quarkus-runtime)
5. [Module: quarkus-deployment](#5-module-quarkus-deployment)
6. [Module: integration-tests](#6-module-integration-tests)
7. [Complete Build Workflow](#7-complete-build-workflow)
8. [JNI Implementation Patterns](#8-jni-implementation-patterns)
9. [GraalVM Native Image Considerations](#9-graalvm-native-image-considerations)
10. [Testing Strategy](#10-testing-strategy)
11. [Pitfalls and Troubleshooting](#11-pitfalls-and-troubleshooting)
12. [Reference: OpenCV JNI Architecture](#12-reference-opencv-jni-architecture)

---

## 1. Maven Multi-Module Project Structure

Given a library named `foolib`, the project layout is:

```
foolib-parent/
  pom.xml                               # Parent POM (versions, dependency management, reactor)
  native-lib/
    pom.xml                              # Builds C/C++ JNI shared libraries via cmake-maven-plugin
    src/
      main/
        c/                               # C/C++ JNI implementation source
          foolib_jni.c                   # JNI function implementations
          foolib_jni.h                   # Generated JNI header (from javah/javac -h)
        include/
          foolib.h                       # The original C header file being wrapped
      CMakeLists.txt                     # CMake build for the native library
    docker/
      Dockerfile.linux-x86_64           # Cross-compilation containers
      Dockerfile.linux-aarch64
      Dockerfile.linux-armv7
  java-lib/
    pom.xml                              # Java API + multi-arch native library packaging
    src/
      main/
        java/<groupId>/
          FooLib.java                    # Java classes with native method declarations
          FooLibLoader.java              # Platform detection + native library loading
        resources/<groupId>/foolib/
          linux/
            x86_64/libfoolib_jni.so
            aarch64/libfoolib_jni.so
            armv7/libfoolib_jni.so
          osx/
            x86_64/libfoolib_jni.dylib
            aarch64/libfoolib_jni.dylib
          windows/
            x86_64/foolib_jni.dll
            x86_32/foolib_jni.dll
      test/
        java/<groupId>/
          FooLibTest.java                # Basic JNI functionality tests
  quarkus-runtime/
    pom.xml
    src/main/
      java/<groupId>/quarkus/runtime/
        FooLibRecorder.java              # @Recorder that loads the native library
      resources/META-INF/
        quarkus-extension.yaml           # Extension metadata
  quarkus-deployment/
    pom.xml
    src/
      main/java/<groupId>/quarkus/deployment/
        FooLibProcessor.java             # @BuildStep processor for JVM + native config
        NativeLibraryUtil.java           # Platform detection for build-time resource selection
      test/java/<groupId>/quarkus/test/
        FooLibTest.java                  # @QuarkusUnitTest
        FooLibDevModeTest.java           # @QuarkusDevModeTest
  integration-tests/
    pom.xml
    src/
      main/java/<groupId>/it/
        FooLibResource.java              # JAX-RS resource exercising JNI
      main/resources/
        application.properties
      test/java/<groupId>/it/
        FooLibResourceTest.java          # @QuarkusTest (JVM)
        NativeFooLibResourceIT.java      # @QuarkusIntegrationTest (native)
```

### Parent POM Structure

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <groupId>com.example</groupId>
    <artifactId>foolib-parent</artifactId>
    <version>1.0.0-SNAPSHOT</version>
    <packaging>pom</packaging>

    <properties>
        <maven.compiler.source>11</maven.compiler.source>
        <maven.compiler.target>11</maven.compiler.target>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
        <quarkus.version>3.6.3</quarkus.version>
        <!-- Library name used in native file naming: lib<native.lib.name>.so -->
        <native.lib.name>foolib_jni</native.lib.name>
    </properties>

    <modules>
        <!-- native-lib is built separately or via profile; see section 7 -->
        <module>java-lib</module>
        <module>quarkus-runtime</module>
        <module>quarkus-deployment</module>
    </modules>

    <profiles>
        <profile>
            <id>integration-tests</id>
            <activation>
                <property>
                    <name>integration-tests</name>
                </property>
            </activation>
            <modules>
                <module>integration-tests</module>
            </modules>
        </profile>
        <profile>
            <id>native-build</id>
            <activation>
                <property>
                    <name>native-build</name>
                </property>
            </activation>
            <modules>
                <module>native-lib</module>
            </modules>
        </profile>
    </profiles>

    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>io.quarkus</groupId>
                <artifactId>quarkus-bom</artifactId>
                <version>${quarkus.version}</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
            <dependency>
                <groupId>${project.groupId}</groupId>
                <artifactId>foolib-java</artifactId>
                <version>${project.version}</version>
            </dependency>
            <dependency>
                <groupId>${project.groupId}</groupId>
                <artifactId>foolib-quarkus</artifactId>
                <version>${project.version}</version>
            </dependency>
        </dependencies>
    </dependencyManagement>
</project>
```

---

## 2. Module: native-lib

This module compiles C/C++ JNI implementation code against the original C header file and the JNI-generated header to produce platform-specific shared libraries (`.so`, `.dylib`, `.dll`).

### 2.1 Workflow: From C Header to JNI

The process has three stages:

**Stage A: Write Java classes with `native` method declarations**

Start by designing the Java API that maps to the C header functions. Each C function becomes a `private static native` method in a Java class. See [Section 8](#8-jni-implementation-patterns) for the mapping rules.

**Stage B: Generate JNI header from Java classes**

```bash
# Modern approach (Java 9+): compile with -h flag to generate JNI headers
javac -h target/jni-headers -d target/classes src/main/java/com/example/FooLib.java

# Legacy approach (Java 8): use javah
javah -d target/jni-headers -classpath target/classes com.example.FooLib
```

This produces a header file like `com_example_FooLib.h` containing JNI function signatures:

```c
/* DO NOT EDIT THIS FILE - it is machine generated */
#include <jni.h>

#ifndef _Included_com_example_FooLib
#define _Included_com_example_FooLib
#ifdef __cplusplus
extern "C" {
#endif

JNIEXPORT jint JNICALL Java_com_example_FooLib_nativeAdd
  (JNIEnv *, jclass, jint, jint);

JNIEXPORT jlong JNICALL Java_com_example_FooLib_nativeCreate
  (JNIEnv *, jclass);

JNIEXPORT void JNICALL Java_com_example_FooLib_nativeDestroy
  (JNIEnv *, jclass, jlong);

#ifdef __cplusplus
}
#endif
#endif
```

**Stage C: Implement the JNI functions in C/C++**

Write `foolib_jni.c` that includes both the JNI-generated header and the original C library header, then implements each `JNIEXPORT` function by delegating to the C library.

### 2.2 CMakeLists.txt

The CMake configuration must handle platform-specific library types. On macOS, Java requires `.dylib` extension (not `.so`), and the library must be built as a MODULE (bundle) rather than SHARED unless building a "fat" library with all dependencies statically linked.

This pattern is directly derived from the actual OpenCV 4.9.0 build at `opencv-4.9.0/modules/java/jni/CMakeLists.txt`.

```cmake
cmake_minimum_required(VERSION 3.10)
project(foolib_jni C CXX)

# Find JNI headers (sets JNI_INCLUDE_DIRS)
# On macOS with SDKMAN: e.g., ~/.sdkman/candidates/java/21.0.10-graal/include
# Also includes platform subdir: .../include/darwin or .../include/linux
find_package(JNI REQUIRED)
include_directories(${JNI_INCLUDE_DIRS})

# Include the original library headers
include_directories(${CMAKE_SOURCE_DIR}/src/main/include)

# --- Library type selection ---
# MODULE = dynamically loaded plugin (macOS: -bundle flag, cannot be linked against)
# SHARED = standard shared library (can be linked against by other libraries)
#
# For JNI: MODULE is correct because Java loads via System.load(), never links at compile time.
# Exception: BUILD_FAT_JAVA_LIB mode where all dependencies are statically linked in,
# in which case SHARED is used so other native code could potentially link against it.

set(__type MODULE)
if(BUILD_FAT_JAVA_LIB)
    # Fat lib: statically link ALL dependencies into single self-contained .so/.dylib
    set(__type SHARED)
elseif(APPLE)
    # macOS Java requires .dylib extension; CMake MODULE defaults to .so on some configs
    set(CMAKE_SHARED_MODULE_SUFFIX ".dylib")
endif()

add_library(foolib_jni ${__type}
    src/main/c/foolib_jni.c
    src/main/c/common.c          # JNI utility functions (exception handling, etc.)
    src/main/c/converters.c      # Type converters if needed
)

# --- Linking against the original C library ---

# Option A: System-installed library
# target_link_libraries(foolib_jni foolib)

# Option B: Static linking (PREFERRED for portable JARs)
# Build upstream with -DBUILD_SHARED_LIBS=OFF, then link statically:
# target_link_libraries(foolib_jni ${CMAKE_SOURCE_DIR}/lib/libfoolib.a)

# Option C: Build upstream library as part of this build (best for reproducibility)
# add_subdirectory(upstream-foolib)
# target_link_libraries(foolib_jni foolib_static)

# Option D: Fat Java lib (like OpenCV BUILD_FAT_JAVA_LIB)
# Link ALL upstream static libraries into a single self-contained shared library:
# target_link_libraries(foolib_jni
#     -Wl,--whole-archive  # Linux: force include all symbols from static libs
#     ${STATIC_LIBS}
#     -Wl,--no-whole-archive
# )

# --- Output naming ---
set_target_properties(foolib_jni PROPERTIES
    OUTPUT_NAME "foolib_jni"
    DEFINE_SYMBOL CVAPI_EXPORTS   # Symbol visibility control
)

# --- Compiler flags (derived from OpenCV 4.9.0 build) ---
target_compile_options(foolib_jni PRIVATE
    -fvisibility=hidden          # Hide all symbols by default; only JNIEXPORT is visible
    -fvisibility-inlines-hidden  # Hide inline function symbols
    -fPIC                        # Position-independent code (required for shared libraries)
    -ffunction-sections          # Enable linker garbage collection of unused functions
    -fdata-sections              # Enable linker garbage collection of unused data
)

# Platform-specific linker flags
if(APPLE)
    target_link_options(foolib_jni PRIVATE
        -Wl,-dead_strip            # Remove unreferenced code (macOS equivalent of --gc-sections)
    )
else()
    target_link_options(foolib_jni PRIVATE
        -Wl,--gc-sections          # Remove unreferenced code sections
    )
endif()
```

### 2.2.1 Fat Library Build (Self-Contained)

For maximum portability, build a "fat" library that statically links all dependencies. This is the approach OpenCV uses with `BUILD_FAT_JAVA_LIB=ON`:

```bash
# Step 1: Build the upstream library as static
cd upstream-foolib && mkdir build && cd build
cmake -DBUILD_SHARED_LIBS=OFF -DCMAKE_POSITION_INDEPENDENT_CODE=ON ..
make -j$(nproc)

# Step 2: Build the JNI bridge, linking statically against the upstream library
cd ../../native-lib && mkdir build && cd build
cmake -DBUILD_FAT_JAVA_LIB=ON \
      -DFOOLIB_STATIC_LIB=../upstream-foolib/build/libfoolib.a ..
make -j$(nproc)
```

The result is a single `.so`/`.dylib` with zero external dependencies beyond libc and the system JNI runtime.

### 2.3 Cross-Compilation for Multiple Architectures

The multi-arch build uses Docker containers for Linux targets and native builds for macOS/Windows.

**Critical CMake flags (derived from OpenCV 4.9.0 build system):**

```bash
# All platforms: static-link dependencies so the .so/.dylib is self-contained
cmake -DBUILD_SHARED_LIBS=OFF ..

# Fat Java lib: link ALL dependencies statically into a single JNI library
cmake -DBUILD_SHARED_LIBS=OFF -DBUILD_FAT_JAVA_LIB=ON ..

# macOS x86_64 (Intel):
cmake -DCMAKE_OSX_ARCHITECTURES=x86_64 -DCMAKE_C_FLAGS=-m64 -DCMAKE_CXX_FLAGS=-m64 ..

# macOS aarch64 (Apple Silicon):
cmake -DCMAKE_OSX_ARCHITECTURES=arm64 -DCMAKE_APPLE_SILICON_PROCESSOR=arm64 \
      -DCMAKE_CXX_STANDARD=17 ..

# Linux ARMv7 (inside ARM container):
cmake -DCMAKE_C_FLAGS="-march=armv7-a" ..

# Linux aarch64 (inside ARM64 container):
cmake ..   # Architecture is implicit when running in native ARM64 container
```

**The `BUILD_FAT_JAVA_LIB` strategy:** When enabled, the resulting JNI shared library contains ALL native code statically linked, making it completely self-contained with zero external native dependencies. This is the approach used by OpenCV's CI/CD pipeline (see `opencv-4.9.0/.github/workflows/build.yml`). The alternative is to build the JNI bridge as a MODULE that dynamically links to separate library `.dylib`/`.so` files (which is the default local development build mode).

**Dockerfile for Linux x86_64 cross-compilation:**

```dockerfile
FROM ubuntu:20.04
RUN apt-get update && apt-get install -y \
    build-essential cmake openjdk-11-jdk-headless
WORKDIR /build
COPY . .
RUN mkdir -p build && cd build && \
    cmake -DBUILD_SHARED_LIBS=OFF .. && \
    make -j$(nproc)
```

**Dockerfile for Linux aarch64 (used with `docker buildx` or QEMU):**

```dockerfile
FROM arm64v8/ubuntu:20.04
RUN apt-get update && apt-get install -y \
    build-essential cmake openjdk-11-jdk-headless
WORKDIR /build
COPY . .
RUN mkdir -p build && cd build && \
    cmake -DBUILD_SHARED_LIBS=OFF .. && \
    make -j$(nproc)
```

**Build with emulation:**

```bash
# Enable QEMU for cross-architecture Docker builds
docker run --privileged --rm tonistiigi/binfmt --install all

# Build for Linux aarch64
docker buildx build --platform linux/arm64 -f docker/Dockerfile.linux-aarch64 -o out/ .

# Build for Linux armv7
docker buildx build --platform linux/arm/v7 -f docker/Dockerfile.linux-armv7 -o out/ .
```

### 2.4 Maven POM for native-lib (Optional - for automated builds)

If using `cmake-maven-plugin` or `maven-antrun-plugin` to drive CMake from Maven:

```xml
<project>
    <parent>
        <groupId>com.example</groupId>
        <artifactId>foolib-parent</artifactId>
        <version>1.0.0-SNAPSHOT</version>
    </parent>
    <artifactId>foolib-native</artifactId>
    <packaging>pom</packaging>

    <build>
        <plugins>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-antrun-plugin</artifactId>
                <version>3.1.0</version>
                <executions>
                    <execution>
                        <id>cmake-build</id>
                        <phase>compile</phase>
                        <configuration>
                            <target>
                                <mkdir dir="${project.build.directory}/cmake-build"/>
                                <exec executable="cmake" dir="${project.build.directory}/cmake-build"
                                      failonerror="true">
                                    <arg value="-DBUILD_SHARED_LIBS=OFF"/>
                                    <arg value="${project.basedir}"/>
                                </exec>
                                <exec executable="make" dir="${project.build.directory}/cmake-build"
                                      failonerror="true">
                                    <arg value="-j8"/>
                                </exec>
                            </target>
                        </configuration>
                        <goals><goal>run</goal></goals>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
</project>
```

Alternatively, native builds can be driven entirely by CI/CD (GitHub Actions, Jenkins) scripts that run CMake directly and copy results into the `java-lib` resources directory before the Maven build.

---

## 3. Module: java-lib

This module contains the Java API classes with `native` method declarations and packages pre-built native libraries for all target platforms into a single JAR.

### 3.1 POM

The java-lib module can use either standard `jar` packaging or `bundle` packaging (for OSGi compatibility). The OpenPnP opencv project uses `bundle` packaging via the Felix Maven Bundle Plugin, which produces an OSGi-compliant JAR with exported packages.

```xml
<project>
    <parent>
        <groupId>com.example</groupId>
        <artifactId>foolib-parent</artifactId>
        <version>1.0.0-SNAPSHOT</version>
    </parent>

    <artifactId>foolib-java</artifactId>
    <!-- Use 'bundle' for OSGi compatibility, or 'jar' for standard packaging -->
    <packaging>jar</packaging>

    <dependencies>
        <dependency>
            <groupId>junit</groupId>
            <artifactId>junit</artifactId>
            <version>4.13.2</version>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-compiler-plugin</artifactId>
                <version>3.11.0</version>
                <configuration>
                    <source>${maven.compiler.source}</source>
                    <target>${maven.compiler.target}</target>
                </configuration>
            </plugin>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-surefire-plugin</artifactId>
                <version>3.2.2</version>
            </plugin>
        </plugins>
    </build>
</project>
```

**If incorporating pre-built Java classes** (e.g., from an upstream project's JAR), use `maven-antrun-plugin` to extract them into `target/classes` during the `generate-sources` phase, as the OpenPnP project does with `upstream/opencv-490.jar`:

```xml
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-antrun-plugin</artifactId>
    <executions>
        <execution>
            <id>extract-upstream-classes</id>
            <phase>generate-sources</phase>
            <configuration>
                <target>
                    <!-- Extract compiled classes from upstream JAR -->
                    <unjar src="${project.basedir}/upstream/foolib-api.jar"
                           dest="${project.build.directory}/classes">
                        <patternset><include name="**/*.class"/></patternset>
                    </unjar>
                    <!-- Extract sources for source JAR -->
                    <unjar src="${project.basedir}/upstream/foolib-api.jar"
                           dest="${project.build.directory}/upstream-sources">
                        <patternset><include name="**/*.java"/></patternset>
                    </unjar>
                </target>
            </configuration>
            <goals><goal>run</goal></goals>
        </execution>
    </executions>
</plugin>
```

### 3.2 Native Library Resource Directory Structure

Native libraries must be placed in a consistent, predictable directory structure under `src/main/resources`. The resource path encodes the OS, architecture, and library filename:

```
src/main/resources/<groupId-as-path>/foolib/
  linux/
    x86_64/libfoolib_jni.so
    aarch64/libfoolib_jni.so
    armv7/libfoolib_jni.so
  osx/
    x86_64/libfoolib_jni.dylib
    aarch64/libfoolib_jni.dylib
  windows/
    x86_64/foolib_jni.dll
    x86_32/foolib_jni.dll
```

**Library naming conventions by platform:**

| Platform | Prefix | Extension | Example |
|----------|--------|-----------|---------|
| Linux | `lib` | `.so` | `libfoolib_jni.so` |
| macOS | `lib` | `.dylib` | `libfoolib_jni.dylib` |
| Windows | (none) | `.dll` | `foolib_jni.dll` |

### 3.3 Platform Detection and Library Loading

This is the most critical Java class. It detects the current OS and CPU architecture, extracts the correct native library from the JAR to a temporary file, and loads it via `System.load()`.

The implementation uses the **initialization-on-demand holder idiom** for thread-safe singleton loading. This is the actual pattern used by OpenCV's `nu.pattern.OpenCV` class.

**IMPORTANT for Quarkus native mode:** The inner holder classes (`LocalLoader`, `LocalLoader$Holder`) have static initializers that load native code. They MUST be registered as `RuntimeInitializedClassBuildItem` in the Quarkus deployment module. See Section 5.2.

```java
package com.example;

import java.io.*;
import java.nio.file.*;
import java.util.logging.Logger;

public class FooLibLoader {

    private static final Logger logger = Logger.getLogger(FooLibLoader.class.getName());

    /**
     * The native library name as used by System.loadLibrary() -- without prefix/suffix.
     * This must match the library built by CMake.
     */
    public static final String NATIVE_LIBRARY_NAME = "foolib_jni";

    // --- OS Detection ---
    public enum OS {
        LINUX("linux"),
        OSX("osx"),
        WINDOWS("windows");

        private final String resourceDir;

        OS(String resourceDir) {
            this.resourceDir = resourceDir;
        }

        public static OS getCurrent() {
            String osName = System.getProperty("os.name").toLowerCase();
            if (osName.contains("linux")) return LINUX;
            if (osName.contains("mac")) return OSX;
            if (osName.contains("windows")) return WINDOWS;
            throw new UnsupportedOperationException("Unsupported OS: " + osName);
        }
    }

    // --- Architecture Detection ---
    public enum Arch {
        X86_32("x86_32", "i386", "i686", "x86"),
        X86_64("x86_64", "amd64", "x86_64"),
        ARMV7("armv7", "arm"),
        AARCH64("aarch64", "aarch64", "arm64");

        private final String resourceDir;
        private final String[] patterns;

        Arch(String resourceDir, String... patterns) {
            this.resourceDir = resourceDir;
            this.patterns = patterns;
        }

        public static Arch getCurrent() {
            String osArch = System.getProperty("os.arch").toLowerCase();
            for (Arch arch : values()) {
                for (String pattern : arch.patterns) {
                    if (osArch.equals(pattern)) return arch;
                }
            }
            throw new UnsupportedOperationException("Unsupported architecture: " + osArch);
        }
    }

    // --- Initialization-on-Demand Holder Pattern ---
    // This pattern guarantees thread-safe, single-execution loading.
    // The inner class is only initialized when loadLocally() is first called.
    //
    // CRITICAL: For Quarkus native mode, register these inner classes as
    // RuntimeInitializedClassBuildItem:
    //   - "com.example.FooLibLoader$LocalLoader"
    //   - "com.example.FooLibLoader$LocalLoader$Holder"

    private static class LocalLoader {

        // Holder idiom: JVM guarantees this executes exactly once, thread-safe
        private static class Holder {
            private static final LocalLoader INSTANCE = new LocalLoader();
        }

        static LocalLoader getInstance() {
            return Holder.INSTANCE;
        }

        // Constructor performs the actual loading
        LocalLoader() {
            try {
                Path nativeLib = extractNativeBinary();
                // System.load(absolutePath) is preferred over System.loadLibrary(name)
                // because it does not depend on java.library.path and works correctly
                // across classloaders (important for Quarkus dev mode hot-reload)
                System.load(nativeLib.toAbsolutePath().toString());
                logger.info("Loaded native library: " + nativeLib);
            } catch (IOException e) {
                throw new RuntimeException("Failed to load native library", e);
            }
        }
    }

    /**
     * Loads the native library by extracting from JAR resources to a temp file.
     * Safe to call multiple times; only loads once per classloader.
     * Uses System.load(absolutePath) for classloader-safe loading.
     */
    public static void loadLocally() {
        LocalLoader.getInstance();
    }

    /**
     * Returns the classpath resource path for the native library on the current platform.
     */
    public static String getNativeResourcePath() {
        return getNativeResourcePath(OS.getCurrent(), Arch.getCurrent());
    }

    /**
     * Returns the classpath resource path for the native library on the specified platform.
     */
    public static String getNativeResourcePath(OS os, Arch arch) {
        String libName;
        switch (os) {
            case LINUX:
                libName = "lib" + NATIVE_LIBRARY_NAME + ".so";
                break;
            case OSX:
                libName = "lib" + NATIVE_LIBRARY_NAME + ".dylib";
                break;
            case WINDOWS:
                libName = NATIVE_LIBRARY_NAME + ".dll";
                break;
            default:
                throw new UnsupportedOperationException("Unsupported OS: " + os);
        }
        // Example: /com/example/foolib/linux/x86_64/libfoolib_jni.so
        return "/com/example/foolib/" + os.resourceDir + "/" + arch.resourceDir + "/" + libName;
    }

    private static Path extractNativeBinary() throws IOException {
        String resourcePath = getNativeResourcePath();
        try (InputStream is = FooLibLoader.class.getResourceAsStream(resourcePath)) {
            if (is == null) {
                throw new FileNotFoundException("Native library not found in JAR: " + resourcePath);
            }

            // Create temp directory with auto-cleanup
            // On Windows, use deleteOldInstancesOnStart instead of deleteOnExit
            // because file locks prevent deletion during shutdown
            Path tempDir = Files.createTempDirectory("foolib_");
            if (!System.getProperty("os.name").toLowerCase().contains("windows")) {
                Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                    try {
                        Files.walk(tempDir)
                            .sorted(java.util.Comparator.reverseOrder())
                            .map(Path::toFile)
                            .forEach(File::delete);
                    } catch (IOException ignored) {}
                }));
            }

            // Preserve original filename (required for some platforms)
            String fileName = resourcePath.substring(resourcePath.lastIndexOf('/') + 1);
            Path tempFile = tempDir.resolve(fileName);
            Files.copy(is, tempFile, StandardCopyOption.REPLACE_EXISTING);

            return tempFile;
        }
    }
}
```

### 3.4 Java API Class with Native Methods

```java
package com.example;

/**
 * Java API wrapping the native foolib library via JNI.
 *
 * Every public method delegates to a private static native method.
 * Native methods pass object references as long (pointer addresses)
 * and scalar values directly.
 */
public class FooLib {

    // Ensure native library is loaded before any native method is called.
    static {
        FooLibLoader.loadLocally();
    }

    // --- Native method declarations ---
    // These MUST match the JNI-generated header signatures exactly.

    private static native long nativeCreate();
    private static native void nativeDestroy(long handle);
    private static native int nativeProcess(long handle, byte[] input, int inputLen,
                                             byte[] output, int outputLen);
    private static native String nativeGetVersion();

    // --- Public Java API ---

    private long nativeHandle;

    public FooLib() {
        this.nativeHandle = nativeCreate();
        if (this.nativeHandle == 0) {
            throw new RuntimeException("Failed to create native FooLib instance");
        }
    }

    public byte[] process(byte[] input) {
        byte[] output = new byte[input.length * 2]; // size depends on library semantics
        int resultLen = nativeProcess(nativeHandle, input, input.length, output, output.length);
        byte[] result = new byte[resultLen];
        System.arraycopy(output, 0, result, 0, resultLen);
        return result;
    }

    public static String getVersion() {
        return nativeGetVersion();
    }

    @Override
    protected void finalize() throws Throwable {
        if (nativeHandle != 0) {
            nativeDestroy(nativeHandle);
            nativeHandle = 0;
        }
        super.finalize();
    }
}
```

### 3.5 JNI Calling Conventions

When designing the Java native methods:

| C Type | JNI Type | Java Type | Notes |
|--------|----------|-----------|-------|
| `int` | `jint` | `int` | Direct mapping |
| `long` | `jlong` | `long` | Use for opaque handles (pointers) |
| `float` | `jfloat` | `float` | Direct mapping |
| `double` | `jdouble` | `double` | Direct mapping |
| `const char*` | `jstring` | `String` | JNI handles UTF conversion |
| `void*` / pointers | `jlong` | `long` | Cast pointer to jlong |
| `uint8_t*` (buffer) | `jbyteArray` | `byte[]` | Copy semantics via `Get/SetByteArrayRegion` |
| `int*` (array) | `jintArray` | `int[]` | Copy semantics via `Get/SetIntArrayRegion` |
| `struct` (opaque) | `jlong` | `long` | Return handle, access via getter natives |
| `bool` | `jboolean` | `boolean` | JNI_TRUE / JNI_FALSE |

**Key rules:**

- All `static native` methods receive `JNIEnv*` and `jclass` as first two parameters.
- Instance `native` methods receive `JNIEnv*` and `jobject` (the `this` reference).
- Opaque C structs are best represented as `long` handles (pointer cast to `jlong`).
- Methods are numbered with suffixes (`_0`, `_1`, etc.) when mapping overloaded C functions with different parameter counts.

---

## 4. Module: quarkus-runtime

The runtime module provides the code that ships in final applications. It must be minimal.

### 4.1 POM

```xml
<project>
    <parent>
        <groupId>com.example</groupId>
        <artifactId>foolib-parent</artifactId>
        <version>1.0.0-SNAPSHOT</version>
    </parent>

    <artifactId>foolib-quarkus</artifactId>

    <dependencies>
        <dependency>
            <groupId>io.quarkus</groupId>
            <artifactId>quarkus-arc</artifactId>
        </dependency>
        <dependency>
            <groupId>com.example</groupId>
            <artifactId>foolib-java</artifactId>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>io.quarkus</groupId>
                <artifactId>quarkus-extension-maven-plugin</artifactId>
                <version>${quarkus.version}</version>
                <executions>
                    <execution>
                        <goals>
                            <goal>extension-descriptor</goal>
                        </goals>
                        <phase>compile</phase>
                        <configuration>
                            <!-- Links this runtime module to its deployment module -->
                            <deployment>${project.groupId}:${project.artifactId}-deployment:${project.version}</deployment>
                        </configuration>
                    </execution>
                </executions>
            </plugin>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-compiler-plugin</artifactId>
                <version>3.11.0</version>
                <configuration>
                    <annotationProcessorPaths>
                        <path>
                            <groupId>io.quarkus</groupId>
                            <artifactId>quarkus-extension-processor</artifactId>
                            <version>${quarkus.version}</version>
                        </path>
                    </annotationProcessorPaths>
                </configuration>
            </plugin>
        </plugins>
    </build>
</project>
```

### 4.2 Recorder Class

```java
package com.example.quarkus.runtime;

import com.example.FooLibLoader;
import io.quarkus.runtime.annotations.Recorder;

/**
 * Quarkus recorder that loads the native library during application startup.
 * Called by the deployment processor at RUNTIME_INIT phase.
 */
@Recorder
public class FooLibRecorder {

    public void loadLibrary() {
        FooLibLoader.loadLocally();
    }
}
```

**Why `@Recorder`:** Quarkus uses bytecode recording to generate static initialization code. At build time, the deployment module "records" calls to the recorder's methods. At runtime, the generated bytecode replays those calls. This ensures the native library is loaded before any application code runs.

### 4.3 Extension Metadata

File: `src/main/resources/META-INF/quarkus-extension.yaml`

```yaml
name: FooLib
metadata:
  keywords:
    - foolib
    - jni
    - native
  categories:
    - "miscellaneous"
```

This metadata is used by the Quarkus extension registry and tooling (code.quarkus.io). It has no effect on JNI behavior.

---

## 5. Module: quarkus-deployment

This module contains build-time processing logic. It is the most critical module for making JNI work in both JVM and native modes. **It is never included in the final application classpath.**

### 5.1 POM

```xml
<project>
    <parent>
        <groupId>com.example</groupId>
        <artifactId>foolib-parent</artifactId>
        <version>1.0.0-SNAPSHOT</version>
    </parent>

    <artifactId>foolib-quarkus-deployment</artifactId>

    <dependencies>
        <!-- Build-time Quarkus infrastructure -->
        <dependency>
            <groupId>io.quarkus</groupId>
            <artifactId>quarkus-arc-deployment</artifactId>
        </dependency>
        <!-- Our runtime module (access its classes at build time) -->
        <dependency>
            <groupId>com.example</groupId>
            <artifactId>foolib-quarkus</artifactId>
        </dependency>

        <!-- Test dependencies -->
        <dependency>
            <groupId>io.quarkus</groupId>
            <artifactId>quarkus-junit5-internal</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>io.quarkus</groupId>
            <artifactId>quarkus-resteasy</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>io.rest-assured</groupId>
            <artifactId>rest-assured</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-compiler-plugin</artifactId>
                <version>3.11.0</version>
                <configuration>
                    <annotationProcessorPaths>
                        <path>
                            <groupId>io.quarkus</groupId>
                            <artifactId>quarkus-extension-processor</artifactId>
                            <version>${quarkus.version}</version>
                        </path>
                    </annotationProcessorPaths>
                </configuration>
            </plugin>
        </plugins>
    </build>
</project>
```

### 5.2 Build Step Processor

This is the core class that configures Quarkus for JNI in both JVM and native modes.

```java
package com.example.quarkus.deployment;

import com.example.quarkus.runtime.FooLibRecorder;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.Record;
import io.quarkus.deployment.annotations.ExecutionTime;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.RuntimeInitializedClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.JniRuntimeAccessBuildItem;
import io.quarkus.deployment.pkg.NativeConfig;
import io.quarkus.deployment.pkg.builditem.NativeImageRunnerBuildItem;
import io.quarkus.deployment.pkg.steps.NativeOrNativeSourcesBuild;

import java.util.Arrays;

public class FooLibProcessor {

    private static final String FEATURE = "foolib";

    /**
     * Build Step 1: Register the extension feature name.
     * Appears in Quarkus startup log: "Installed features: [..., foolib, ...]"
     */
    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem(FEATURE);
    }

    /**
     * Build Step 2: Configure native image for JNI.
     * ONLY runs during native image builds (-Dnative).
     */
    @BuildStep(onlyIf = NativeOrNativeSourcesBuild.class)
    void configureNativeImage(
            BuildProducer<RuntimeInitializedClassBuildItem> runtimeInitializedClasses,
            BuildProducer<NativeImageResourceBuildItem> nativeImageResources,
            BuildProducer<JniRuntimeAccessBuildItem> jniRuntimeAccess,
            NativeImageRunnerBuildItem nativeImageRunner) {

        // --- A) Include the correct native library binary in the native image ---
        //
        // GraalVM native-image does NOT include classpath resources by default.
        // We must explicitly tell it which native library to embed.
        String resourcePath;
        if (nativeImageRunner.isContainerBuild()) {
            // Container builds always target Linux x86_64
            resourcePath = NativeLibraryUtil.getNativeResourcePath(
                NativeLibraryUtil.OS.LINUX, NativeLibraryUtil.Arch.X86_64);
        } else {
            // Host builds use current platform
            resourcePath = NativeLibraryUtil.getNativeResourcePath(
                NativeLibraryUtil.OS.getCurrent(), NativeLibraryUtil.Arch.getCurrent());
        }
        // NativeImageResourceBuildItem expects paths WITHOUT leading slash
        if (resourcePath.startsWith("/")) {
            resourcePath = resourcePath.substring(1);
        }
        nativeImageResources.produce(new NativeImageResourceBuildItem(resourcePath));

        // --- B) Defer class initialization to runtime ---
        //
        // Classes that load native libraries in their static initializers MUST be
        // initialized at runtime, not at build time. If initialized at build time:
        //   - System.load() would execute during image generation
        //   - Temp file paths would be baked into the image
        //   - Native code pointers would be invalid at actual runtime
        //
        // List ALL classes (including inner classes) that touch native loading.
        // Use `javap -p FooLibLoader.class` or check the Java source to find all
        // inner classes. The holder idiom creates inner classes whose static
        // initializers perform the actual System.load() call.
        //
        // From the OpenCV reference implementation, nu.pattern.OpenCV has:
        //   - nu.pattern.OpenCV
        //   - nu.pattern.OpenCV$SharedLoader
        //   - nu.pattern.OpenCV$LocalLoader
        //   - nu.pattern.OpenCV$LocalLoader$Holder
        //
        // Our FooLibLoader uses the same pattern:
        runtimeInitializedClasses.produce(
            new RuntimeInitializedClassBuildItem("com.example.FooLibLoader"));
        runtimeInitializedClasses.produce(
            new RuntimeInitializedClassBuildItem("com.example.FooLibLoader$LocalLoader"));
        runtimeInitializedClasses.produce(
            new RuntimeInitializedClassBuildItem("com.example.FooLibLoader$LocalLoader$Holder"));

        // If FooLib.java has a static { FooLibLoader.loadLocally(); } block, it must
        // also be deferred. Any class whose <clinit> triggers native loading:
        runtimeInitializedClasses.produce(
            new RuntimeInitializedClassBuildItem("com.example.FooLib"));

        // --- C) Register JNI-accessible classes (if needed) ---
        //
        // If native C code calls back into Java via JNIEnv->FindClass(),
        // GetMethodID(), GetFieldID(), etc., those classes must be registered
        // with GraalVM. This is NOT needed if the only JNI interaction is
        // Java calling native methods.
        //
        // Uncomment and customize if your native library calls back into Java:
        //
        // jniRuntimeAccess.produce(new JniRuntimeAccessBuildItem(
        //     true,   // constructors accessible
        //     true,   // methods accessible
        //     true,   // fields accessible
        //     "com.example.FooLib",
        //     "com.example.FooCallback",
        //     "java.lang.String",
        //     "java.lang.Exception"
        // ));
    }

    /**
     * Build Step 3: Record native library loading for application startup.
     * This runs in BOTH JVM and native modes.
     *
     * At build time: Quarkus generates bytecode to call recorder.loadLibrary().
     * At runtime: the generated bytecode executes, calling FooLibLoader.loadLocally().
     */
    @BuildStep
    @Record(ExecutionTime.RUNTIME_INIT)
    void loadLibrary(FooLibRecorder recorder) {
        recorder.loadLibrary();
    }
}
```

### 5.3 Platform Detection Utility (Build-Time)

This class duplicates the platform detection logic from `FooLibLoader` because `FooLibLoader`'s methods may be private, or calling them at build time could trigger class initialization (which we explicitly want to avoid).

```java
package com.example.quarkus.deployment;

/**
 * Build-time utility for determining native library resource paths.
 * Mirrors the logic in FooLibLoader but is safe to call during
 * Quarkus augmentation (build time).
 */
public class NativeLibraryUtil {

    public enum OS {
        LINUX("linux"),
        OSX("osx"),
        WINDOWS("windows");

        private final String dir;

        OS(String dir) { this.dir = dir; }

        public static OS getCurrent() {
            String name = System.getProperty("os.name").toLowerCase();
            if (name.contains("linux")) return LINUX;
            if (name.contains("mac")) return OSX;
            if (name.contains("windows")) return WINDOWS;
            throw new UnsupportedOperationException("Unsupported OS: " + name);
        }
    }

    public enum Arch {
        X86_32("x86_32"),
        X86_64("x86_64"),
        ARMV7("armv7"),
        AARCH64("aarch64");

        private final String dir;

        Arch(String dir) { this.dir = dir; }

        public static Arch getCurrent() {
            String arch = System.getProperty("os.arch").toLowerCase();
            if (arch.equals("amd64") || arch.equals("x86_64")) return X86_64;
            if (arch.equals("aarch64") || arch.equals("arm64")) return AARCH64;
            if (arch.equals("arm")) return ARMV7;
            if (arch.equals("i386") || arch.equals("i686") || arch.equals("x86")) return X86_32;
            throw new UnsupportedOperationException("Unsupported arch: " + arch);
        }
    }

    /**
     * Returns the classpath resource path (with leading slash) for the given platform.
     */
    public static String getNativeResourcePath(OS os, Arch arch) {
        String libName;
        switch (os) {
            case LINUX:   libName = "libfoolib_jni.so"; break;
            case OSX:     libName = "libfoolib_jni.dylib"; break;
            case WINDOWS: libName = "foolib_jni.dll"; break;
            default: throw new UnsupportedOperationException("Unsupported OS: " + os);
        }
        return "/com/example/foolib/" + os.dir + "/" + arch.dir + "/" + libName;
    }
}
```

### 5.4 Available Quarkus Build Items for JNI Extensions

| Build Item | Purpose | When Required |
|---|---|---|
| `RuntimeInitializedClassBuildItem` | Defer class static initialization to runtime | **Always.** For every class whose `<clinit>` loads native code, accesses native resources, or must not run at build time. |
| `NativeImageResourceBuildItem` | Include files (`.so`/`.dylib`/`.dll`) as resources in the native image | **Always.** GraalVM strips classpath resources by default. |
| `JniRuntimeAccessBuildItem` | Register classes for JNI callback access from native code | When native code uses `FindClass()`, `GetMethodID()`, `GetFieldID()`, `NewObject()` etc. Not needed when Java only calls native methods. |
| `RuntimeInitializedPackageBuildItem` | Defer an entire package of classes to runtime initialization | When many classes in a package have problematic static initializers. |
| `NativeImageProxyDefinitionBuildItem` | Register JDK dynamic proxies | When the library uses `java.lang.reflect.Proxy`. |
| `ReflectiveClassBuildItem` | Register classes for Java reflection access | When the library uses `Class.forName()`, `Method.invoke()`, etc. |
| `NativeImageSystemPropertyBuildItem` | Pass system properties to the native image build | When GraalVM needs specific properties during compilation. |

---

## 6. Module: integration-tests

### 6.1 POM

```xml
<project>
    <parent>
        <groupId>com.example</groupId>
        <artifactId>foolib-parent</artifactId>
        <version>1.0.0-SNAPSHOT</version>
    </parent>

    <artifactId>foolib-integration-tests</artifactId>

    <dependencies>
        <!-- The Quarkus runtime module (pulls in foolib-java transitively) -->
        <dependency>
            <groupId>com.example</groupId>
            <artifactId>foolib-quarkus</artifactId>
        </dependency>
        <!-- REST endpoint for test verification -->
        <dependency>
            <groupId>io.quarkus</groupId>
            <artifactId>quarkus-resteasy</artifactId>
        </dependency>

        <!-- Test infrastructure -->
        <dependency>
            <groupId>io.quarkus</groupId>
            <artifactId>quarkus-junit5</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>io.rest-assured</groupId>
            <artifactId>rest-assured</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>io.quarkus</groupId>
                <artifactId>quarkus-maven-plugin</artifactId>
                <version>${quarkus.version}</version>
                <executions>
                    <execution>
                        <goals>
                            <goal>build</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>

    <profiles>
        <profile>
            <id>native-image</id>
            <activation>
                <property>
                    <name>native</name>
                </property>
            </activation>
            <properties>
                <quarkus.package.type>native</quarkus.package.type>
            </properties>
            <build>
                <plugins>
                    <!-- Skip unit tests during native build (they already ran in JVM mode) -->
                    <plugin>
                        <artifactId>maven-surefire-plugin</artifactId>
                        <configuration>
                            <skipTests>${native.surefire.skip}</skipTests>
                        </configuration>
                    </plugin>
                    <!-- Run integration tests against the native executable -->
                    <plugin>
                        <artifactId>maven-failsafe-plugin</artifactId>
                        <version>3.2.2</version>
                        <executions>
                            <execution>
                                <goals>
                                    <goal>integration-test</goal>
                                    <goal>verify</goal>
                                </goals>
                                <configuration>
                                    <systemPropertyVariables>
                                        <native.image.path>
                                            ${project.build.directory}/${project.build.finalName}-runner
                                        </native.image.path>
                                        <!-- Direct memory needed for NIO-based library extraction -->
                                        <quarkus.test.arg-line>
                                            -XX:MaxDirectMemorySize=128m
                                        </quarkus.test.arg-line>
                                        <java.util.logging.manager>
                                            org.jboss.logmanager.LogManager
                                        </java.util.logging.manager>
                                    </systemPropertyVariables>
                                </configuration>
                            </execution>
                        </executions>
                    </plugin>
                </plugins>
            </build>
        </profile>
    </profiles>
</project>
```

### 6.2 JAX-RS Test Resource

```java
package com.example.it;

import com.example.FooLib;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

@Path("/foolib")
@ApplicationScoped
public class FooLibResource {

    @GET
    @Path("/version")
    @Produces(MediaType.TEXT_PLAIN)
    public String version() {
        return FooLib.getVersion();
    }

    @GET
    @Path("/basic")
    @Produces(MediaType.TEXT_PLAIN)
    public String basicCheck() {
        // Exercise a basic JNI operation to prove the library is loaded
        FooLib lib = new FooLib();
        byte[] result = lib.process(new byte[]{1, 2, 3});
        return "OK:" + result.length;
    }
}
```

### 6.3 JVM Mode Test

```java
package com.example.it;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

@QuarkusTest
public class FooLibResourceTest {

    @Test
    public void testVersion() {
        given()
            .when().get("/foolib/version")
            .then()
            .statusCode(200)
            .body(not(emptyString()));
    }

    @Test
    public void testBasicOperation() {
        given()
            .when().get("/foolib/basic")
            .then()
            .statusCode(200)
            .body(startsWith("OK:"));
    }
}
```

### 6.4 Native Mode Test

```java
package com.example.it;

import io.quarkus.test.junit.QuarkusIntegrationTest;

/**
 * Runs the SAME tests as FooLibResourceTest but against the native executable.
 * Inheriting from the JVM test class ensures identical test coverage.
 */
@QuarkusIntegrationTest
public class NativeFooLibResourceIT extends FooLibResourceTest {
    // No additional code needed. Inherits all @Test methods.
}
```

### 6.5 Application Properties

File: `src/main/resources/application.properties`

```properties
# Include any additional resources needed at runtime in native mode.
# This glob pattern includes everything under the specified path.
# quarkus.native.resources.includes=models/**
```

---

## 7. Complete Build Workflow

### 7.1 Building Native Libraries (One-Time or CI/CD)

The native C/C++ libraries must be compiled for each target platform before the Maven build. This is typically done in CI/CD:

```bash
# Step 1: Build for current platform (development)
cd native-lib
mkdir -p build && cd build
cmake -DBUILD_SHARED_LIBS=OFF ..
make -j$(nproc)
# Copy result to java-lib resources:
cp libfoolib_jni.so ../java-lib/src/main/resources/com/example/foolib/linux/x86_64/

# Step 2: Build for all platforms (CI/CD)
# Use Docker for Linux cross-compilation, native builds for macOS/Windows
# See Section 2.3 for Docker-based cross-compilation details
```

### 7.2 Maven Build Commands

```bash
# Standard JVM build (after native libraries are in place)
mvn clean install

# Build with integration tests
mvn clean install -Dintegration-tests

# Build native image and run native integration tests
mvn clean install -Dintegration-tests -Dnative

# Container-based native build (for Linux deployment from macOS/Windows)
mvn clean install -Dintegration-tests -Dnative -Dquarkus.native.container-build=true
```

### 7.3 CI/CD Pipeline Structure (GitHub Actions)

```yaml
name: Build

on: [push, pull_request]

jobs:
  # Stage 1: Build native libraries for each platform
  build-native-linux-x86_64:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - name: Build native library
        run: |
          cd native-lib
          mkdir build && cd build
          cmake -DBUILD_SHARED_LIBS=OFF ..
          make -j$(nproc)
      - uses: actions/upload-artifact@v4
        with:
          name: linux-x86_64
          path: native-lib/build/libfoolib_jni.so

  build-native-linux-aarch64:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: uraimo/run-on-arch-action@v2
        with:
          arch: aarch64
          distro: ubuntu20.04
          run: |
            apt-get update && apt-get install -y build-essential cmake openjdk-11-jdk-headless
            cd native-lib && mkdir build && cd build
            cmake -DBUILD_SHARED_LIBS=OFF .. && make -j$(nproc)
      - uses: actions/upload-artifact@v4
        with:
          name: linux-aarch64
          path: native-lib/build/libfoolib_jni.so

  build-native-macos-x86_64:
    runs-on: macos-13
    steps:
      - uses: actions/checkout@v4
      - name: Build native library
        run: |
          cd native-lib && mkdir build && cd build
          cmake -DBUILD_SHARED_LIBS=OFF -DCMAKE_OSX_ARCHITECTURES=x86_64 ..
          make -j$(sysctl -n hw.ncpu)
      - uses: actions/upload-artifact@v4
        with:
          name: macos-x86_64
          path: native-lib/build/libfoolib_jni.dylib

  build-native-macos-aarch64:
    runs-on: macos-14  # Apple Silicon runner
    steps:
      - uses: actions/checkout@v4
      - name: Build native library
        run: |
          cd native-lib && mkdir build && cd build
          cmake -DBUILD_SHARED_LIBS=OFF -DCMAKE_OSX_ARCHITECTURES=arm64 \
                -DCMAKE_APPLE_SILICON_PROCESSOR=arm64 ..
          make -j$(sysctl -n hw.ncpu)
      - uses: actions/upload-artifact@v4
        with:
          name: macos-aarch64
          path: native-lib/build/libfoolib_jni.dylib

  # Stage 2: Assemble all native libraries and build Java/Quarkus modules
  build-java:
    needs: [build-native-linux-x86_64, build-native-linux-aarch64,
            build-native-macos-x86_64, build-native-macos-aarch64]
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/download-artifact@v4
      # Copy native libraries to resource directories
      - name: Assemble native libraries
        run: |
          cp linux-x86_64/libfoolib_jni.so \
             java-lib/src/main/resources/com/example/foolib/linux/x86_64/
          cp linux-aarch64/libfoolib_jni.so \
             java-lib/src/main/resources/com/example/foolib/linux/aarch64/
          cp macos-x86_64/libfoolib_jni.dylib \
             java-lib/src/main/resources/com/example/foolib/osx/x86_64/
          cp macos-aarch64/libfoolib_jni.dylib \
             java-lib/src/main/resources/com/example/foolib/osx/aarch64/
      - name: Maven build
        run: mvn clean install -Dintegration-tests

  # Stage 3: Native image tests
  test-native:
    needs: [build-java]
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: graalvm/setup-graalvm@v1
        with:
          java-version: '17'
          distribution: 'graalvm'
      - name: Native image build and test
        run: mvn clean verify -Dintegration-tests -Dnative
```

---

## 8. JNI Implementation Patterns

### 8.1 Mapping C Header Functions to Java Native Methods

Given a C header file like:

```c
// foolib.h
typedef struct FooContext FooContext;

FooContext* foo_create(void);
void foo_destroy(FooContext* ctx);
int foo_process(FooContext* ctx, const uint8_t* input, int input_len,
                uint8_t* output, int output_len);
const char* foo_version(void);
int foo_configure(FooContext* ctx, const char* key, const char* value);
double foo_get_metric(FooContext* ctx, const char* name);
```

The corresponding Java native methods are:

```java
public class FooLib {
    // Opaque struct pointer → long handle
    private static native long nativeCreate();                                    // foo_create
    private static native void nativeDestroy(long handle);                        // foo_destroy
    private static native int nativeProcess(long handle, byte[] input,            // foo_process
                                             int inputLen, byte[] output, int outputLen);
    private static native String nativeGetVersion();                              // foo_version
    private static native int nativeConfigure(long handle, String key,            // foo_configure
                                               String value);
    private static native double nativeGetMetric(long handle, String name);       // foo_get_metric
}
```

### 8.2 JNI C Implementation Template

```c
#include <jni.h>
#include "com_example_FooLib.h"  // Generated JNI header
#include "foolib.h"              // Original C library header

/*
 * Class:     com_example_FooLib
 * Method:    nativeCreate
 * Signature: ()J
 */
JNIEXPORT jlong JNICALL Java_com_example_FooLib_nativeCreate
  (JNIEnv *env, jclass cls)
{
    FooContext *ctx = foo_create();
    return (jlong)(intptr_t)ctx;  // Cast pointer to jlong
}

/*
 * Class:     com_example_FooLib
 * Method:    nativeDestroy
 * Signature: (J)V
 */
JNIEXPORT void JNICALL Java_com_example_FooLib_nativeDestroy
  (JNIEnv *env, jclass cls, jlong handle)
{
    FooContext *ctx = (FooContext*)(intptr_t)handle;
    if (ctx != NULL) {
        foo_destroy(ctx);
    }
}

/*
 * Class:     com_example_FooLib
 * Method:    nativeProcess
 * Signature: (J[BI[BI)I
 */
JNIEXPORT jint JNICALL Java_com_example_FooLib_nativeProcess
  (JNIEnv *env, jclass cls, jlong handle, jbyteArray input,
   jint inputLen, jbyteArray output, jint outputLen)
{
    FooContext *ctx = (FooContext*)(intptr_t)handle;

    // Get pointers to Java array data (pinned or copied)
    jbyte *inputBuf = (*env)->GetByteArrayElements(env, input, NULL);
    jbyte *outputBuf = (*env)->GetByteArrayElements(env, output, NULL);

    int result = foo_process(ctx,
        (const uint8_t*)inputBuf, (int)inputLen,
        (uint8_t*)outputBuf, (int)outputLen);

    // Release arrays: 0 = copy back changes, JNI_ABORT = discard changes
    (*env)->ReleaseByteArrayElements(env, input, inputBuf, JNI_ABORT);   // input: read-only
    (*env)->ReleaseByteArrayElements(env, output, outputBuf, 0);          // output: copy back

    return (jint)result;
}

/*
 * Class:     com_example_FooLib
 * Method:    nativeGetVersion
 * Signature: ()Ljava/lang/String;
 */
JNIEXPORT jstring JNICALL Java_com_example_FooLib_nativeGetVersion
  (JNIEnv *env, jclass cls)
{
    const char *version = foo_version();
    return (*env)->NewStringUTF(env, version);
}

/*
 * Class:     com_example_FooLib
 * Method:    nativeConfigure
 * Signature: (JLjava/lang/String;Ljava/lang/String;)I
 */
JNIEXPORT jint JNICALL Java_com_example_FooLib_nativeConfigure
  (JNIEnv *env, jclass cls, jlong handle, jstring key, jstring value)
{
    FooContext *ctx = (FooContext*)(intptr_t)handle;

    const char *keyStr = (*env)->GetStringUTFChars(env, key, NULL);
    const char *valueStr = (*env)->GetStringUTFChars(env, value, NULL);

    int result = foo_configure(ctx, keyStr, valueStr);

    // Always release strings when done
    (*env)->ReleaseStringUTFChars(env, key, keyStr);
    (*env)->ReleaseStringUTFChars(env, value, valueStr);

    return (jint)result;
}

/*
 * Class:     com_example_FooLib
 * Method:    nativeGetMetric
 * Signature: (JLjava/lang/String;)D
 */
JNIEXPORT jdouble JNICALL Java_com_example_FooLib_nativeGetMetric
  (JNIEnv *env, jclass cls, jlong handle, jstring name)
{
    FooContext *ctx = (FooContext*)(intptr_t)handle;

    const char *nameStr = (*env)->GetStringUTFChars(env, name, NULL);
    double result = foo_get_metric(ctx, nameStr);
    (*env)->ReleaseStringUTFChars(env, name, nameStr);

    return (jdouble)result;
}
```

### 8.3 JNI Error Handling (OpenCV Production Pattern)

The OpenCV 4.9.0 JNI bridge uses a comprehensive exception handling pattern that wraps every JNI function in try/catch and maps C++ exceptions to Java exceptions. This pattern is defined per-module (in each generated `.inl.hpp` file):

```cpp
// --- common.h: shared JNI utilities ---
#include <jni.h>
#include <string>

// Logging macros (no-op on non-Android, active on Android)
#ifdef __ANDROID__
  #include <android/log.h>
  #define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
  #define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#else
  #define LOGD(...)
  #define LOGE(...)
#endif

// --- Per-module exception handler (from opencv-4.9.0 generated code) ---
// Each module defines its own throwJavaException to avoid symbol conflicts.
// Example from core.inl.hpp:

#undef throwJavaException
#define throwJavaException throwJavaException_core

static void throwJavaException(JNIEnv *env, const std::exception *e, const char *method) {
    std::string what = "unknown exception";
    jclass je = 0;

    if (e) {
        std::string exception_type = "std::exception";

        // Map C++ exception types to Java exception classes
        if (dynamic_cast<const cv::Exception*>(e)) {
            exception_type = "cv::Exception";
            je = env->FindClass("org/opencv/core/CvException");
        }

        what = exception_type + ": " + e->what();
    }

    // Fallback to generic Java Exception
    if (!je) je = env->FindClass("java/lang/Exception");
    env->ThrowNew(je, what.c_str());

    LOGE("%s caught %s", method, what.c_str());
}
```

**Every JNI function must be wrapped in try/catch:**

```cpp
JNIEXPORT jlong JNICALL Java_com_example_FooLib_nativeCreate
  (JNIEnv *env, jclass cls)
{
    static const char method_name[] = "foolib::nativeCreate()";
    try {
        LOGD("%s", method_name);

        FooContext *ctx = foo_create();
        if (ctx == NULL) {
            // Throw via FindClass for mapped exception types
            jclass je = env->FindClass("java/lang/RuntimeException");
            env->ThrowNew(je, "Failed to create FooContext");
            return 0;
        }
        return (jlong)(intptr_t)ctx;

    } catch(const std::exception &e) {
        throwJavaException(env, &e, method_name);
    } catch (...) {
        throwJavaException(env, 0, method_name);  // NULL = unknown exception
    }
    return 0;  // Default return value on exception path
}
```

**Simpler C-only error handling (when not using C++ exceptions):**

```c
static void throwJavaException(JNIEnv *env, const char *className, const char *message) {
    jclass exClass = (*env)->FindClass(env, className);
    if (exClass != NULL) {
        (*env)->ThrowNew(env, exClass, message);
    }
    (*env)->DeleteLocalRef(env, exClass);
}
```

**CRITICAL for GraalVM native mode:** When native code uses `FindClass()` to throw exceptions or call back into Java, those classes must be registered with GraalVM via `JniRuntimeAccessBuildItem` in the deployment processor. Classes commonly used by JNI error handling:

- `java/lang/Exception`
- `java/lang/RuntimeException`
- `java/lang/IllegalArgumentException`
- `java/lang/OutOfMemoryError`
- `java/lang/String`
- Any custom exception class (e.g., `org/opencv/core/CvException`)
- Any callback classes your native code references

### 8.4 String Conversion Patterns (from OpenCV)

**Java String → C/C++ string (input parameter):**

```cpp
// C++ style (from opencv-4.9.0 generated code)
const char* utf_key = env->GetStringUTFChars(key, 0);
std::string n_key(utf_key ? utf_key : "");  // Handle NULL safety
env->ReleaseStringUTFChars(key, utf_key);
// Now use n_key as std::string...

// C style
const char *keyStr = (*env)->GetStringUTFChars(env, key, NULL);
// use keyStr...
(*env)->ReleaseStringUTFChars(env, key, keyStr);
```

**C/C++ string → Java String (return value):**

```cpp
// C++ style
std::string result = foo_get_version();
return env->NewStringUTF(result.c_str());

// C style
const char *version = foo_version();
return (*env)->NewStringUTF(env, version);

// Default return on error
return env->NewStringUTF("");
```

### 8.5 Array Marshalling Patterns (from OpenCV)

**Byte array input/output (most common for data buffers):**

```cpp
JNIEXPORT jint JNICALL Java_com_example_FooLib_nativeProcess
  (JNIEnv *env, jclass cls, jlong handle, jbyteArray input,
   jint inputLen, jbyteArray output, jint outputLen)
{
    FooContext *ctx = (FooContext*)(intptr_t)handle;

    // Pin or copy Java array data to native memory
    jbyte *inputBuf = env->GetByteArrayElements(input, NULL);
    jbyte *outputBuf = env->GetByteArrayElements(output, NULL);

    int result = foo_process(ctx,
        (const uint8_t*)inputBuf, (int)inputLen,
        (uint8_t*)outputBuf, (int)outputLen);

    // Release: 0 = copy back to Java, JNI_ABORT = discard changes
    env->ReleaseByteArrayElements(input, inputBuf, JNI_ABORT);   // input: read-only
    env->ReleaseByteArrayElements(output, outputBuf, 0);          // output: write back

    return (jint)result;
}
```

**Returning a double array (OpenCV Scalar pattern):**

```cpp
// Returning a fixed-size array (e.g., 4-element Scalar from OpenCV)
jdoubleArray _da_retval_ = env->NewDoubleArray(4);
jdouble _tmp_retval_[4] = {
    (jdouble)retval.val[0],
    (jdouble)retval.val[1],
    (jdouble)retval.val[2],
    (jdouble)retval.val[3]
};
env->SetDoubleArrayRegion(_da_retval_, 0, 4, _tmp_retval_);
return _da_retval_;
```

**Converting Java int array to C++ vector:**

```cpp
static std::vector<int> convertJintArrayToVector(JNIEnv* env, jintArray in) {
    std::vector<int> out;
    int len = env->GetArrayLength(in);
    jint* inArray = env->GetIntArrayElements(in, 0);
    for (int i = 0; i < len; i++) {
        out.push_back(inArray[i]);
    }
    env->ReleaseIntArrayElements(in, inArray, 0);
    return out;
}
```

### 8.6 ByteBuffer Direct Access (Zero-Copy Pattern)

For high-performance scenarios, use `java.nio.ByteBuffer` for zero-copy data sharing between Java and native code:

```cpp
// Java side: ByteBuffer.allocateDirect(size)
// C++ side: get pointer to buffer memory directly
JNIEXPORT jlong JNICALL Java_com_example_FooLib_nativeCreateFromBuffer
  (JNIEnv* env, jclass, jint rows, jint cols, jint type, jobject data)
{
    // GetDirectBufferAddress returns a pointer to the ByteBuffer's native memory
    // No copying occurs -- Java and native code share the same memory
    void* dataPtr = env->GetDirectBufferAddress(data);
    return (jlong) new FooMatrix(rows, cols, type, dataPtr);
}
```

### 8.7 JNI Helper Macros (from OpenCV)

OpenCV defines reusable macros for common JNI operations in `opencv_java.hpp`:

```cpp
// Find and cache Java classes
#define MATOFINT(ENV) static_cast<jclass>(ENV->NewGlobalRef(ENV->FindClass("org/opencv/core/MatOfInt")))
#define ARRAYLIST(ENV) static_cast<jclass>(ENV->NewGlobalRef(ENV->FindClass("java/util/ArrayList")))

// Access nativeObj field (the long pointer stored in Java wrapper objects)
#define GETNATIVEOBJ(ENV, CLS, MAT) ENV->GetLongField(MAT, ENV->GetFieldID(CLS, "nativeObj", "J"))

// Java collection operations
#define LIST_ADD(ENV, LIST)  ENV->GetMethodID(LIST, "add", "(Ljava/lang/Object;)Z")
#define LIST_GET(ENV, LIST)  ENV->GetMethodID(LIST, "get", "(I)Ljava/lang/Object;")
#define LIST_SIZE(ENV, LIST) ENV->GetMethodID(LIST, "size", "()I")
#define LIST_CLEAR(ENV, LIST) ENV->GetMethodID(LIST, "clear", "()V")

// Constructor access
#define CONSTRUCTOR(ENV, CLS) ENV->GetMethodID(CLS, "<init>", "(I)V")

// Validation macro
#define CHECK_MAT(cond) if(!(cond)){ LOGD("FAILED: " #cond); return; }
```

### 8.8 JNI Function Naming Convention

JNI function names encode the full Java package, class, and method name. Special characters are encoded:

| Character | Encoding |
|-----------|----------|
| `_` (underscore) | `_1` |
| `.` (period) | `_` |
| `;` (semicolon) | `_2` |
| `[` (array) | `_3` |

**Examples from OpenCV:**
- `Java_org_opencv_core_Mat_n_1Mat__III` → method `n_Mat` with 3 int params
- `Java_org_opencv_core_Core_add_10` → method `add_1` (underscore encoded as `_1`, then suffix `0`)

When overloading native methods, the JNI compiler appends the mangled type signature:
- `__III` = three `int` parameters
- `__IIILjava_nio_ByteBuffer_2` = three `int` + one `ByteBuffer` parameter

### 8.9 JNI Type Signatures Reference

Used in `GetMethodID()`, `GetFieldID()`, and JNI function name mangling:

| Java Type | Signature |
|-----------|-----------|
| `void` | `V` |
| `boolean` | `Z` |
| `byte` | `B` |
| `char` | `C` |
| `short` | `S` |
| `int` | `I` |
| `long` | `J` |
| `float` | `F` |
| `double` | `D` |
| `String` | `Ljava/lang/String;` |
| `int[]` | `[I` |
| `byte[]` | `[B` |
| `double[]` | `[D` |
| `Object` | `Ljava/lang/Object;` |
| `ByteBuffer` | `Ljava/nio/ByteBuffer;` |
| Method `int foo(String, byte[])` | `(Ljava/lang/String;[B)I` |
| Method `long create()` | `()J` |
| Method `void delete(long)` | `(J)V` |
| Field `long nativeObj` | `J` |

### 8.10 Object Lifecycle Management (OpenCV Pattern)

OpenCV wraps C++ objects as Java objects using a `long nativeObj` field holding the C++ pointer:

**Java side:**
```java
public class FooWrapper {
    protected final long nativeObj;

    // Construction: allocate C++ object, store pointer
    public FooWrapper() {
        nativeObj = n_create();
    }

    // Internal construction from existing pointer
    protected FooWrapper(long addr) {
        if (addr == 0)
            throw new UnsupportedOperationException("Native object address is NULL");
        nativeObj = addr;
    }

    // Factory for internal use
    public static FooWrapper __fromPtr__(long addr) {
        return new FooWrapper(addr);
    }

    // Accessor for JNI calls in other classes
    public long getNativeObjAddr() { return nativeObj; }

    // Explicit release
    public void release() {
        if (nativeObj != 0) {
            n_delete(nativeObj);
        }
    }

    @Override
    protected void finalize() throws Throwable {
        n_delete(nativeObj);
        super.finalize();
    }

    // Native methods
    private static native long n_create();
    private static native void n_delete(long nativeObj);
}
```

**C++ side:**
```cpp
JNIEXPORT jlong JNICALL Java_com_example_FooWrapper_n_1create
  (JNIEnv* env, jclass)
{
    return (jlong) new FooObject();
}

JNIEXPORT void JNICALL Java_com_example_FooWrapper_n_1delete
  (JNIEnv*, jclass, jlong self)
{
    delete (FooObject*) self;
}
```

### 8.11 C++ Source File Organization (OpenCV Pattern)

OpenCV organizes its JNI C++ code as a master entry point that includes per-module generated files:

**Master entry point (`opencv_java.cpp`):**
```cpp
#include "common.h"        // JNI headers, logging, utilities
#include "opencv_jni.hpp"  // Includes all module .inl.hpp files
```

**Master header (`opencv_jni.hpp`):**
```cpp
// Each module's generated JNI implementations are in separate .inl.hpp files
#include "core.inl.hpp"
#include "imgproc.inl.hpp"
#include "ml.inl.hpp"
#include "dnn.inl.hpp"
// ... one per module
```

**Module file structure (e.g., `core.inl.hpp`):**
```cpp
#undef LOG_TAG
#include "opencv2/opencv_modules.hpp"
#ifdef HAVE_OPENCV_CORE

#include "opencv2/core.hpp"

#define LOG_TAG "org.opencv.core"
#include "common.h"

using namespace cv;

// Module-specific exception handler
#undef throwJavaException
#define throwJavaException throwJavaException_core
static void throwJavaException(JNIEnv *env, const std::exception *e, const char *method) {
    // ... (see section 8.3)
}

extern "C" {

// All JNIEXPORT functions for this module...
JNIEXPORT void JNICALL Java_org_opencv_core_Core_add_10(...) { ... }
JNIEXPORT void JNICALL Java_org_opencv_core_Core_subtract_10(...) { ... }
// ... hundreds of functions

} // extern "C"

#endif // HAVE_OPENCV_CORE
```

This pattern keeps compilation manageable by splitting generated code into per-module files while compiling everything into a single shared library.

---

## 9. GraalVM Native Image Considerations

### 9.1 What Must Be Configured

For JNI to work in GraalVM native images, three things must be configured:

1. **Native library resources must be embedded** in the native image via `NativeImageResourceBuildItem`. GraalVM strips classpath resources by default.

2. **Classes with native-loading static initializers must be deferred** to runtime via `RuntimeInitializedClassBuildItem`. GraalVM normally runs static initializers at build time.

3. **Classes accessed via JNI callbacks must be registered** via `JniRuntimeAccessBuildItem` (only if native code calls `FindClass()`, `GetMethodID()`, etc.). Classes with `native` method declarations in Java source are discovered automatically by GraalVM's reachability analysis -- but classes looked up dynamically from C/C++ via `FindClass()` are NOT automatically discovered.

**When to use `JniRuntimeAccessBuildItem`:**

The OpenCV JNI bridge calls `FindClass()` in its exception handler to look up `org/opencv/core/CvException` and `java/lang/Exception`. If GraalVM cannot resolve these at build time through static analysis, they must be registered:

```java
// In deployment processor, if your JNI code uses FindClass():
jniRuntimeAccess.produce(new JniRuntimeAccessBuildItem(
    true,   // constructors
    true,   // methods
    true,   // fields
    "java.lang.Exception",
    "java.lang.RuntimeException",
    "com.example.FooLibException"  // any custom exception class
));
```

OpenCV's quarkus extension does NOT explicitly register JNI classes because GraalVM's reachability analysis discovers them through the `native` method declarations and the exception class references in the Java code. However, if your native code uses `FindClass()` for classes that are NOT referenced from Java code, you MUST register them.

### 9.2 Container Build Detection

When building with `-Dquarkus.native.container-build=true`, the native image is compiled inside a Linux Docker container regardless of the host OS. The deployment processor must detect this and select the Linux native library:

```java
if (nativeImageRunner.isContainerBuild()) {
    // Always Linux x86_64 (or aarch64 for ARM containers)
    resourcePath = NativeLibraryUtil.getNativeResourcePath(OS.LINUX, Arch.X86_64);
} else {
    // Use host platform
    resourcePath = NativeLibraryUtil.getNativeResourcePath(OS.getCurrent(), Arch.getCurrent());
}
```

### 9.3 Resource Path Format

`NativeImageResourceBuildItem` expects paths **without** a leading slash:

```java
// CORRECT: "com/example/foolib/linux/x86_64/libfoolib_jni.so"
// WRONG:   "/com/example/foolib/linux/x86_64/libfoolib_jni.so"
```

The loader's `getResourceAsStream()` uses paths **with** a leading slash. Strip it with `.substring(1)` when producing the build item.

### 9.4 Direct Memory for Native Library Extraction

The library extraction mechanism uses NIO to copy the embedded library to a temp file. In native mode, direct memory may be limited:

```
-XX:MaxDirectMemorySize=128m
```

This is configured in the integration test's failsafe plugin as `quarkus.test.arg-line`. For production, document it as a required JVM/native-image argument.

---

## 10. Testing Strategy

### 10.1 Deployment Module Tests

Place in `quarkus-deployment/src/test/java/`. These test the extension itself, not the application.

**Unit Test (JVM mode):**

```java
@RegisterExtension
static final QuarkusUnitTest unitTest = new QuarkusUnitTest()
    .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class));

@Test
public void testNativeLibraryLoads() {
    // Call a JNI method to prove the library loaded correctly
    String version = FooLib.getVersion();
    assertNotNull(version);
    assertFalse(version.isEmpty());
}
```

**Dev Mode Test (hot-reload):**

```java
@RegisterExtension
static final QuarkusDevModeTest devModeTest = new QuarkusDevModeTest()
    .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
        .addClasses(TestHelperCode.class, TestResource.class));

@Test
public void testHotReload() {
    // Verify initial state
    RestAssured.get("/test/jni").then().body(is("initial_value"));

    // Modify source and verify hot-reload works without crashing JNI
    devModeTest.modifySourceFile(TestHelperCode.class, s ->
        s.replace("initial_value", "modified_value"));

    RestAssured.get("/test/jni").then().body(is("modified_value"));
}
```

**Why dev mode testing matters:** JNI libraries are loaded once per process. Quarkus dev mode uses classloader swapping for hot-reload. If the native library loading code is not idempotent (safe to call multiple times across classloaders), the application will crash during reload.

### 10.2 Integration Tests

Place in `integration-tests/src/test/java/`.

**JVM test** (`@QuarkusTest`): Starts a full Quarkus application and tests REST endpoints that exercise JNI.

**Native test** (`@QuarkusIntegrationTest`): Compiles the application to a native executable, then runs the same tests against it. The native test class extends the JVM test class to ensure identical coverage.

### 10.3 Test Execution Commands

```bash
# JVM tests only (default)
mvn clean test

# JVM + integration tests
mvn clean verify -Dintegration-tests

# JVM + integration + native image tests
mvn clean verify -Dintegration-tests -Dnative

# Skip tests
mvn clean install -DskipTests
```

### 10.4 What to Test

1. **Library loading:** Verify that the native library loads without `UnsatisfiedLinkError`.
2. **Basic operations:** Call at least one native method and verify the result.
3. **Idempotent loading:** Call the loader multiple times; it must not crash.
4. **Error handling:** Verify that native errors surface as proper Java exceptions.
5. **Resource cleanup:** If the library manages resources (handles, memory), test that `finalize()` or explicit cleanup works.
6. **Hot-reload safety:** In dev mode, verify that code changes do not crash the running JNI library.
7. **Native mode parity:** All JVM tests must also pass in native mode.

---

## 11. Pitfalls and Troubleshooting

### Classes initialized at build time

**Symptom:** `UnsatisfiedLinkError` or native library crash when running the native executable.

**Cause:** A class that loads native code was initialized at build time (during `native-image` generation) instead of at runtime.

**Fix:** Add ALL loader classes (including inner/holder classes) as `RuntimeInitializedClassBuildItem`. Use `javap -p YourLoader.class` to find inner classes.

### Missing native library in native image

**Symptom:** `FileNotFoundException` or `IOException` when the loader tries to extract the native library at runtime.

**Cause:** The native library resource was not included in the native image. GraalVM strips resources by default.

**Fix:** Ensure `NativeImageResourceBuildItem` is produced with the correct resource path (no leading slash).

### Wrong platform for container builds

**Symptom:** Architecture mismatch errors on startup. The native executable loads a macOS `.dylib` instead of a Linux `.so`.

**Cause:** The deployment processor used the host platform (macOS) instead of the container platform (Linux x86_64).

**Fix:** Check `nativeImageRunner.isContainerBuild()` and force `OS.LINUX` + `Arch.X86_64` when true.

### Direct memory exhaustion

**Symptom:** `OutOfMemoryError: Direct buffer memory` in native mode.

**Cause:** NIO-based library extraction uses direct byte buffers. Default limits may be too low.

**Fix:** Pass `-XX:MaxDirectMemorySize=128m` or larger to the native executable.

### JNI class not found at runtime (native)

**Symptom:** `NoClassDefFoundError` or JNI `FindClass` returning NULL in native mode.

**Cause:** Native code uses `JNIEnv->FindClass("com/example/MyCallback")` but GraalVM didn't include that class because no Java code statically references it.

**Fix:** Register with `JniRuntimeAccessBuildItem` in the deployment processor. Include constructors, methods, and fields as needed.

### Resource path leading slash

**Symptom:** Resource not found during native image build or at runtime.

**Cause:** `NativeImageResourceBuildItem` expects `com/example/foolib/...` not `/com/example/foolib/...`.

**Fix:** Strip the leading `/` with `.substring(1)`.

### Library loaded in wrong classloader

**Symptom:** `UnsatisfiedLinkError: Native Library already loaded in another classloader` during hot-reload or in application servers.

**Cause:** The native library was loaded with `System.loadLibrary()` which is classloader-bound.

**Fix:** Use `System.load(absolutePath)` instead (the `loadLocally()` pattern). This loads the library into the process regardless of classloader. The loader must be idempotent.

### Static initializer ordering

**Symptom:** Intermittent `UnsatisfiedLinkError` depending on which class is loaded first.

**Cause:** A Java class uses `native` methods in its static initializer block but the native library hasn't been loaded yet.

**Fix:** Ensure the `@Record(ExecutionTime.RUNTIME_INIT)` build step runs before any application code. If a library class has `static { loadLibrary(); }`, that class must be marked as `RuntimeInitializedClassBuildItem` in native mode.

### Multiple native libraries with dependencies

**Symptom:** `UnsatisfiedLinkError: libdependency.so: cannot open shared object file`.

**Cause:** Your JNI library depends on another shared library that isn't bundled or on the library path.

**Fix:** Either statically link all dependencies (`-DBUILD_SHARED_LIBS=OFF`) or bundle all dependent `.so` files and load them in order before loading the main JNI library. Static linking is strongly preferred for portability.

### Memory leaks from JNI objects

**Symptom:** Steadily growing memory usage despite Java garbage collection.

**Cause:** Native handles (pointers stored as `long`) are not being freed because Java's GC does not know about native memory.

**Fix:** Implement `AutoCloseable` on wrapper classes instead of relying on `finalize()`. Encourage try-with-resources usage:

```java
public class FooLib implements AutoCloseable {
    private long nativeHandle;

    @Override
    public void close() {
        if (nativeHandle != 0) {
            nativeDestroy(nativeHandle);
            nativeHandle = 0;
        }
    }
}
```

### macOS library type mismatch

**Symptom:** `UnsatisfiedLinkError` when loading on macOS, or "mach-o, but wrong filetype" errors.

**Cause:** Java on macOS requires `.dylib` extension. CMake MODULE targets may produce `.so` on some configurations.

**Fix:** When building for macOS, explicitly set the suffix:
```cmake
if(APPLE)
    set(CMAKE_SHARED_MODULE_SUFFIX ".dylib")
endif()
```

### Version string mismatch between loader and native library

**Symptom:** Library loads but native methods throw `UnsatisfiedLinkError` at call time (not at load time).

**Cause:** The Java native method declarations don't match the JNI function names in the compiled library. This can happen when the library version embedded in function names (e.g., `490` in `libopencv_java490`) doesn't match what the loader references.

**Fix:** Ensure the version string used in the loader's resource path exactly matches the compiled library filename. In a multi-module build, use a shared Maven property (`${native.lib.version}`) referenced by both the build and the loader.

---

## 12. Reference: OpenCV JNI Architecture

This section documents the actual OpenCV 4.9.0 JNI implementation as a reference architecture. The source is at `/Volumes/MinistackSSD/claude/jni/opencv-4.9.0/`.

### 12.1 End-to-End Pipeline

```
C++ Module Headers (modules/*/include/opencv2/*.hpp)
        ↓
Python Header Parser (python/src2/hdr_parser.py)
        ↓
Java Generator (modules/java/generator/gen_java.py, 1507 lines)
  + Per-module config (modules/*/misc/java/gen_dict.json)
  + Templates (modules/java/generator/templates/*.prolog, *.template)
        ↓
Generated Java Sources                    Generated C++ JNI Bridge
  build/.../gen/java/org/opencv/            build/.../gen/cpp/*.inl.hpp
  ├── core/Core.java                        ├── core.inl.hpp (5,673 lines)
  ├── core/Mat.java                         ├── imgproc.inl.hpp (10,180 lines)
  ├── imgproc/Imgproc.java                  ├── ml.inl.hpp (6,910 lines)
  ├── dnn/Dnn.java                          ├── dnn.inl.hpp (6,478 lines)
  └── ...12 modules                         └── ...12 modules (~68,000 total lines)
        ↓                                          ↓
  javac → opencv-490.jar               Handwritten C++ support code
  (build/bin/)                            (modules/java/generator/src/cpp/)
                                          ├── common.h        (JNI utilities)
                                          ├── opencv_java.cpp  (master entry)
                                          ├── converters.cpp   (type converters)
                                          ├── listconverters.hpp
                                          └── Mat.cpp          (Mat JNI methods)
                                                    ↓
                                              CMake compile + link
                                                    ↓
                                          libopencv_java490.dylib (build/lib/)
```

### 12.2 Build Artifacts Produced

The OpenCV 4.9.0 CMake build produces:

| Artifact | Location | Size | Description |
|----------|----------|------|-------------|
| `libopencv_java490.dylib` | `build/lib/` | 1.5 MB | JNI bridge library (MODULE type, links to separate OpenCV .dylibs) |
| `opencv-490.jar` | `build/bin/` | 782 KB | Java API classes (org.opencv.*) |
| `opencv-test.jar` | `build/java_test/build/jar/` | 289 KB | OpenCV test suite |
| `libopencv_core.4.9.0.dylib` | `build/lib/` | 3.9 MB | Core module |
| `libopencv_imgproc.4.9.0.dylib` | `build/lib/` | 3.9 MB | Image processing |
| `libopencv_dnn.4.9.0.dylib` | `build/lib/` | 5.5 MB | Deep neural network |
| ...13 more module dylibs | `build/lib/` | various | One per OpenCV module |

**Total generated C++ code:** ~68,000 lines across 12 `.inl.hpp` files.

### 12.3 How OpenPnP Repackages for Maven (opencv project)

The `org.openpnp:opencv` project (at `/Volumes/MinistackSSD/claude/jni/opencv/`) repackages the CMake build output into a single Maven JAR:

1. **Upstream JAR extraction** (`maven-antrun-plugin`, generate-sources phase):
   - Extracts `.class` files from `upstream/opencv-490.jar` → `target/classes`
   - Extracts `.java` files from same → `target/upstream-sources`

2. **Java loader compilation** (`maven-compiler-plugin`):
   - Compiles `nu.pattern.OpenCV` (platform detection + library loading)
   - Compiles `nu.pattern.PrintVersion` (smoke test utility)

3. **Resource bundling** (standard Maven resource handling):
   - Native libraries from `src/main/resources/nu/pattern/opencv/<os>/<arch>/` are included in JAR

4. **OSGi bundle packaging** (`maven-bundle-plugin`):
   - Exports: `nu.pattern.*`, `org.opencv.*`
   - Packaging type: `bundle`

**Final JAR structure:**
```
opencv-4.9.0-0.jar
├── nu/pattern/OpenCV.class          (loader)
├── nu/pattern/opencv/
│   ├── linux/x86_64/libopencv_java490.so
│   ├── linux/aarch64/libopencv_java490.so
│   ├── linux/armv7/libopencv_java490.so
│   ├── osx/x86_64/libopencv_java490.dylib
│   ├── osx/aarch64/libopencv_java490.dylib
│   ├── windows/x86_64/opencv_java490.dll
│   └── windows/x86_32/opencv_java490.dll
└── org/opencv/
    ├── core/Core.class, Mat.class, ...
    ├── imgproc/Imgproc.class, ...
    ├── dnn/Dnn.class, Net.class, ...
    └── ...12 module packages
```

### 12.4 How quarkus-opencv Integrates (quarkus-opencv project)

The Quarkus extension (at `/Volumes/MinistackSSD/claude/jni/quarkus-opencv/`) adds three things on top:

1. **Runtime module** (`quarkus-opencv`):
   - Depends on `org.openpnp:opencv`
   - Provides `OpenCVRecorder` (`@Recorder`) that calls `OpenCV.loadLocally()`

2. **Deployment module** (`quarkus-opencv-deployment`):
   - `OpenCVProcessor` with three `@BuildStep` methods:
     - `feature()` → registers "opencv" feature name
     - `nativeJni()` → native image config (only if `-Dnative`):
       - `NativeImageResourceBuildItem` for the platform-specific `.so`/`.dylib`
       - `RuntimeInitializedClassBuildItem` for `nu.pattern.OpenCV` and its 3 inner classes
     - `loadOpenCV()` → `@Record(RUNTIME_INIT)` calls recorder
   - `OpenCVLibraryUtil` duplicates platform detection for build-time resource path resolution

3. **Key implementation detail**: `OpenCVLibraryUtil` must independently map OS/arch to resource paths because `nu.pattern.OpenCV`'s path-resolution methods are private and calling them at build time would trigger class initialization (which must be deferred to runtime).

### 12.5 Per-Module Configuration (gen_dict.json)

Each OpenCV module has a `misc/java/gen_dict.json` that controls code generation:

```json
{
    "class_ignore_list": ["FileNode", "FileStorage"],
    "const_ignore_list": ["CV_.*"],
    "const_private_list": ["CV_MOP_.*"],
    "type_dict": {
        "CustomType": { "j_type": "long", "jn_type": "long", "jni_type": "jlong" }
    },
    "ManualFuncs": {
        "Core.minMaxLoc": { "declaration": "...", "j_code": "...", "jn_code": "..." }
    },
    "missing_consts": {
        "Core": { "CONST_NAME": 42 }
    },
    "module_imports": ["java.lang.String"],
    "module_j_code": "path/to/extra/java/code.in",
    "module_jn_code": "path/to/extra/native/code.in"
}
```

This allows:
- **Ignoring** classes/constants that shouldn't be wrapped
- **Custom type mappings** for library-specific types
- **Manual function implementations** where auto-generation is insufficient
- **Extra Java code injection** into generated classes
- **Extra native code injection** into generated `.inl.hpp` files

### 12.6 Key Handwritten C++ Support Files

Located at `opencv-4.9.0/modules/java/generator/src/cpp/`:

| File | Purpose | Lines |
|------|---------|-------|
| `common.h` | JNI `#include`, logging macros, utility includes | ~30 |
| `opencv_java.cpp` | Master entry point (`#include "opencv_jni.hpp"`) | ~5 |
| `opencv_java.hpp` | JNI helper macros (MATOFINT, GETNATIVEOBJ, LIST_ADD, etc.) | ~50 |
| `converters.h` | Mat ↔ vector conversion function declarations | ~60 |
| `converters.cpp` | Mat ↔ vector conversion implementations (int, float, double, Point, Rect, KeyPoint, DMatch, etc.) | ~300 |
| `listconverters.hpp` | Java List ↔ C++ vector conversions using JNI method IDs | ~100 |
| `Mat.cpp` | Complete Mat class JNI methods (construction, data access, type conversion) | ~700 |
| `utils.cpp` | Miscellaneous JNI utilities | ~50 |

Per-module handwritten files (in `modules/<module>/misc/java/src/cpp/`):
| File | Purpose |
|------|---------|
| `core_manual.cpp` | Manual JNI implementations for Core functions that can't be auto-generated |
| `dnn_converters.cpp` | DNN-specific type converters (Net, Layer, etc.) |
| `features2d_converters.cpp` | Feature2D-specific type converters (KeyPoint, DMatch, etc.) |

### 12.7 OpenCV Compiler Flags (from actual build)

The actual flags used to compile `libopencv_java490.dylib` on macOS ARM64 (Apple Silicon):

```
CXX_DEFINES: -DCVAPI_EXPORTS -D_USE_MATH_DEFINES -D__STDC_CONSTANT_MACROS
             -D__STDC_FORMAT_MACROS -D__STDC_LIMIT_MACROS

CXX_FLAGS:   -fsigned-char -W -Wall -Wreturn-type -Wnon-virtual-dtor
             -Waddress -Wsequence-point -Wformat -Wformat-security
             -Wmissing-declarations -Wmissing-prototypes -Wstrict-prototypes
             -Wundef -Winit-self -Wpointer-arith -Wshadow -Wsign-promo
             -Wuninitialized -Wno-delete-non-virtual-dtor
             -Wno-unnamed-type-template-args -Wno-comment
             -fdiagnostics-show-option -Qunused-arguments
             -Wno-semicolon-before-method-body
             -ffunction-sections -fdata-sections
             -fvisibility=hidden -fvisibility-inlines-hidden
             -O3 -DNDEBUG -std=c++14 -arch arm64 -fPIC

LINK_FLAGS:  -bundle -Wl,-headerpad_max_install_names -Wl,-dead_strip
```

**Key flags explained:**
- `-fvisibility=hidden`: Only symbols explicitly marked `JNIEXPORT` are exported
- `-fPIC`: Required for shared libraries
- `-bundle`: macOS MODULE library type (loaded by `dlopen`, not linked against)
- `-Wl,-dead_strip`: Remove unused code from final binary
- `-std=c++14`: C++ standard used by OpenCV
- `-O3 -DNDEBUG`: Release optimization level

### 12.8 OpenCV Type Mapping Dictionary

The generator maintains a comprehensive type mapping. Key entries:

| C++ Type | Java Type | JNI Type | JNI Signature | Notes |
|----------|-----------|----------|---------------|-------|
| `int` | `int` | `jint` | `I` | Direct |
| `double` | `double` | `jdouble` | `D` | Direct |
| `float` | `float` | `jfloat` | `F` | Direct |
| `bool` | `boolean` | `jboolean` | `Z` | Direct |
| `size_t` | `long` | `jlong` | `J` | Widened |
| `cv::String` | `String` | `jstring` | `Ljava/lang/String;` | UTF conversion |
| `cv::Mat` | `Mat` | `jlong` | `J` | Pointer as long |
| `cv::Mat&` | `Mat` | `jlong` | `J` | Pointer as long |
| `cv::Scalar` | `Scalar` | 4×`jdouble` | `DDDD` | Expanded to 4 doubles |
| `cv::Point` | `Point` | 2×`jdouble` | `DD` | Expanded to 2 doubles |
| `cv::Size` | `Size` | 2×`jdouble` | `DD` | Expanded to 2 doubles |
| `cv::Rect` | `Rect` | 4×`jint` | `IIII` | Expanded to 4 ints |
| `std::vector<int>` | `MatOfInt` | `jlong` | `J` | Via Mat conversion |
| `std::vector<cv::Point>` | `MatOfPoint` | `jlong` | `J` | Via Mat conversion |
| `std::vector<cv::Mat>` | `List<Mat>` | `jobject` | `Ljava/util/List;` | Via List conversion |

**The "Mat of" pattern:** OpenCV maps `std::vector<T>` to specialized `MatOfT` Java classes that extend `Mat`. Data is passed as a `long` (Mat pointer), and converters in `converters.cpp` handle `Mat_to_vector_T()` and `vector_T_to_Mat()` conversions.
