# Whisper speech-to-text for badge-mic audio (docs/zrun-protocol.md section 14).
# whisper.cpp (MIT) is fetched at a pinned release instead of being copied into the repo.
cmake_minimum_required(VERSION 3.22)
project(badgewhisper C CXX)

# Always optimise: a Debug (-O0) whisper.cpp is far too slow to use, even in debug builds of the app.
set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
# Pixel 10 (Tensor G5) and any recent arm64 phone: dot product and fp16 arithmetic.
set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)

include(FetchContent)
FetchContent_Declare(
    whisper
    URL https://github.com/ggml-org/whisper.cpp/archive/refs/tags/v1.9.6.tar.gz
    URL_HASH SHA256=7ab15dc88022d2425ad94dcffd8abbf1b6d7018089b4e48d6b40780738e0b445
)
FetchContent_MakeAvailable(whisper)

add_library(badgewhisper SHARED whisper_jni.cpp)
target_link_libraries(badgewhisper PRIVATE whisper log)
