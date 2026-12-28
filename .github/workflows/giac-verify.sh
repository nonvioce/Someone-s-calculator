#!/usr/bin/env bash
# 批次 88：用宿主（x86_64）库验证候选编译/链接参数的**功能**正确性。
# 与 giac-size.sh 不同：这里把库放到 JVM 单测资源目录，由 GiacProbeTest + FunctionAuditTest
# （218 个函数逐一实测）跑真 Giac 结果，用来确认「体积变小但功能不变」。
# 用法：bash .github/workflows/giac-verify.sh no-lto|lto
set -euo pipefail

VARIANT="${1:?no-lto|lto}"
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
source "${REPO_ROOT}/native/scripts/giac_common.sh"

log "toolchain: clang++=$(command -v clang++ || echo none) g++=$(command -v g++ || echo none) ld.lld=$(command -v ld.lld || echo none)"

# 编译器选择：
#  · 镜像里有 ld.lld → 用 clang++（与 Android 端同前端，ThinLTO + lld）。
#  · 没有 ld.lld → clang 的 ThinLTO 链接不可靠，两组统一用 g++（控制组 -Oz / 实验组 -Oz -flto=auto），
#    保证「只有 LTO 不同」，归因干净。
USE_CLANG=1
if ! command -v clang++ >/dev/null 2>&1; then
    USE_CLANG=0
elif ! command -v ld.lld >/dev/null 2>&1; then
    log "镜像里没有 ld.lld：两组统一用 g++（控制组 -Oz / 实验组 -Oz -flto=auto）"
    USE_CLANG=0
fi
CXX=g++
if [ "${USE_CLANG}" = "1" ]; then
    CXX=clang++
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
OPT="${GIAC_HOST_OPT:--Oz}"
WORK_DIR="${GIAC_CACHE_DIR}/verify-${VARIANT}"
OBJ_DIR="${WORK_DIR}/obj"

lto_flags() {
    # 编译器相关的 LTO 开关：clang 用 thin，g++ 用 auto（GCC 不认 -flto=thin）。
    if [ "${1}" = "g++" ]; then
        printf '%s\n' -flto=auto
    else
        printf '%s\n' -flto=thin
        command -v ld.lld >/dev/null 2>&1 && printf '%s\n' -fuse-ld=lld
    fi
}

compile_all() {
    local cxx="$1"; shift
    local -a extra=("$@")
    local -a cflags=(
        -std=c++11 -fpermissive -fno-strict-aliasing -fexceptions
        "${OPT}" -DNDEBUG -g0
        -fPIC -ffunction-sections -fdata-sections -fvisibility=hidden
        "${GIAC_HOST_DEFINES[@]}"
        -I "${GIAC_HEADERS}"
    )
    # clang + libstdc++ 15：bits/messages_members.h 用 bindtextdomain/textdomain 却没带
    # <libintl.h> 声明（g++ 侧由 _GNU_SOURCE 兜住）。这是宿主工具链差异，与 LTO 无关。
    if [ "${cxx}" != "g++" ]; then
        cflags+=(-D_GNU_SOURCE -include libintl.h)
    fi
    rm -rf "${OBJ_DIR}"
    mkdir -p "${OBJ_DIR}"
    local jobs; jobs="$(nproc 2>/dev/null || echo 2)"
    log "compiling ${#GIAC_SOURCES[@]} sources with ${cxx} extra=[${extra[*]:-none}] jobs=${jobs}"
    local -A pid_log=()
    local src src_path obj log_file
    for src in "${GIAC_SOURCES[@]}"; do
        src_path="${GIAC_SRC_DIR}/src/giac/cpp/${src}"
        obj="${OBJ_DIR}/${src}.o"
        log_file="${OBJ_DIR}/${src}.log"
        "${cxx}" "${cflags[@]}" "${extra[@]}" -c "${src_path}" -o "${obj}" >"${log_file}" 2>&1 &
        pid_log[$!]="${log_file}"
        while [ "$(jobs -rp | wc -l)" -ge "${jobs}" ]; do sleep 0.2; done
    done
    local failed=0
    for pid in "${!pid_log[@]}"; do
        if ! wait "${pid}"; then
            echo "compile failed: ${pid_log[$pid]}" >&2
            grep -m 5 'error:' "${pid_log[$pid]}" >&2 || tail -n 20 "${pid_log[$pid]}" >&2 || true
            failed=1
        fi
    done
    [ "${failed}" -eq 0 ] || return 1
    "${cxx}" "${cflags[@]}" "${extra[@]}" \
        -I"${JAVA_HOME}/include" -I"${JAVA_HOME}/include/linux" \
        -c "${GIAC_JNI_SRC}" -o "${OBJ_DIR}/giac_jni.o" > "${OBJ_DIR}/giac_jni.log" 2>&1 \
        || { grep -m 5 'error:' "${OBJ_DIR}/giac_jni.log" >&2 || true; return 1; }
    return 0
}

EXTRA_CFLAGS=()
if [ "${VARIANT}" = "lto" ]; then
    while IFS= read -r line; do EXTRA_CFLAGS+=("${line}"); done < <(lto_flags "${CXX}")
fi

start=$(date +%s)
if ! compile_all "${CXX}" "${EXTRA_CFLAGS[@]}"; then
    if [ "${CXX}" = "g++" ]; then
        log "g++ 也编译失败，放弃"
        exit 1
    fi
    log "${CXX} 编译失败，退回 g++ 重试（同一变体，换编译器验证 LTO 语义）"
    CXX=g++
    EXTRA_CFLAGS=()
    if [ "${VARIANT}" = "lto" ]; then
        EXTRA_CFLAGS=(-flto=auto)
    fi
    compile_all "${CXX}" "${EXTRA_CFLAGS[@]}" || { log "g++ 也编译失败，放弃"; exit 1; }
fi
log "compile_seconds=$(( $(date +%s) - start )) cxx=${CXX}"

EXTRA_LDFLAGS=()
if [ "${VARIANT}" = "lto" ]; then
    if [ "${CXX}" = "g++" ]; then
        EXTRA_LDFLAGS=(-flto=auto)
    else
        EXTRA_LDFLAGS=(-flto=thin)
        command -v ld.lld >/dev/null 2>&1 && EXTRA_LDFLAGS+=(-fuse-ld=lld)
    fi
fi

OUT_DIR="${REPO_ROOT}/native/app/src/test/resources/native/linux-x86_64"
mkdir -p "${OUT_DIR}"
OUT="${OUT_DIR}/libgiac_jni.so"
link_start=$(date +%s)
# 注意：宿主链接**不能**带 -Wl,--icf=safe（ld.bfd 不认这个选项；正式 build_giac_host.sh 也没有）。
"${CXX}" -shared -fPIC "${OPT}" \
    -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,--build-id=none \
    "${EXTRA_LDFLAGS[@]}" \
    "${OBJ_DIR}"/*.o \
    "${GIAC_SRC_DIR}/src/jni/prebuilt/linux/x86-64/libmpfr.a" \
    "${GIAC_SRC_DIR}/src/jni/prebuilt/linux/x86-64/libgmp.a" \
    -lpthread -ldl -lm -o "${OUT}"
strip --strip-unneeded "${OUT}"
log "variant=${VARIANT} cxx=${CXX} extra=[${EXTRA_CFLAGS[*]:-none}] host_bytes=$(wc -c < "${OUT}") link_seconds=$(( $(date +%s) - link_start )) total_seconds=$(( $(date +%s) - start ))"
