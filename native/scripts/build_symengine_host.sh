#!/usr/bin/env bash
# 批次 51：宿主机（linux x86_64）编译 SymEngine + JNI 胶水 → JVM 单测用 libsymengine_jni.so。
set -euo pipefail

source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/symengine_common.sh"

ensure_symengine_source
ensure_boost_headers
write_boost_shim

BUILD_DIR="${SYMENGINE_CACHE_DIR}/build-host"
symengine_configure_and_build "${BUILD_DIR}"

CXX="${CXX:-g++}"
if ! command -v "${CXX}" >/dev/null 2>&1; then
    log "missing host C++ compiler: ${CXX}"
    exit 1
fi

if [ -z "${JAVA_HOME:-}" ] || [ ! -f "${JAVA_HOME}/include/jni.h" ]; then
    JAVAC_BIN="$(command -v javac || true)"
    if [ -n "${JAVAC_BIN}" ]; then
        JAVA_HOME="$(dirname "$(dirname "$(readlink -f "${JAVAC_BIN}")")")"
    fi
fi
if [ -z "${JAVA_HOME:-}" ] || [ ! -f "${JAVA_HOME}/include/jni.h" ]; then
    log "jni.h not found; set JAVA_HOME (current=${JAVA_HOME:-unset})"
    exit 1
fi

OUT_DIR="${REPO_ROOT}/native/app/src/test/resources/native/linux-x86_64"
OUT="${OUT_DIR}/libsymengine_jni.so"
mkdir -p "${OUT_DIR}"

mapfile -t INCLUDES < <(symengine_include_flags "${BUILD_DIR}")

JNI_START=$(date +%s)
"${CXX}" -shared -fPIC -Os -flto \
    -ffunction-sections -fdata-sections -fvisibility=hidden \
    -DSYMENGINE_STATIC_DEFINE -std=c++17 \
    "${INCLUDES[@]}" \
    -I"${JAVA_HOME}/include" -I"${JAVA_HOME}/include/linux" \
    "${JNI_SRC}" \
    "${BUILD_DIR}/symengine/libsymengine.a" \
    -Wl,--gc-sections -Wl,--exclude-libs,ALL \
    -Wl,--build-id=none \
    -lpthread -ldl -lm \
    -o "${OUT}"
strip --strip-unneeded "${OUT}"
JNI_END=$(date +%s)

BYTES=$(wc -c < "${OUT}")
log "host=$(uname -m) cxx=$(${CXX} --version | head -n1) so=${OUT}"
log "jni compile+strip done in $((JNI_END - JNI_START))s bytes=${BYTES}"
