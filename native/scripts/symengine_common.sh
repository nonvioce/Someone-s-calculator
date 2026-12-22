#!/usr/bin/env bash
# 批次 51：SymEngine 探针共用函数（源码下载+校验、Boost 头文件、CMake 构建）。
# 不 vendor SymEngine 源码：CI 从 GitHub release tarball 下载并校验 SHA256。
set -euo pipefail

SYMENGINE_VERSION="${SYMENGINE_VERSION:-0.14.0}"
SYMENGINE_TAG="v${SYMENGINE_VERSION}"
SYMENGINE_TARBALL="symengine-${SYMENGINE_VERSION}.tar.gz"
SYMENGINE_URL="https://github.com/symengine/symengine/releases/download/${SYMENGINE_TAG}/${SYMENGINE_TARBALL}"
SYMENGINE_SHA256="11c5f64e9eec998152437f288b8429ec001168277d55f3f5f1df78e3cf129707"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
# 批次 56：构建缓存键加入脚本签名，避免 Actions 前缀 restore-keys 命中旧缓存后
# stamp 仍在而跳过重新编译（改 LTO/可见性等编译参数时必须强制重建）。
SYMENGINE_BUILD_SIG="$(cat "${SCRIPT_DIR}/symengine_common.sh" \
    "${SCRIPT_DIR}/build_symengine_android.sh" \
    "${SCRIPT_DIR}/build_symengine_host.sh" | sha256sum | cut -c1-12)"
SYMENGINE_CACHE_DIR="${SYMENGINE_CACHE_DIR:-${HOME}/.cache/symengine-probe}"
SYMENGINE_SRC_DIR="${SYMENGINE_CACHE_DIR}/src/symengine-${SYMENGINE_VERSION}"
SYMENGINE_BOOST_INCLUDE="${SYMENGINE_CACHE_DIR}/boost-include"
SYMENGINE_BOOST_SHIM="${SYMENGINE_CACHE_DIR}/cmake-shim"
JNI_SRC="${REPO_ROOT}/native/app/src/main/cpp/symengine_jni.cpp"

log() { echo "[symengine] $*"; }

ensure_symengine_source() {
    local dl_dir="${SYMENGINE_CACHE_DIR}/downloads"
    local tarball="${dl_dir}/${SYMENGINE_TARBALL}"
    mkdir -p "${dl_dir}" "${SYMENGINE_CACHE_DIR}/src"
    if [ ! -f "${tarball}" ]; then
        log "downloading ${SYMENGINE_URL}"
        curl -fL --retry 3 --retry-delay 2 --connect-timeout 20 \
            -o "${tarball}.part" "${SYMENGINE_URL}"
        mv "${tarball}.part" "${tarball}"
    fi
    local actual
    actual="$(sha256sum "${tarball}" | awk '{print $1}')"
    if [ "${actual}" != "${SYMENGINE_SHA256}" ]; then
        log "sha256 mismatch: expected ${SYMENGINE_SHA256}, got ${actual}"
        rm -f "${tarball}"
        exit 1
    fi
    if [ ! -f "${SYMENGINE_SRC_DIR}/CMakeLists.txt" ]; then
        log "extracting ${SYMENGINE_TARBALL}"
        tar -xzf "${tarball}" -C "${SYMENGINE_CACHE_DIR}/src"
    fi
    test -f "${SYMENGINE_SRC_DIR}/CMakeLists.txt"
    log "source=${SYMENGINE_SRC_DIR} version=${SYMENGINE_VERSION} sha256=${SYMENGINE_SHA256}"
}

ensure_boost_headers() {
    if [ ! -f /usr/include/boost/multiprecision/cpp_int.hpp ]; then
        log "installing libboost-dev (header-only multiprecision)"
        if command -v sudo >/dev/null 2>&1; then
            sudo apt-get update -qq
            sudo apt-get install -y -qq libboost-dev
        else
            apt-get update -qq
            apt-get install -y -qq libboost-dev
        fi
    fi
    test -f /usr/include/boost/multiprecision/cpp_int.hpp
    mkdir -p "${SYMENGINE_BOOST_INCLUDE}"
    # 只暴露 boost/ 头，不把宿主机 /usr/include 加进 Android 交叉编译的 include 路径。
    ln -sfn /usr/include/boost "${SYMENGINE_BOOST_INCLUDE}/boost"
    local ver
    ver="$(grep -m1 'BOOST_LIB_VERSION' /usr/include/boost/version.hpp | sed 's/.*"\(.*\)".*/\1/')"
    log "boost=${ver} include=${SYMENGINE_BOOST_INCLUDE}"
}

write_boost_shim() {
    mkdir -p "${SYMENGINE_BOOST_SHIM}"
    # SymEngine 的 find_package(Boost REQUIRED COMPONENTS ) 只需要头文件路径；
    # 同时提供 config/module 两种 shim，避免不同 CMake 版本对 FindBoost 的处理差异。
    cat > "${SYMENGINE_BOOST_SHIM}/BoostConfig.cmake" <<EOF
# Minimal Boost header-only shim for SymEngine INTEGER_CLASS=boostmp.
set(Boost_FOUND TRUE)
set(Boost_INCLUDE_DIRS "${SYMENGINE_BOOST_INCLUDE}")
set(Boost_INCLUDE_DIR "${SYMENGINE_BOOST_INCLUDE}")
set(Boost_LIBRARIES "")
EOF
    cat > "${SYMENGINE_BOOST_SHIM}/FindBoost.cmake" <<EOF
# Minimal FindBoost shim for SymEngine INTEGER_CLASS=boostmp.
set(Boost_FOUND TRUE)
set(Boost_INCLUDE_DIRS "${SYMENGINE_BOOST_INCLUDE}")
set(Boost_INCLUDE_DIR "${SYMENGINE_BOOST_INCLUDE}")
set(Boost_LIBRARIES "")
EOF
}

symengine_configure_and_build() {
    local build_dir="$1"
    shift
    local stamp="${build_dir}/.symengine-stamp-${SYMENGINE_VERSION}-${SYMENGINE_BUILD_SIG}"
    if [ -f "${stamp}" ] && [ -f "${build_dir}/symengine/libsymengine.a" ]; then
        log "build cache hit: ${build_dir}"
        return 0
    fi
    local start end
    local opt_flag="${SYMENGINE_OPT_FLAG:--Os}"
    start=$(date +%s)
    mkdir -p "${build_dir}"
    cmake -S "${SYMENGINE_SRC_DIR}" -B "${build_dir}" \
        -G "Unix Makefiles" \
        -DCMAKE_BUILD_TYPE=Release \
        -DCMAKE_C_STANDARD=11 \
        -DCMAKE_CXX_STANDARD=17 \
        -DCMAKE_CXX_STANDARD_REQUIRED=ON \
        -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
        -DCMAKE_INTERPROCEDURAL_OPTIMIZATION=ON \
        -DCMAKE_FIND_PACKAGE_PREFER_CONFIG=ON \
        -DCMAKE_C_FLAGS_RELEASE="${opt_flag} -DNDEBUG -ffunction-sections -fdata-sections" \
        -DCMAKE_CXX_FLAGS_RELEASE="${opt_flag} -DNDEBUG -ffunction-sections -fdata-sections" \
        -DCMAKE_CXX_FLAGS="-DSYMENGINE_STATIC_DEFINE -fvisibility=hidden -fvisibility-inlines-hidden" \
        -DCMAKE_MODULE_PATH="${SYMENGINE_BOOST_SHIM}" \
        -DBoost_DIR="${SYMENGINE_BOOST_SHIM}" \
        -DINTEGER_CLASS=boostmp \
        -DBUILD_SHARED_LIBS=OFF \
        -DBUILD_TESTS=OFF \
        -DBUILD_BENCHMARKS=OFF \
        -DWITH_TESTS=OFF \
        -DWITH_BENCHMARKS=OFF \
        -DWITH_MPFR=OFF \
        -DWITH_MPC=OFF \
        -DWITH_FLINT=OFF \
        -DWITH_ARB=OFF \
        -DWITH_PIRANHA=OFF \
        -DWITH_ECM=OFF \
        -DWITH_PRIMESIEVE=OFF \
        -DWITH_LLVM=OFF \
        -DWITH_BFD=OFF \
        -DWITH_TCMALLOC=OFF \
        -DWITH_OPENMP=OFF \
        -DWITH_PTHREAD=OFF \
        -DWITH_COTIRE=OFF \
        -DWITH_SYMENGINE_ASSERT=OFF \
        -DWITH_SYMENGINE_TEUCHOS=OFF \
        -DWITH_SYMENGINE_THREAD_SAFE=OFF \
        -DWITH_GENERATE_PARSER=OFF \
        -DWITH_SYSTEM_CEREAL=OFF \
        -DWITH_SYSTEM_FASTFLOAT=OFF \
        "$@"
    cmake --build "${build_dir}" --target symengine --parallel "$(nproc 2>/dev/null || echo 2)"
    test -f "${build_dir}/symengine/libsymengine.a"
    touch "${stamp}"
    end=$(date +%s)
    log "cmake build done in $((end - start))s: ${build_dir}/symengine/libsymengine.a"
}

symengine_include_flags() {
    local build_dir="$1"
    printf '%s\n' \
        "-I${SYMENGINE_SRC_DIR}" \
        "-I${build_dir}" \
        "-I${SYMENGINE_SRC_DIR}/symengine/utilities/cereal/include" \
        "-I${SYMENGINE_SRC_DIR}/symengine/utilities/fast_float/include" \
        "-isystem" "${SYMENGINE_BOOST_INCLUDE}"
}
