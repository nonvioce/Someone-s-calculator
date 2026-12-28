#!/usr/bin/env bash
# 批次 88：用宿主（x86_64）库验证候选编译/链接参数的**功能**正确性。
# 与 giac-size.sh 不同：这里把库放到 JVM 单测资源目录，由 GiacProbeTest + FunctionAuditTest
# （218 个函数逐一实测）跑真 Giac 结果，用来确认「体积变小但功能不变」。
# 用法：bash .github/workflows/giac-verify.sh no-lto|lto
set -euo pipefail

VARIANT="${1:?no-lto|lto}"
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
source "${REPO_ROOT}/native/scripts/giac_common.sh"

# 镜像里没有 clang++ 时退回 g++（GCC 的 LTO 同样能验证「跨单元优化没把 Giac 算错」）。
log "toolchain: clang++=$(command -v clang++ || echo none) g++=$(command -v g++ || echo none) ld.lld=$(command -v ld.lld || echo none)"
CXX="${CXX:-clang++}"
if ! command -v "${CXX}" >/dev/null 2>&1; then
    log "${CXX} 不在镜像里，退回 g++"
    CXX=g++
fi
command -v "${CXX}" >/dev/null 2>&1 || { log "missing host compiler ${CXX}"; exit 1; }
if [ -z "${JAVA_HOME:-}" ] || [ ! -f "${JAVA_HOME}/include/jni.h" ]; then
    JAVAC_BIN="$(command -v javac || true)"
    [ -n "${JAVAC_BIN}" ] || { log "jni.h not found; set JAVA_HOME"; exit 1; }
    JAVA_HOME="$(dirname "$(dirname "$(readlink -f "${JAVAC_BIN}")")")"
fi
test -f "${JAVA_HOME}/include/jni.h"

ensure_giac_source

GIAC_HEADERS="${GIAC_SRC_DIR}/src/giac/headers"
# 与 Android 构建同口径：-Oz + hidden + function/data sections。
OPT="${GIAC_HOST_OPT:--Oz}"
EXTRA_CFLAGS=()
EXTRA_LDFLAGS=()
case "${VARIANT}" in
    no-lto)
        ;;
    lto)
        if [ "${CXX}" = "g++" ]; then
            EXTRA_CFLAGS=(-flto=auto)
            EXTRA_LDFLAGS=(-flto=auto)
        else
            EXTRA_CFLAGS=(-flto=thin)
            EXTRA_LDFLAGS=(-flto=thin)
            if command -v ld.lld >/dev/null 2>&1; then
                EXTRA_LDFLAGS+=(-fuse-ld=lld)
            else
                log "ld.lld 不在镜像里，退回默认链接器做 LTO"
            fi
        fi
        ;;
    *)
        echo "unknown variant: ${VARIANT}" >&2
        exit 1
        ;;
esac

# _GNU_SOURCE：g++ 对 C++ 默认预定义，clang++ 在 -std=c++11 下不定义，
# 而 libstdc++ 15 的 bits/messages_members.h 需要 bindtextdomain/textdomain（否则编译失败）。
# 这是宿主工具链差异，与 LTO 无关；arm64/bionic 构建（libc++）不需要这个宏。
CFLAGS=(
    -std=c++11 -fpermissive -fno-strict-aliasing -fexceptions -D_GNU_SOURCE
    "${OPT}" -DNDEBUG -g0
    -fPIC -ffunction-sections -fdata-sections -fvisibility=hidden
    "${GIAC_HOST_DEFINES[@]}"
    -I "${GIAC_HEADERS}"
)

WORK_DIR="${GIAC_CACHE_DIR}/verify-${VARIANT}"
OBJ_DIR="${WORK_DIR}/obj"
mkdir -p "${OBJ_DIR}"

jobs="$(nproc 2>/dev/null || echo 2)"
start=$(date +%s)
log "variant=${VARIANT} cxx=$(${CXX} --version | head -n1) opt=${OPT} extra=[${EXTRA_CFLAGS[*]:-none}] jobs=${jobs}"

declare -A pid_log=()
for src in "${GIAC_SOURCES[@]}"; do
    src_path="${GIAC_SRC_DIR}/src/giac/cpp/${src}"
    obj="${OBJ_DIR}/${src}.o"
    log_file="${OBJ_DIR}/${src}.log"
    "${CXX}" "${CFLAGS[@]}" "${EXTRA_CFLAGS[@]}" -c "${src_path}" -o "${obj}" >"${log_file}" 2>&1 &
    pid_log[$!]="${log_file}"
    while [ "$(jobs -rp | wc -l)" -ge "${jobs}" ]; do sleep 0.2; done
done
failed=0
for pid in "${!pid_log[@]}"; do
    if ! wait "${pid}"; then
        echo "compile failed: ${pid_log[$pid]}" >&2
        tail -n 40 "${pid_log[$pid]}" >&2 || true
        failed=1
    fi
done
[ "${failed}" -eq 0 ] || exit 1

"${CXX}" "${CFLAGS[@]}" "${EXTRA_CFLAGS[@]}" \
    -I"${JAVA_HOME}/include" -I"${JAVA_HOME}/include/linux" \
    -c "${GIAC_JNI_SRC}" -o "${OBJ_DIR}/giac_jni.o" > "${OBJ_DIR}/giac_jni.log" 2>&1 \
    || { tail -n 40 "${OBJ_DIR}/giac_jni.log" >&2; exit 1; }
log "compile_seconds=$(( $(date +%s) - start ))"

OUT_DIR="${REPO_ROOT}/native/app/src/test/resources/native/linux-x86_64"
mkdir -p "${OUT_DIR}"
OUT="${OUT_DIR}/libgiac_jni.so"
link_start=$(date +%s)
"${CXX}" -shared -fPIC "${OPT}" \
    -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,--icf=safe -Wl,--build-id=none \
    "${EXTRA_LDFLAGS[@]}" \
    "${OBJ_DIR}"/*.o \
    "${GIAC_SRC_DIR}/src/jni/prebuilt/linux/x86-64/libmpfr.a" \
    "${GIAC_SRC_DIR}/src/jni/prebuilt/linux/x86-64/libgmp.a" \
    -lpthread -ldl -lm -o "${OUT}"
strip --strip-unneeded "${OUT}"
log "variant=${VARIANT} host_bytes=$(wc -c < "${OUT}") link_seconds=$(( $(date +%s) - link_start )) total_seconds=$(( $(date +%s) - start ))"
