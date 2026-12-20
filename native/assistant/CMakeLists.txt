cmake_minimum_required(VERSION 3.22)
project(duck_assist LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(BUILD_SHARED_LIBS OFF)
foreach(feature IN ITEMS BUILD_COMMON BUILD_TESTS BUILD_TOOLS BUILD_EXAMPLES BUILD_SERVER
        BUILD_APP BUILD_UI BUILD_MTMD OPENSSL LLGUIDANCE)
    set(LLAMA_${feature} OFF CACHE BOOL "" FORCE)
endforeach()
foreach(feature IN ITEMS NATIVE OPENMP BLAS LLAMAFILE BACKEND_DL CPU_ALL_VARIANTS
        BUILD_TESTS BUILD_EXAMPLES CCACHE RPC)
    set(GGML_${feature} OFF CACHE BOOL "" FORCE)
endforeach()
if(ANDROID)
    # No feature assumptions beyond Android's arm64-v8a ABI.
    set(GGML_CPU_ARM_ARCH armv8-a CACHE STRING "" FORCE)
    add_compile_options(-ffunction-sections -fdata-sections -fvisibility=hidden)
endif()
if(NOT IS_DIRECTORY "${LLAMA_SOURCE}/src")
    message(FATAL_ERROR "Missing pinned llama.cpp source")
endif()
add_subdirectory("${LLAMA_SOURCE}" llama EXCLUDE_FROM_ALL)

if(ANDROID)
    add_library(duck_assist SHARED classifier.cpp)
    target_link_options(duck_assist PRIVATE -Wl,--exclude-libs,ALL -Wl,--gc-sections
        -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384)
    target_link_libraries(duck_assist PRIVATE llama android log)
    # Optional ARM64 benchmark using the exact Android decoder. Never packaged in the APK.
    add_executable(duck_diagnosis_eval EXCLUDE_FROM_ALL classifier.cpp)
    target_compile_definitions(duck_diagnosis_eval PRIVATE DUCKY_EVAL_CLI=1)
    target_link_options(duck_diagnosis_eval PRIVATE -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384)
    target_link_libraries(duck_diagnosis_eval PRIVATE llama android log)
else()
    add_executable(duck_assist classifier.cpp)
    target_link_libraries(duck_assist PRIVATE llama)
endif()
