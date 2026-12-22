#!/usr/bin/env bash
# 批次 51：交叉编译 SymEngine（arm64-v8a, boostmp）+ JNI 胶水 → 单一 libsymengine_jni.so。
set -euo pipefail

source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/symengine_common.sh"

NDK_VERSION="${ANDROID_NDK_VERSION:-27.0.12077973}"
NDK="${ANDROID_NDK_HOME:-}"
if [ -z "${NDK}" ] || [ ! -d "${NDK}" ]; then
    if [ -n "${ANDROID_HOME:-}" ] && [ -d "${ANDROID_HOME}/ndk/${NDK_VERSION}" ]; then
        NDK="${ANDROID_HOME}/ndk/${NDK_VERSION}"
    elif [ -n "${ANDROID_HOME:-}" ] && [ -d "${ANDROID_HOME}/ndk" ]; then
        NDK="$(find "${ANDROID_HOME}/ndk" -mindepth 1 -maxdepth 1 -type d | sort | tail -n 1)"
    fi
fi
if [ -z "${NDK}" ] || [ ! -d "${NDK}" ]; then
    log "Android NDK not found (NDK_VERSION=${NDK_VERSION}); set ANDROID_NDK_HOME or install ndk;${NDK_VERSION}"
    exit 1
fi

ensure_symengine_source
ensure_boost_headers
write_boost_shim

BUILD_DIR="${SYMENGINE_CACHE_DIR}/build-android-arm64"
# 批次 56：Android clang 用 -Oz（比 -Os 更偏体积）；host g++ 不支持 -Oz，保持 -Os。
SYMENGINE_OPT_FLAG="-Oz"
symengine_configure_and_build "${BUILD_DIR}" \
    -DCMAKE_TOOLCHAIN_FILE="${NDK}/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a \
    -DANDROID_PLATFORM=android-24 \
    -DANDROID_STL=c++_static

TOOLCHAIN="${NDK}/toolchains/llvm/prebuilt/linux-x86_64"
CXX="${TOOLCHAIN}/bin/aarch64-linux-android24-clang++"
STRIP="${TOOLCHAIN}/bin/llvm-strip"
if [ ! -x "${CXX}" ]; then
    log "missing NDK clang++: ${CXX}"
    exit 1
fi

OUT_DIR="${REPO_ROOT}/native/app/src/main/jniLibs/arm64-v8a"
OUT="${OUT_DIR}/libsymengine_jni.so"
mkdir -p "${OUT_DIR}"

mapfile -t INCLUDES < <(symengine_include_flags "${BUILD_DIR}")

JNI_START=$(date +%s)
"${CXX}" -shared -fPIC -Oz -flto \
    -ffunction-sections -fdata-sections -fvisibility=hidden \
    -DSYMENGINE_STATIC_DEFINE -std=c++17 \
    "${INCLUDES[@]}" \
    "${JNI_SRC}" \
    "${BUILD_DIR}/symengine/libsymengine.a" \
    -Wl,--gc-sections -Wl,--exclude-libs,ALL \
    -Wl,--icf=safe -Wl,--build-id=none \
    -Wl,-z,max-page-size=16384 \
    -lm \
    -o "${OUT}"
"${STRIP}" --strip-unneeded "${OUT}"
JNI_END=$(date +%s)

BYTES=$(wc -c < "${OUT}")
log "ndk=$(basename "${NDK}") abi=arm64-v8a so=${OUT}"
log "jni compile+strip done in $((JNI_END - JNI_START))s bytes=${BYTES}"
