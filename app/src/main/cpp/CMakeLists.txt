cmake_minimum_required(VERSION 3.31.6)
project(kavern_native LANGUAGES C CXX)

include(FetchContent)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
# Optimized native kernels for Android builds.
add_compile_options(-O3)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Android CPU backend plus optional Vulkan GPU offload.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_UI OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_MTMD OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
# ARMv7 devices use the portable NEON CPU backend; Vulkan is kept for
# 64-bit Android ABIs where the NDK loader/backend path is configured.
if(ANDROID AND ANDROID_ABI STREQUAL "armeabi-v7a")
    set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
    set(GGML_CPU_ARM_ARCH "armv7-a" CACHE STRING "" FORCE)
    set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
    set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
    set(GGML_CPU_REPACK ON CACHE BOOL "" FORCE)
    add_compile_options(-mfpu=neon)
elseif(ANDROID AND ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_VULKAN ON CACHE BOOL "" FORCE)
    set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
    # KleidiAI supplies ARM-optimized kernels when runtime CPU features permit.
    set(GGML_CPU_KLEIDIAI ON CACHE BOOL "" FORCE)
    set(GGML_CPU_REPACK ON CACHE BOOL "" FORCE)
else()
    set(GGML_VULKAN ON CACHE BOOL "" FORCE)
endif()

if(ANDROID)
    set(_vulkan_host "linux-x86_64")
    if(GGML_VULKAN AND ANDROID_ABI STREQUAL "arm64-v8a")
        set(_vulkan_arch "aarch64-linux-android")
    elseif(GGML_VULKAN AND ANDROID_ABI STREQUAL "x86_64")
        set(_vulkan_arch "x86_64-linux-android")
    endif()
    if(GGML_VULKAN)
        set(_ndk_sysroot "${CMAKE_ANDROID_NDK}/toolchains/llvm/prebuilt/${_vulkan_host}/sysroot")
        if(DEFINED ENV{VULKAN_HEADERS_INCLUDE_DIR} AND EXISTS "$ENV{VULKAN_HEADERS_INCLUDE_DIR}/vulkan/vulkan.hpp")
            set(Vulkan_INCLUDE_DIR "$ENV{VULKAN_HEADERS_INCLUDE_DIR}" CACHE PATH "" FORCE)
        else()
            message(FATAL_ERROR "Vulkan-Hpp headers not found. Set VULKAN_HEADERS_INCLUDE_DIR to a directory containing vulkan/vulkan.hpp.")
        endif()
        set(_vulkan_loader_stub "${_ndk_sysroot}/usr/lib/${_vulkan_arch}/28/libvulkan.so")
        if(NOT EXISTS "${_vulkan_loader_stub}")
            message(FATAL_ERROR "Android API 28 Vulkan loader stub not found: ${_vulkan_loader_stub}")
        endif()
        set(Vulkan_LIBRARY "${_vulkan_loader_stub}" CACHE FILEPATH "" FORCE)
        set(Vulkan_GLSLC_EXECUTABLE "$ENV{VULKAN_GLSLC_EXECUTABLE}" CACHE FILEPATH "")
        set(SPIRV-Headers_DIR "$ENV{SPIRV_HEADERS_CMAKE_DIR}" CACHE PATH "")
    endif()
endif()
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)

FetchContent_Declare(
    llama_cpp
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG a956a852c9c8bc1fb07206364838ddef299178c0
    GIT_SHALLOW FALSE
    GIT_PROGRESS TRUE
)
FetchContent_MakeAvailable(llama_cpp)

# Android cross-compilation must explicitly pass the host-installed, header-only
# Vulkan-Hpp include directory to the Vulkan backend target.
if(ANDROID AND GGML_VULKAN AND TARGET ggml-vulkan)
    target_include_directories(ggml-vulkan SYSTEM PRIVATE "$ENV{VULKAN_HEADERS_INCLUDE_DIR}")
endif()

add_library(pocketbrain_native SHARED native-lib.cpp)
target_include_directories(pocketbrain_native PRIVATE
    ${llama_cpp_SOURCE_DIR}/include
)
find_library(android-lib android)
find_library(log-lib log)

target_link_libraries(pocketbrain_native PRIVATE
    llama
    ${android-lib}
    ${log-lib}
)
target_compile_features(pocketbrain_native PRIVATE cxx_std_17)
target_compile_options(pocketbrain_native PRIVATE -O2 -Wall -Wextra)
