cmake_minimum_required(VERSION 3.22)
project(hushcast_native C CXX)

# Native JNI libraries:
# - libhushcast_llama.so (+ _dp / _i8mm variants): Qwen3 embeddings via llama.cpp
# - libhushcast_audio.so: off-heap PCM buffer, NEON polyphase resampler, FFT, dr_mp3, and ORT C API Tagger bridge
include(ExternalProject)
find_package(Threads REQUIRED)

set(LLAMA_TAG "b11671" CACHE STRING "llama.cpp release tag")
set(HUSHCAST_ARM_ARCH "armv8-a" CACHE STRING "CPU features for Android arm64 builds")

set(COMMON_ARGS
    -DCMAKE_BUILD_TYPE=Release
    -DBUILD_SHARED_LIBS=OFF
    -DCMAKE_POSITION_INDEPENDENT_CODE=ON
    -DCMAKE_INSTALL_LIBDIR=lib
    -DGGML_OPENMP=OFF)
if(ANDROID)
    list(APPEND COMMON_ARGS
        -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE}
        -DANDROID_ABI=${ANDROID_ABI}
        -DANDROID_PLATFORM=${ANDROID_PLATFORM}
        -DANDROID_STL=${ANDROID_STL}
        -DGGML_NATIVE=OFF
        -DGGML_CPU_ARM_ARCH=${HUSHCAST_ARM_ARCH})
else()
    list(APPEND COMMON_ARGS -DGGML_NATIVE=ON)
endif()

if(CMAKE_MAKE_PROGRAM)
    list(APPEND COMMON_ARGS -DCMAKE_MAKE_PROGRAM=${CMAKE_MAKE_PROGRAM})
endif()

set(GGML_LIBS libggml.a libggml-cpu.a libggml-base.a)

set(EXTRACT_TS "")
if(CMAKE_VERSION VERSION_GREATER_EQUAL 3.24)
    set(EXTRACT_TS DOWNLOAD_EXTRACT_TIMESTAMP TRUE)
endif()

set(LLAMA_PREFIX ${CMAKE_BINARY_DIR}/llama-install)
set(LLAMA_LIBS ${LLAMA_PREFIX}/lib/libllama.a)
foreach(l ${GGML_LIBS})
    list(APPEND LLAMA_LIBS ${LLAMA_PREFIX}/lib/${l})
endforeach()
ExternalProject_Add(llama_ext
    URL https://github.com/ggml-org/llama.cpp/archive/refs/tags/${LLAMA_TAG}.tar.gz
    URL_HASH SHA256=dbbbf2509a404ff5479bce0507360fb0e1ff655811974fe5e79e4312a2902c52
    ${EXTRACT_TS}
    CMAKE_ARGS ${COMMON_ARGS} -DCMAKE_INSTALL_PREFIX=${LLAMA_PREFIX}
        -DLLAMA_BUILD_COMMON=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_TOOLS=OFF
        -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_SERVER=OFF -DLLAMA_BUILD_APP=OFF -DLLAMA_OPENSSL=OFF
    BUILD_BYPRODUCTS ${LLAMA_LIBS})

if(NOT ANDROID)
    find_package(JNI REQUIRED)
endif()

function(jni_library name source ext prefix libs)
    add_library(${name} SHARED ${source})
    add_dependencies(${name} ${ext})
    target_compile_features(${name} PRIVATE cxx_std_17)
    target_compile_options(${name} PRIVATE -O2 -ffunction-sections -fdata-sections -fvisibility=hidden)
    target_include_directories(${name} PRIVATE ${prefix}/include ${JNI_INCLUDE_DIRS})
    target_link_libraries(${name} PRIVATE -Wl,--start-group ${libs} -Wl,--end-group
        Threads::Threads ${CMAKE_DL_LIBS} m)
    if(ANDROID)
        target_link_libraries(${name} PRIVATE log)
    endif()
    target_link_options(${name} PRIVATE -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,--strip-debug)
endfunction()

jni_library(hushcast_llama llama_jni.cpp llama_ext ${LLAMA_PREFIX} "${LLAMA_LIBS}")

# Lightweight audio helpers + ONNX Runtime C API Tagger bridge (~200 KB).
add_library(hushcast_audio SHARED audio_jni.cpp tagger_jni.cpp)
target_compile_features(hushcast_audio PRIVATE cxx_std_17)
target_compile_options(hushcast_audio PRIVATE -O2 -ffunction-sections -fdata-sections -fvisibility=hidden)
target_include_directories(hushcast_audio PRIVATE ${CMAKE_CURRENT_SOURCE_DIR} ${JNI_INCLUDE_DIRS})
target_link_libraries(hushcast_audio PRIVATE ${CMAKE_DL_LIBS} m)
if(ANDROID)
    target_link_libraries(hushcast_audio PRIVATE log)
endif()
target_link_options(hushcast_audio PRIVATE -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,--strip-debug)

if(ANDROID AND ANDROID_ABI STREQUAL "arm64-v8a")
    set(DP_COMMON_ARGS
        -DCMAKE_BUILD_TYPE=Release
        -DBUILD_SHARED_LIBS=OFF
        -DCMAKE_POSITION_INDEPENDENT_CODE=ON
        -DCMAKE_INSTALL_LIBDIR=lib
        -DGGML_OPENMP=OFF
        -DGGML_CPU_KLEIDIAI=ON
        -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE}
        -DANDROID_ABI=${ANDROID_ABI}
        -DANDROID_PLATFORM=${ANDROID_PLATFORM}
        -DANDROID_STL=${ANDROID_STL}
        -DGGML_NATIVE=OFF
        -DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod)
    if(CMAKE_MAKE_PROGRAM)
        list(APPEND DP_COMMON_ARGS -DCMAKE_MAKE_PROGRAM=${CMAKE_MAKE_PROGRAM})
    endif()

    set(LLAMA_DP_PREFIX ${CMAKE_BINARY_DIR}/llama-dp-install)
    set(LLAMA_DP_LIBS ${LLAMA_DP_PREFIX}/lib/libllama.a ${LLAMA_DP_PREFIX}/lib/libkleidiai.a)
    foreach(l ${GGML_LIBS})
        list(APPEND LLAMA_DP_LIBS ${LLAMA_DP_PREFIX}/lib/${l})
    endforeach()
    ExternalProject_Add(llama_ext_dp
        URL https://github.com/ggml-org/llama.cpp/archive/refs/tags/${LLAMA_TAG}.tar.gz
        URL_HASH SHA256=dbbbf2509a404ff5479bce0507360fb0e1ff655811974fe5e79e4312a2902c52
        ${EXTRACT_TS}
        CMAKE_ARGS ${DP_COMMON_ARGS} -DCMAKE_INSTALL_PREFIX=${LLAMA_DP_PREFIX}
            -DLLAMA_BUILD_COMMON=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_TOOLS=OFF
            -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_SERVER=OFF -DLLAMA_BUILD_APP=OFF -DLLAMA_OPENSSL=OFF
        BUILD_BYPRODUCTS ${LLAMA_DP_LIBS})

    jni_library(hushcast_llama_dp llama_jni.cpp llama_ext_dp ${LLAMA_DP_PREFIX} "${LLAMA_DP_LIBS}")

    # Modern Android arm64-v8a SoCs (Snapdragon 8 Gen 1+, Tensor G2+, Dimensity 9000+) support
    # dotprod + fp16 + i8mm + Arm KleidiAI microkernels, giving faster Q4_K_M / Q5_1 matmuls
    # with identical output.
    set(I8MM_COMMON_ARGS
        -DCMAKE_BUILD_TYPE=Release
        -DBUILD_SHARED_LIBS=OFF
        -DCMAKE_POSITION_INDEPENDENT_CODE=ON
        -DCMAKE_INSTALL_LIBDIR=lib
        -DGGML_OPENMP=OFF
        -DGGML_CPU_KLEIDIAI=ON
        -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE}
        -DANDROID_ABI=${ANDROID_ABI}
        -DANDROID_PLATFORM=${ANDROID_PLATFORM}
        -DANDROID_STL=${ANDROID_STL}
        -DGGML_NATIVE=OFF
        -DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16+i8mm)
    if(CMAKE_MAKE_PROGRAM)
        list(APPEND I8MM_COMMON_ARGS -DCMAKE_MAKE_PROGRAM=${CMAKE_MAKE_PROGRAM})
    endif()

    # Qwen3 embeddings stay on KleidiAI + i8mm CPU across all tiers (~1-1.5 min on device,
    # avoids mobile Vulkan shader-compile overhead and PowerVR/Adreno VRAM pressure).
    set(LLAMA_I8MM_PREFIX ${CMAKE_BINARY_DIR}/llama-i8mm-install)
    set(LLAMA_I8MM_LIBS ${LLAMA_I8MM_PREFIX}/lib/libllama.a ${LLAMA_I8MM_PREFIX}/lib/libkleidiai.a)
    foreach(l ${GGML_LIBS})
        list(APPEND LLAMA_I8MM_LIBS ${LLAMA_I8MM_PREFIX}/lib/${l})
    endforeach()
    ExternalProject_Add(llama_ext_i8mm
        URL https://github.com/ggml-org/llama.cpp/archive/refs/tags/${LLAMA_TAG}.tar.gz
        URL_HASH SHA256=dbbbf2509a404ff5479bce0507360fb0e1ff655811974fe5e79e4312a2902c52
        ${EXTRACT_TS}
        CMAKE_ARGS ${I8MM_COMMON_ARGS} -DGGML_VULKAN=OFF -DCMAKE_INSTALL_PREFIX=${LLAMA_I8MM_PREFIX}
            -DLLAMA_BUILD_COMMON=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_TOOLS=OFF
            -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_SERVER=OFF -DLLAMA_BUILD_APP=OFF -DLLAMA_OPENSSL=OFF
        BUILD_BYPRODUCTS ${LLAMA_I8MM_LIBS})

    jni_library(hushcast_llama_i8mm llama_jni.cpp llama_ext_i8mm ${LLAMA_I8MM_PREFIX} "${LLAMA_I8MM_LIBS}")
endif()
