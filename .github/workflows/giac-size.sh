#!/usr/bin/env bash
# 批次 88：Giac .so 体积矩阵（实验工具）。
# 只测体积：不改 native/scripts 下的正式构建脚本、不产出进 APK 的库。
# 用法：bash .github/workflows/giac-size.sh base|lto
set -euo pipefail

VARIANT_SET="${1:?base|lto}"
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
source "${REPO_ROOT}/native/scripts/giac_common.sh"

NDK_VERSION="${ANDROID_NDK_VERSION:-27.0.12077973}"
NDK="${ANDROID_NDK_HOME:-}"
if [ -z "${NDK}" ] || [ ! -d "${NDK}" ]; then
    if [ -n "${ANDROID_HOME:-}" ] && [ -d "${ANDROID_HOME}/ndk/${NDK_VERSION}" ]; then
        NDK="${ANDROID_HOME}/ndk/${NDK_VERSION}"
    fi
fi
[ -d "${NDK}" ] || { log "Android NDK not found (NDK_VERSION=${NDK_VERSION})"; exit 1; }

TOOLCHAIN="${NDK}/toolchains/llvm/prebuilt/linux-x86_64"
API="${ANDROID_API:-24}"
CXX="${TOOLCHAIN}/bin/aarch64-linux-android${API}-clang++"
STRIP="${TOOLCHAIN}/bin/llvm-strip"
READELF="${TOOLCHAIN}/bin/llvm-readelf"
test -x "${CXX}"

ensure_giac_source

GIAC_HEADERS="${GIAC_SRC_DIR}/src/giac/headers"
ANDROID_HEADERS="${GIAC_HEADERS}/android/arm-v8"
# 与 native/scripts/build_giac_android.sh 的 CFLAGS 完全一致（批次 59 基线）。
BASE_CFLAGS=(
    -std=c++11 -fpermissive -fno-strict-aliasing -fexceptions
    -Oz -DNDEBUG -g0
    -fPIC -ffunction-sections -fdata-sections -fvisibility=hidden
    "${GIAC_ANDROID_DEFINES[@]}"
    -I "${GIAC_HEADERS}"
    -iquote "${ANDROID_HEADERS}"
)

WORK_DIR="${GIAC_CACHE_DIR}/matrix-${VARIANT_SET}"
mkdir -p "${WORK_DIR}"

compile_set() {
    local obj_dir="$1"; shift
    local -a extra=("$@")
    mkdir -p "${obj_dir}"
    local jobs; jobs="$(nproc 2>/dev/null || echo 2)"
    local start; start=$(date +%s)
    log "compiling ${#GIAC_SOURCES[@]} sources -> ${obj_dir} extra=[${extra[*]:-none}] jobs=${jobs}"
    local -A pid_log=()
    local src src_path obj log_file
    for src in "${GIAC_SOURCES[@]}"; do
        src_path="${GIAC_SRC_DIR}/src/giac/cpp/${src}"
        obj="${obj_dir}/${src}.o"
        log_file="${obj_dir}/${src}.log"
        "${CXX}" "${BASE_CFLAGS[@]}" "${extra[@]}" -c "${src_path}" -o "${obj}" >"${log_file}" 2>&1 &
        pid_log[$!]="${log_file}"
        while [ "$(jobs -rp | wc -l)" -ge "${jobs}" ]; do sleep 0.2; done
    done
    local failed=0
    for pid in "${!pid_log[@]}"; do
        if ! wait "${pid}"; then
            echo "compile failed: ${pid_log[$pid]}" >&2
            tail -n 40 "${pid_log[$pid]}" >&2 || true
            failed=1
        fi
    done
    [ "${failed}" -eq 0 ] || exit 1
    "${CXX}" "${BASE_CFLAGS[@]}" "${extra[@]}" -c "${GIAC_JNI_SRC}" -o "${obj_dir}/giac_jni.o" \
        > "${obj_dir}/giac_jni.log" 2>&1 || { tail -n 40 "${obj_dir}/giac_jni.log" >&2; exit 1; }
    log "compile_seconds=$(( $(date +%s) - start ))"
}

report_so() {
    local name="$1" so="$2" link_seconds="$3"
    local bytes; bytes=$(wc -c < "${so}")
    echo "variant=${name} bytes=${bytes} delta_vs_baseline=$(( bytes - 12311032 )) link_seconds=${link_seconds}"
    "${READELF}" -SW "${so}" | python3 -I -c '
import re
import sys

want = {".text", ".rodata", ".eh_frame", ".eh_frame_hdr", ".gcc_except_table", ".rela.dyn", ".data.rel.ro"}
for line in sys.stdin:
    m = re.search(r"\]\s+(\S+)\s+\S+\s+[0-9a-f]+\s+[0-9a-f]+\s+([0-9a-f]+)", line)
    if m and m.group(1) in want:
        print(f"  section {m.group(1)}={int(m.group(2), 16)}")
'
}

link_variant() {
    local name="$1" obj_dir="$2" icf="$3"; shift 3
    local -a extra=("$@")
    local out="${WORK_DIR}/${name}.so"
    local start; start=$(date +%s)
    "${CXX}" -shared -fPIC -Oz \
        -Wl,--gc-sections -Wl,--exclude-libs,ALL "-Wl,--icf=${icf}" \
        -Wl,--build-id=none -Wl,-z,max-page-size=16384 \
        -static-libstdc++ \
        "${extra[@]}" \
        "${obj_dir}"/*.o \
        "${GIAC_SRC_DIR}/src/jni/prebuilt/android/aarch64/libmpfr.a" \
        "${GIAC_SRC_DIR}/src/jni/prebuilt/android/aarch64/libgmp.a" \
        -lm -o "${out}"
    "${STRIP}" --strip-unneeded "${out}"
    report_so "${name}" "${out}" "$(( $(date +%s) - start ))"
}

echo "variant_set=${VARIANT_SET} ndk=$(basename "${NDK}") api=${API}"
echo "baseline_reference_bytes=12311032"

case "${VARIANT_SET}" in
base)
    OBJ_DIR="${WORK_DIR}/obj"
    SHARED="${GIAC_CACHE_DIR}/build-android-arm64"
    if ls "${SHARED}/obj"/*.o >/dev/null 2>&1 && [ -f "${SHARED}/obj_jni/giac_jni.o" ]; then
        mkdir -p "${OBJ_DIR}"
        ln -sf "${SHARED}"/obj/*.o "${OBJ_DIR}/"
        ln -sf "${SHARED}/obj_jni/giac_jni.o" "${OBJ_DIR}/giac_jni.o"
        log "reusing cached baseline objects from ${SHARED}"
    else
        log "no cached baseline objects; compiling"
        compile_set "${OBJ_DIR}"
    fi
    link_variant base "${OBJ_DIR}" safe
    link_variant base-icf-all "${OBJ_DIR}" all
    link_variant base-noseparate-code "${OBJ_DIR}" safe -Wl,-z,noseparate-code
    link_variant base-no-eh-frame-hdr "${OBJ_DIR}" safe -Wl,--no-eh-frame-hdr
    ;;
lto)
    OBJ_DIR="${WORK_DIR}/obj"
    compile_set "${OBJ_DIR}" -flto=thin
    link_variant lto "${OBJ_DIR}" safe -flto=thin
    link_variant lto-icf-all "${OBJ_DIR}" all -flto=thin
    link_variant lto-no-eh-frame-hdr "${OBJ_DIR}" safe -flto=thin -Wl,--no-eh-frame-hdr
    ;;
*)
    echo "unknown variant set: ${VARIANT_SET}" >&2
    exit 1
    ;;
esac
echo "done variant_set=${VARIANT_SET}"
