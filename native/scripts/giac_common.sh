#!/usr/bin/env bash
# 批次 59：Giac 探针共用函数（源码下载+校验、GMP/MPFR 预编译静态库、并行编译目标文件）。
# 不 vendor Giac 源码：CI 从 codeload.github.com 下载固定 commit 的 tarball 并校验 SHA256。
# GMP/MPFR 使用 Giac 上游仓库自带的 aarch64 / linux-x86_64 预编译静态库
# （由上游 src/jni/prebuilt/android_prebuilts.sh 从 GMP/MPFR 源码交叉编译生成）。
set -euo pipefail

GIAC_COMMIT="${GIAC_COMMIT:-e6a23b066e3469e3b67e7288758dad65c84531f6}"
GIAC_VERSION="${GIAC_VERSION:-1.2.4-e6a23b0}"
GIAC_TARBALL="giac-${GIAC_COMMIT}.tar.gz"
GIAC_URL="https://codeload.github.com/geogebra/giac/tar.gz/${GIAC_COMMIT}"
GIAC_SHA256="e15ed252fbf65a4e071235d569aa48cacc442dbf237e30c775c1e64bc8fc3302"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
GIAC_JNI_SRC="${REPO_ROOT}/native/app/src/main/cpp/giac_jni.cpp"
# 构建缓存键加入脚本签名：改编译参数/脚本必须强制重建。
GIAC_BUILD_SIG="$(cat "${SCRIPT_DIR}/giac_common.sh" \
    "${SCRIPT_DIR}/build_giac_android.sh" \
    "${SCRIPT_DIR}/build_giac_host.sh" \
    "${GIAC_JNI_SRC}" | sha256sum | cut -c1-12)"
GIAC_CACHE_DIR="${GIAC_CACHE_DIR:-${HOME}/.cache/giac-probe}"
GIAC_SRC_DIR="${GIAC_SRC_DIR:-${GIAC_CACHE_DIR}/src/giac-${GIAC_COMMIT}}"

log() { echo "[giac] $*"; }

ensure_giac_source() {
    # 批次 100：F-Droid 构建机离线，Giac 源码由 srclib 提供（GIAC_OFFLINE=1 + GIAC_SRC_DIR）。
    # 此时跳过 tarball 下载与 sha256 校验，只核对源码树是否完整。
    if [ "${GIAC_OFFLINE:-0}" = "1" ]; then
        test -f "${GIAC_SRC_DIR}/src/giac/headers/giac.h"
        test -f "${GIAC_SRC_DIR}/src/jni/prebuilt/android/aarch64/libgmp.a"
        test -f "${GIAC_SRC_DIR}/src/jni/prebuilt/android/aarch64/libmpfr.a"
        log "offline source=${GIAC_SRC_DIR} commit=${GIAC_COMMIT}"
        return 0
    fi
    local dl_dir="${GIAC_CACHE_DIR}/downloads"
    local tarball="${dl_dir}/${GIAC_TARBALL}"
    mkdir -p "${dl_dir}" "${GIAC_CACHE_DIR}/src"
    if [ ! -f "${tarball}" ]; then
        log "downloading ${GIAC_URL}"
        curl -fL --retry 3 --retry-delay 2 --connect-timeout 20 \
            -o "${tarball}.part" "${GIAC_URL}"
        mv "${tarball}.part" "${tarball}"
    fi
    local actual
    actual="$(sha256sum "${tarball}" | awk '{print $1}')"
    if [ "${actual}" != "${GIAC_SHA256}" ]; then
        log "sha256 mismatch: expected ${GIAC_SHA256}, got ${actual}"
        rm -f "${tarball}"
        exit 1
    fi
    if [ ! -f "${GIAC_SRC_DIR}/.extract-ok" ]; then
        log "extracting ${GIAC_TARBALL}"
        rm -rf "${GIAC_SRC_DIR}"
        mkdir -p "${GIAC_SRC_DIR}"
        tar -xzf "${tarball}" -C "${GIAC_SRC_DIR}" --strip-components=1
        touch "${GIAC_SRC_DIR}/.extract-ok"
    fi
    test -f "${GIAC_SRC_DIR}/src/giac/headers/giac.h"
    test -f "${GIAC_SRC_DIR}/src/jni/prebuilt/android/aarch64/libgmp.a"
    test -f "${GIAC_SRC_DIR}/src/jni/prebuilt/android/aarch64/libmpfr.a"
    test -f "${GIAC_SRC_DIR}/src/jni/prebuilt/linux/x86-64/libgmp.a"
    test -f "${GIAC_SRC_DIR}/src/jni/prebuilt/linux/x86-64/libmpfr.a"
    log "source=${GIAC_SRC_DIR} commit=${GIAC_COMMIT} sha256=${GIAC_SHA256}"
}

# 与 Giac 上游 CMakeLists.txt 的 GIAC_SOURCES 保持一致（不含 KhiCAS 的 k*.c/cc）。
GIAC_SOURCES=(
    alg_ext.cc cocoa.cc csturm.cc derive.cc desolve.cc ezgcd.cc freeglut_stroke_roman.c
    gauss.cc gausspol.cc gen.cc global.cc help.cc identificateur.cc ifactor.cc index.cc
    input_lexer.cc input_parser.cc intg.cc intgab.cc isom.cc lin.cc maple.cc mathml.cc
    misc.cc modfactor.cc modpoly.cc moyal.cc opengl.cc pari.cc permu.cc plot.cc plot3d.cc
    prog.cc quater.cc risch.cc rpn.cc series.cc solve.cc sparse.cc subst.cc sym2poly.cc
    symbolic.cc tex.cc threaded.cc ti89.cc tinymt32.cc TmpFGLM.cpp TmpLESystemSolver.cpp
    unary.cc usual.cc vecteur.cc
)

# 与上游 build.gradle 的 Android(Clang) 设置对齐：不定义 HAVE_LIBPTHREAD，
# bionic 没有 pthread_cancel / pthread_setcancelstate / pthread_setaffinity_np，
# 上游 giacSpecificSettings() 对 android 也未定义它。
GIAC_COMMON_DEFINES=(
    -DIN_GIAC -DGIAC_GENERIC_CONSTANTS -DHAVE_CONFIG_H -DGIAC_GGB -DTIMEOUT
)
GIAC_ANDROID_DEFINES=(
    "${GIAC_COMMON_DEFINES[@]}"
    -DHAVE_UNISTD_H -DNO_BSD
)
GIAC_HOST_DEFINES=(
    "${GIAC_COMMON_DEFINES[@]}"
    -DHAVE_UNISTD_H -DHAVE_SYS_TIMES_H -DHAVE_SYS_TIME_H -DSIZEOF_VOID_P=8
)

# 并行编译 Giac 源码为目标文件；结果缓存在 build_dir，stamp 命中直接复用。
compile_giac_objects() {
    local build_dir="$1"
    shift
    local cxx="$1"
    shift
    local -a flags=("$@")
    local obj_dir="${build_dir}/obj"
    local log_dir="${build_dir}/logs"
    local stamp="${build_dir}/.giac-stamp-${GIAC_COMMIT}-${GIAC_BUILD_SIG}"
    if [ -f "${stamp}" ] && [ -d "${obj_dir}" ] && ls "${obj_dir}"/*.o >/dev/null 2>&1; then
        log "object cache hit: ${build_dir}"
        return 0
    fi
    rm -rf "${obj_dir}" "${log_dir}" "${stamp}"
    mkdir -p "${obj_dir}" "${log_dir}"
    local jobs
    jobs="$(nproc 2>/dev/null || echo 2)"
    local start end
    start=$(date +%s)
    log "compiling ${#GIAC_SOURCES[@]} giac sources with ${jobs} jobs: ${cxx}"
    local -A pid_log=()
    local src src_path obj log_file
    for src in "${GIAC_SOURCES[@]}"; do
        src_path="${GIAC_SRC_DIR}/src/giac/cpp/${src}"
        obj="${obj_dir}/${src}.o"
        log_file="${log_dir}/${src}.log"
        "$cxx" "${flags[@]}" -c "${src_path}" -o "${obj}" >"${log_file}" 2>&1 &
        pid_log[$!]="${log_file}"
        while [ "$(jobs -rp | wc -l)" -ge "${jobs}" ]; do
            sleep 0.2
        done
    done
    local failed=0
    for pid in "${!pid_log[@]}"; do
        if ! wait "${pid}"; then
            echo "[giac] compile failed: ${pid_log[$pid]}" >&2
            tail -n 80 "${pid_log[$pid]}" >&2 || true
            failed=1
        fi
    done
    if [ "${failed}" -ne 0 ]; then
        log "giac compile FAILED (logs in ${log_dir})"
        exit 1
    fi
    end=$(date +%s)
    log "giac compile done in $((end - start))s objects=${obj_dir}"
    touch "${stamp}"
}
