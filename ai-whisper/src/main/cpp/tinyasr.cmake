set(TINYASR_SOURCE "${MOTD_ROOT}/third_party/ai/tinyasr")
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(TINYASR_TARGET aarch64-linux-android)
else()
    set(TINYASR_TARGET x86_64-linux-android)
endif()
string(TOUPPER "${TINYASR_TARGET}" TINYASR_TARGET_ENV)
string(REPLACE "-" "_" TINYASR_TARGET_ENV "${TINYASR_TARGET_ENV}")

if(NOT MOTD_TINYASR_RUST_VERSION)
    message(FATAL_ERROR "MOTD_TINYASR_RUST_VERSION must be pinned in third_party/ai/source.lock")
endif()
if(MOTD_RUST_TOOLCHAIN_BIN)
    find_program(TINYASR_CARGO cargo PATHS "${MOTD_RUST_TOOLCHAIN_BIN}" NO_DEFAULT_PATH REQUIRED NO_CACHE)
    find_program(TINYASR_RUSTC rustc PATHS "${MOTD_RUST_TOOLCHAIN_BIN}" NO_DEFAULT_PATH REQUIRED NO_CACHE)
else()
    find_program(TINYASR_CARGO cargo REQUIRED NO_CACHE)
    find_program(TINYASR_RUSTC rustc REQUIRED NO_CACHE)
endif()
set(TINYASR_TOOLCHAIN "${CMAKE_COMMAND}" -E env "RUSTUP_TOOLCHAIN=${MOTD_TINYASR_RUST_VERSION}")
foreach(tool IN ITEMS CARGO RUSTC)
    execute_process(COMMAND ${TINYASR_TOOLCHAIN} "${TINYASR_${tool}}" --version
        OUTPUT_VARIABLE version OUTPUT_STRIP_TRAILING_WHITESPACE RESULT_VARIABLE status)
    string(REPLACE " " ";" version_fields "${version}")
    if(NOT status EQUAL 0 OR NOT version_fields)
        message(FATAL_ERROR "Unable to run TinyASR ${tool}; install Rust ${MOTD_TINYASR_RUST_VERSION}")
    endif()
    list(GET version_fields 1 actual_version)
    if(NOT actual_version STREQUAL MOTD_TINYASR_RUST_VERSION)
        message(FATAL_ERROR "TinyASR requires Rust ${MOTD_TINYASR_RUST_VERSION}, found ${version}")
    endif()
endforeach()
execute_process(COMMAND ${TINYASR_TOOLCHAIN} "${TINYASR_RUSTC}" --target "${TINYASR_TARGET}" --print target-libdir
    OUTPUT_VARIABLE TINYASR_STD_DIR OUTPUT_STRIP_TRAILING_WHITESPACE COMMAND_ERROR_IS_FATAL ANY)
file(GLOB TINYASR_STD "${TINYASR_STD_DIR}/libstd-*.rlib")
if(NOT TINYASR_STD)
    message(FATAL_ERROR "TinyASR requires the Rust standard library for ${TINYASR_TARGET}")
endif()

# Cargo and the archive are confined to this ABI/variant's existing CMake build directory.
set(TINYASR_BUILD "${CMAKE_CURRENT_BINARY_DIR}/tinyasr")
set(TINYASR_ARCHIVE "${TINYASR_BUILD}/${TINYASR_TARGET}/release/libtinyasr.a")
file(GLOB_RECURSE TINYASR_RUST_SOURCES CONFIGURE_DEPENDS "${TINYASR_SOURCE}/src/*.rs")
string(ASCII 31 RUST_FLAG_SEPARATOR)
string(JOIN "${RUST_FLAG_SEPARATOR}" TINYASR_RUST_FLAGS
    "--remap-path-prefix=${TINYASR_SOURCE}=/tinyasr"
    "--remap-path-prefix=${CMAKE_CURRENT_BINARY_DIR}=/motd-whisper"
    "-Clink-arg=--target=${TINYASR_TARGET}${CMAKE_SYSTEM_VERSION}")
add_custom_command(
    OUTPUT "${TINYASR_ARCHIVE}"
    COMMAND ${TINYASR_TOOLCHAIN}
        "CARGO_HOME=${TINYASR_BUILD}/cargo-home"
        "CARGO_INCREMENTAL=0"
        "CARGO_ENCODED_RUSTFLAGS=${TINYASR_RUST_FLAGS}"
        "CARGO_TARGET_${TINYASR_TARGET_ENV}_LINKER=${CMAKE_C_COMPILER}"
        "RUSTC=${TINYASR_RUSTC}" "RUSTC_WRAPPER=" "RUSTC_WORKSPACE_WRAPPER="
        "${TINYASR_CARGO}" build --frozen --lib --release --features c-api
        --manifest-path "${TINYASR_SOURCE}/Cargo.toml" --target-dir "${TINYASR_BUILD}" --target "${TINYASR_TARGET}"
    COMMAND "${CMAKE_COMMAND}" -E touch_nocreate "${TINYASR_ARCHIVE}"
    DEPENDS ${TINYASR_RUST_SOURCES} "${TINYASR_SOURCE}/Cargo.toml" "${TINYASR_SOURCE}/Cargo.lock"
        "${CMAKE_CURRENT_LIST_FILE}" "${TINYASR_CARGO}" "${TINYASR_RUSTC}" ${TINYASR_STD}
    COMMENT "Building pinned TinyASR for ${ANDROID_ABI}"
    VERBATIM)
add_custom_target(tinyasr_archive DEPENDS "${TINYASR_ARCHIVE}")
add_library(tinyasr STATIC IMPORTED)
set_target_properties(tinyasr PROPERTIES
    IMPORTED_LOCATION "${TINYASR_ARCHIVE}"
    INTERFACE_INCLUDE_DIRECTORIES "${TINYASR_SOURCE}/include")
add_dependencies(tinyasr tinyasr_archive)
