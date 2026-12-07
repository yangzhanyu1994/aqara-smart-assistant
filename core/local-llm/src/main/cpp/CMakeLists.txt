cmake_minimum_required(VERSION 3.22.1)

project("minicpm_llama" VERSION 1.0.0 LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(NOT DEFINED LLAMA_CPP_DIR OR NOT EXISTS "${LLAMA_CPP_DIR}/CMakeLists.txt")
    message(FATAL_ERROR "LLAMA_CPP_DIR is missing or invalid: ${LLAMA_CPP_DIR}")
endif()

if(ANDROID_ABI STREQUAL "arm64-v8a")
    # 兼容 Android ARMv8.2-A + dotprod + fp16 + i8mm（适配三星 W25 骁龙终端矩阵加速）
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16+i8mm" CACHE STRING "" FORCE)
    set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O3 -ffunction-sections -fdata-sections -march=armv8.2-a+dotprod+fp16+i8mm")
    set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -O3 -ffunction-sections -fdata-sections -march=armv8.2-a+dotprod+fp16+i8mm")
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O3 -ffunction-sections -fdata-sections")
    set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -O3 -ffunction-sections -fdata-sections")
endif()

add_subdirectory("${LLAMA_CPP_DIR}" build-llama EXCLUDE_FROM_ALL)

add_library(minicpm_llama SHARED
    minicpm_jni.cpp
)

target_include_directories(minicpm_llama PRIVATE
    "${LLAMA_CPP_DIR}/include"
    "${LLAMA_CPP_DIR}/ggml/include"
)

target_link_libraries(minicpm_llama PRIVATE
    llama
    ggml
    android
    log
)

target_link_options(minicpm_llama PRIVATE
    -Wl,--gc-sections
    -Wl,--exclude-libs,ALL
    -Wl,--strip-all
)
