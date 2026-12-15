cmake_minimum_required(VERSION 3.31.6)
project(motd_nemotron LANGUAGES C CXX)
if(NOT ANDROID OR NOT ANDROID_ABI MATCHES "^(arm64-v8a|x86_64)$")
    message(FATAL_ERROR "motd_nemotron requires Android arm64-v8a or x86_64")
endif()

get_filename_component(MOTD_ROOT "${CMAKE_CURRENT_LIST_DIR}/../../../.." ABSOLUTE)
set(source "${MOTD_ROOT}/third_party/ai/transcribe")
# SHA-256 of LC_ALL=C sorted sha256sum lines, relative to the vendored CPU tree.
file(GLOB_RECURSE files RELATIVE "${source}" "${source}/*")
list(SORT files)
set(manifest "")
foreach(path IN LISTS files)
    file(SHA256 "${source}/${path}" digest)
    string(APPEND manifest "${digest}  ${path}\n")
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${source}/${path}")
endforeach()
string(SHA256 tree "${manifest}")
if(NOT tree STREQUAL MOTD_CPU_TREE_SHA256)
    message(FATAL_ERROR "transcribe.cpp CPU sources do not match third_party/ai/source.lock")
endif()

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_C_VISIBILITY_PRESET hidden)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)
set(CMAKE_VISIBILITY_INLINES_HIDDEN ON)
add_compile_options("-ffile-prefix-map=${MOTD_ROOT}=.")
if(CMAKE_BUILD_TYPE STREQUAL "Debug")
    add_compile_options("${MOTD_DEBUG_OPTIMIZATION}")
endif()

# Do not stamp a parent checkout's git hash/dirty state into GGML.
set(GIT_EXE OFF CACHE FILEPATH "" FORCE)
set(GGML_BUILD_COMMIT "${MOTD_GGML_COMMIT}")
foreach(flag TRANSCRIBE_BUILD_TESTS TRANSCRIBE_BUILD_EXAMPLES TRANSCRIBE_BUILD_TOOLS
        TRANSCRIBE_BUILD_SHARED TRANSCRIBE_GGML_BACKEND_DL TRANSCRIBE_USE_OPENMP
        TRANSCRIBE_USE_SYSTEM_BLAS TRANSCRIBE_CUDA TRANSCRIBE_METAL TRANSCRIBE_HIP
        TRANSCRIBE_VULKAN GGML_NATIVE GGML_CCACHE GGML_OPENMP GGML_BACKEND_DL
        GGML_CPU_KLEIDIAI GGML_OPENCL GGML_SYCL GGML_RPC GGML_BLAS)
    set(${flag} OFF CACHE BOOL "" FORCE)
endforeach()
set(TRANSCRIBE_X86_CONSERVATIVE ON CACHE BOOL "" FORCE)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_CPU_ARM_ARCH "armv8-a" CACHE STRING "" FORCE)
endif()
add_subdirectory("${source}" transcribe EXCLUDE_FROM_ALL)
# The upstream target's public include path assumes a standalone build.
target_include_directories(transcribe PUBLIC "${source}/include")
add_library(motd_nemotron SHARED nemotron_jni.cpp)
target_link_libraries(motd_nemotron PRIVATE transcribe dl m)
target_link_options(motd_nemotron PRIVATE "LINKER:--build-id=none" "LINKER:--exclude-libs,ALL" "LINKER:--no-undefined")
