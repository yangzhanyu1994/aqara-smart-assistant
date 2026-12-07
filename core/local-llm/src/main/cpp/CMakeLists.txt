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
    set(GGML_CPU_KLEIDIAI ON CACHE BOOL "" FORCE)
    set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O3 -ffunction-sections -fdata-sections -march=armv8.2-a+dotprod+fp16+i8mm")
    set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -O3 -ffunction-sections -fdata-sections -march=armv8.2-a+dotprod+fp16+i8mm")

    # 定位 Android NDK 根目录，以复用 NDK 内置 glslc、libvulkan.so 与 SPIRV-Headers
    if(DEFINED ANDROID_NDK AND EXISTS "${ANDROID_NDK}")
        set(_NDK_ROOT "${ANDROID_NDK}")
    elseif(DEFINED CMAKE_TOOLCHAIN_FILE)
        get_filename_component(_TC_DIR1 "${CMAKE_TOOLCHAIN_FILE}" DIRECTORY)
        get_filename_component(_TC_DIR2 "${_TC_DIR1}" DIRECTORY)
        get_filename_component(_NDK_ROOT "${_TC_DIR2}" DIRECTORY)
    else()
        set(_NDK_ROOT "")
    endif()

    find_program(_NDK_GLSLC NAMES glslc glslc.exe
        PATHS
            "${_NDK_ROOT}/shader-tools/darwin-x86_64"
            "${_NDK_ROOT}/shader-tools/darwin-arm64"
            "${_NDK_ROOT}/shader-tools/linux-x86_64"
            "${_NDK_ROOT}/shader-tools/windows-x86_64"
        NO_DEFAULT_PATH
        NO_CMAKE_FIND_ROOT_PATH
    )
    set(_NDK_SPIRV_INCLUDE "${_NDK_ROOT}/sources/third_party/shaderc/third_party/spirv-tools/external/spirv-headers/include")
    find_library(_NDK_VULKAN_LIB NAMES vulkan)

    if(DEFINED VULKAN_HEADERS_DIR
       AND EXISTS "${VULKAN_HEADERS_DIR}/include/vulkan/vulkan.hpp"
       AND _NDK_GLSLC
       AND EXISTS "${_NDK_SPIRV_INCLUDE}/spirv/unified1/spirv.hpp"
       AND _NDK_VULKAN_LIB)
        set(_SPIRV_CMAKE_DIR "${CMAKE_CURRENT_BINARY_DIR}/spirv-headers-cmake")
        file(MAKE_DIRECTORY "${_SPIRV_CMAKE_DIR}")
        file(WRITE "${_SPIRV_CMAKE_DIR}/SPIRV-HeadersConfig.cmake"
"if(NOT TARGET SPIRV-Headers::SPIRV-Headers)
    add_library(SPIRV-Headers::SPIRV-Headers INTERFACE IMPORTED)
    set_target_properties(SPIRV-Headers::SPIRV-Headers PROPERTIES
        INTERFACE_INCLUDE_DIRECTORIES \"${_NDK_SPIRV_INCLUDE}\"
    )
endif()
set(SPIRV-Headers_FOUND TRUE)
")
        unset(_HOST_C_COMPILER CACHE)
        unset(_HOST_CXX_COMPILER CACHE)
        find_program(_HOST_C_COMPILER NAMES clang gcc cc PATHS /usr/bin /usr/local/bin /opt/homebrew/bin NO_DEFAULT_PATH NO_CMAKE_FIND_ROOT_PATH)
        find_program(_HOST_CXX_COMPILER NAMES clang++ g++ c++ PATHS /usr/bin /usr/local/bin /opt/homebrew/bin NO_DEFAULT_PATH NO_CMAKE_FIND_ROOT_PATH)
        if(_HOST_C_COMPILER AND _HOST_CXX_COMPILER)
            set(_HOST_TOOLCHAIN_FILE "${CMAKE_CURRENT_BINARY_DIR}/vulkan-host-toolchain.cmake")
            file(WRITE "${_HOST_TOOLCHAIN_FILE}"
"set(CMAKE_BUILD_TYPE Release)
set(CMAKE_C_FLAGS -O2)
set(CMAKE_CXX_FLAGS -O2)
set(CMAKE_FIND_ROOT_PATH_MODE_PROGRAM NEVER)
set(CMAKE_FIND_ROOT_PATH_MODE_LIBRARY NEVER)
set(CMAKE_FIND_ROOT_PATH_MODE_INCLUDE NEVER)
set(CMAKE_C_COMPILER \"${_HOST_C_COMPILER}\")
set(CMAKE_CXX_COMPILER \"${_HOST_CXX_COMPILER}\")
")
            set(GGML_VULKAN_SHADERS_GEN_TOOLCHAIN "${_HOST_TOOLCHAIN_FILE}" CACHE FILEPATH "" FORCE)
        endif()

        if(CMAKE_MAKE_PROGRAM AND EXISTS "${LLAMA_CPP_DIR}/ggml/src/ggml-vulkan/CMakeLists.txt")
            file(READ "${LLAMA_CPP_DIR}/ggml/src/ggml-vulkan/CMakeLists.txt" _GGML_VK_CMAKE)
            string(FIND "${_GGML_VK_CMAKE}" "-DCMAKE_MAKE_PROGRAM=" _HAS_MAKE_PROG)
            if(_HAS_MAKE_PROG EQUAL -1)
                string(REPLACE
                    "-DCMAKE_BUILD_TYPE=$<CONFIG>"
                    "-DCMAKE_BUILD_TYPE=$<CONFIG>\n                   -DCMAKE_MAKE_PROGRAM=\${CMAKE_MAKE_PROGRAM}"
                    _GGML_VK_CMAKE_PATCHED
                    "${_GGML_VK_CMAKE}"
                )
                file(WRITE "${LLAMA_CPP_DIR}/ggml/src/ggml-vulkan/CMakeLists.txt" "${_GGML_VK_CMAKE_PATCHED}")
            endif()
        endif()

        list(APPEND CMAKE_FIND_ROOT_PATH "${VULKAN_HEADERS_DIR}" "${_SPIRV_CMAKE_DIR}" "${_NDK_ROOT}")
        set(SPIRV-Headers_DIR "${_SPIRV_CMAKE_DIR}" CACHE PATH "" FORCE)
        set(Vulkan_INCLUDE_DIR "${VULKAN_HEADERS_DIR}/include" CACHE PATH "" FORCE)
        set(Vulkan_LIBRARY "${_NDK_VULKAN_LIB}" CACHE FILEPATH "" FORCE)
        set(Vulkan_GLSLC_EXECUTABLE "${_NDK_GLSLC}" CACHE FILEPATH "" FORCE)
        set(GGML_VULKAN_SPIRV_INCLUDE_DIR "${_NDK_SPIRV_INCLUDE}" CACHE PATH "" FORCE)
        set(GGML_VULKAN ON CACHE BOOL "" FORCE)
        message(STATUS "Enabled Android ARM64 Vulkan backend (glslc=${_NDK_GLSLC})")
    else()
        set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
        message(WARNING "Vulkan dependencies incomplete on arm64-v8a; falling back to CPU+KleidiAI")
    endif()
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
    set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
    set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O3 -ffunction-sections -fdata-sections")
    set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -O3 -ffunction-sections -fdata-sections")
endif()

add_subdirectory("${LLAMA_CPP_DIR}" build-llama EXCLUDE_FROM_ALL)

if(GGML_VULKAN AND TARGET ggml-vulkan AND DEFINED VULKAN_HEADERS_DIR)
    target_include_directories(ggml-vulkan BEFORE PRIVATE "${VULKAN_HEADERS_DIR}/include")
endif()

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
