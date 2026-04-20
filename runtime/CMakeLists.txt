cmake_minimum_required(VERSION 3.10)
project(postal4j_jni C)

# Find JNI headers (sets JNI_INCLUDE_DIRS)
find_package(JNI REQUIRED)
include_directories(${JNI_INCLUDE_DIRS})

# Find system-installed libpostal headers and library
find_package(PkgConfig REQUIRED)
pkg_check_modules(LIBPOSTAL REQUIRED libpostal)

# --- Library type selection ---
# MODULE = dynamically loaded plugin (macOS: -bundle flag)
# For JNI: MODULE is correct because Java loads via System.load()
set(__type MODULE)
if(APPLE)
    # macOS Java requires .dylib extension
    set(CMAKE_SHARED_MODULE_SUFFIX ".dylib")
endif()

add_library(postal4j_jni ${__type}
    src/main/c/postal4j_jni.c
)

# Use system-installed libpostal (headers + library)
target_include_directories(postal4j_jni PRIVATE ${LIBPOSTAL_INCLUDE_DIRS})
target_link_directories(postal4j_jni PRIVATE ${LIBPOSTAL_LIBRARY_DIRS})
target_link_libraries(postal4j_jni ${LIBPOSTAL_LIBRARIES})

# Output naming
set_target_properties(postal4j_jni PROPERTIES
    OUTPUT_NAME "postal4j_jni"
)

# Compiler flags
target_compile_options(postal4j_jni PRIVATE
    -fvisibility=hidden
    -fPIC
    -ffunction-sections
    -fdata-sections
)

# Platform-specific linker flags
if(APPLE)
    target_link_options(postal4j_jni PRIVATE
        -Wl,-dead_strip
    )
else()
    target_link_options(postal4j_jni PRIVATE
        -Wl,--gc-sections
    )
endif()
