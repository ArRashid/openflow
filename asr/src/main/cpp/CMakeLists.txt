cmake_minimum_required(VERSION 3.22.1)

project(openflow_asr VERSION 0.2.0 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

# Link the vendored libtinyasr.a for this ABI into libopenflow_asr.so.
# The .a is produced by the cargo Exec tasks in asr/build.gradle.kts.
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(TINYASR_TRIPLE "aarch64-linux-android")
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(TINYASR_TRIPLE "x86_64-linux-android")
else()
    message(FATAL_ERROR "openflow_asr: unsupported ABI '${ANDROID_ABI}' (build the cargo .a first)")
endif()

# asr/src/main/cpp -> repo root is 4 levels up from CMAKE_SOURCE_DIR
get_filename_component(REPO_ROOT "${CMAKE_SOURCE_DIR}/../../../.." ABSOLUTE)
set(TINYASR_DIR "${REPO_ROOT}/third_party/tinyasr")
set(TINYASR_HEADER "${TINYASR_DIR}/include/tinyasr.h")
set(TINYASR_A "${TINYASR_DIR}/target/${TINYASR_TRIPLE}/release/libtinyasr.a")

if(NOT EXISTS "${TINYASR_HEADER}")
    message(FATAL_ERROR "openflow_asr: missing vendored header ${TINYASR_HEADER}")
endif()
if(NOT EXISTS "${TINYASR_A}")
    message(FATAL_ERROR
        "openflow_asr: missing ${TINYASR_A} — build it first via ./gradlew :asr:cargoNdkArm64 (and cargoNdkX8664)")
endif()

add_library(tinyasr STATIC IMPORTED GLOBAL)
set_target_properties(tinyasr PROPERTIES
    IMPORTED_LOCATION "${TINYASR_A}"
    INTERFACE_INCLUDE_DIRECTORIES "${TINYASR_DIR}/include")

add_library(openflow_asr SHARED openflow_asr.cpp)
target_include_directories(openflow_asr PRIVATE "${TINYASR_DIR}/include")
target_link_libraries(openflow_asr PRIVATE tinyasr android)
