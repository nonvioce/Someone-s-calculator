#!/usr/bin/env bash
# 批次 59：NDK 交叉编译 Giac（arm64-v8a，静态链 GMP/MPFR）+ JNI 胶水 → 单一 libgiac_jni.so。
# 批次 88：加 ThinLTO 压缩体积（见 docs/SIZE-PLAN.md 的批次 88 实测表）。
set -euo pipefail

source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/giac_common.sh"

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

TOOLCHAIN="${NDK}/toolchains/llvm/prebuilt/linux-x86_64"
API="${ANDROID_API:-24}"
CXX="${TOOLCHAIN}/bin/aarch64-linux-android${API}-clang++"
STRIP="${TOOLCHAIN}/bin/llvm-strip"
if [ ! -x "${CXX}" ]; then
    log "missing NDK clang++: ${CXX}"
    exit 1
fi

ensure_giac_source

BUILD_DIR="${GIAC_CACHE_DIR}/build-android-arm64"
LOG_DIR="${BUILD_DIR}/logs"
mkdir -p "${BUILD_DIR}/obj" "${LOG_DIR}"

GIAC_HEADERS="${GIAC_SRC_DIR}/src/giac/headers"
ANDROID_HEADERS="${GIAC_HEADERS}/android/arm-v8"
CFLAGS=(
    -std=c++11 -fpermissive -fno-strict-aliasing -fexceptions
    -Oz -DNDEBUG -g0
    -fPIC -ffunction-sections -fdata-sections -fvisibility=hidden
    # 批次 88：ThinLTO —— 跨编译单元优化 + 跨单元去重，实测 libgiac_jni.so
    # 12,311,032 → 10,984,752 字节（-1,326,280，-10.8%）；.text 8,284,680 → 7,476,840。
    # 链接侧必须同样带 -flto=thin（否则 lld 拿不到 bitcode）。
    # --icf=safe 保持不变：叠加 --icf=all 只再省 17,788 字节，却会合并「地址被取用」的
    # 同名函数（函数指针身份语义变化），不值这个价。
    -flto=thin
    "${GIAC_ANDROID_DEFINES[@]}"
    -I "${GIAC_HEADERS}"
    -iquote "${ANDROID_HEADERS}"
)

COMPILE_START=$(date +%s)
compile_giac_objects "${BUILD_DIR}" "${CXX}" "${CFLAGS[@]}"
COMPILE_END=$(date +%s)

JNI_OBJ="${BUILD_DIR}/obj_jni/giac_jni.o"
mkdir -p "${BUILD_DIR}/obj_jni"
"${CXX}" "${CFLAGS[@]}" -c "${GIAC_JNI_SRC}" -o "${JNI_OBJ}" \
    > "${LOG_DIR}/giac_jni.cpp.log" 2>&1 || { cat "${LOG_DIR}/giac_jni.cpp.log"; exit 1; }

OUT_DIR="${REPO_ROOT}/native/app/src/main/jniLibs/arm64-v8a"
OUT="${OUT_DIR}/libgiac_jni.so"
mkdir -p "${OUT_DIR}"

LINK_START=$(date +%s)
"${CXX}" -shared -fPIC -Oz -flto=thin \
    -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,--icf=safe \
    -Wl,--build-id=none -Wl,-z,max-page-size=16384 \
    -static-libstdc++ \
    "${BUILD_DIR}"/obj/*.o "${JNI_OBJ}" \
    "${GIAC_SRC_DIR}/src/jni/prebuilt/android/aarch64/libmpfr.a" \
    "${GIAC_SRC_DIR}/src/jni/prebuilt/android/aarch64/libgmp.a" \
    -lm \
    -o "${OUT}"
"${STRIP}" --strip-unneeded "${OUT}"
LINK_END=$(date +%s)

BYTES=$(wc -c < "${OUT}")
log "ndk=$(basename "${NDK}") api=${API} abi=arm64-v8a so=${OUT}"
log "compile_seconds=$((COMPILE_END - COMPILE_START)) link_seconds=$((LINK_END - LINK_START)) bytes=${BYTES}"

# 批次 88：把节区体积打进构建日志，便于核对 .text / 异常表占比（只记录，不参与成败）。
if [ -x "${TOOLCHAIN}/bin/llvm-size" ]; then
    SECTIONS="$("${TOOLCHAIN}/bin/llvm-size" -A "${OUT}" | awk '$1 ~ /^\./ {printf "%s=%s ", $1, $2}')"
    log "sections: ${SECTIONS}"
fi
