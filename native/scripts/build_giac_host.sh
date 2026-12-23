#!/usr/bin/env bash
# 批次 59：宿主机（linux x86_64）编译 Giac + JNI 胶水 → JVM 单测用 libgiac_jni.so。
# 使用 Giac 上游仓库自带的 linux/x86-64 预编译 GMP/MPFR 静态库，不依赖 apt 的 libgiac-dev。
set -euo pipefail

source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/giac_common.sh"

ensure_giac_source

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

BUILD_DIR="${GIAC_CACHE_DIR}/build-host"
LOG_DIR="${BUILD_DIR}/logs"
mkdir -p "${BUILD_DIR}/obj" "${LOG_DIR}"

GIAC_HEADERS="${GIAC_SRC_DIR}/src/giac/headers"
# host 端只需跑通 5 个探针表达式，用 -O0 换编译速度（体积/性能不是本探针关注点）。
CFLAGS=(
    -std=c++11 -fpermissive -fno-strict-aliasing -fexceptions
    -O0 -g0
    -fPIC -ffunction-sections -fdata-sections -fvisibility=hidden
    "${GIAC_HOST_DEFINES[@]}"
    -I "${GIAC_HEADERS}"
)

COMPILE_START=$(date +%s)
compile_giac_objects "${BUILD_DIR}" "${CXX}" "${CFLAGS[@]}"
COMPILE_END=$(date +%s)

JNI_OBJ="${BUILD_DIR}/obj_jni/giac_jni.o"
mkdir -p "${BUILD_DIR}/obj_jni"
"${CXX}" "${CFLAGS[@]}" -I"${JAVA_HOME}/include" -I"${JAVA_HOME}/include/linux" \
    -c "${GIAC_JNI_SRC}" -o "${JNI_OBJ}" \
    > "${LOG_DIR}/giac_jni.cpp.log" 2>&1 || { cat "${LOG_DIR}/giac_jni.cpp.log"; exit 1; }

OUT_DIR="${REPO_ROOT}/native/app/src/test/resources/native/linux-x86_64"
OUT="${OUT_DIR}/libgiac_jni.so"
mkdir -p "${OUT_DIR}"

LINK_START=$(date +%s)
"${CXX}" -shared -fPIC -O0 \
    -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,--build-id=none \
    "${BUILD_DIR}"/obj/*.o "${JNI_OBJ}" \
    "${GIAC_SRC_DIR}/src/jni/prebuilt/linux/x86-64/libmpfr.a" \
    "${GIAC_SRC_DIR}/src/jni/prebuilt/linux/x86-64/libgmp.a" \
    -lpthread -ldl -lm \
    -o "${OUT}"
strip --strip-unneeded "${OUT}"
LINK_END=$(date +%s)

BYTES=$(wc -c < "${OUT}")
log "host=$(uname -m) cxx=$(${CXX} --version | head -n1) so=${OUT}"
log "compile_seconds=$((COMPILE_END - COMPILE_START)) link_seconds=$((LINK_END - LINK_START)) bytes=${BYTES}"
