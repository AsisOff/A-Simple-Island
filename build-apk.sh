#!/usr/bin/env bash
# Builds rust-core (.so per ABI) -> jniLibs, then the debug APK.
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="${JAVA_HOME:-$HOME/.local/jdk17}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export PATH="$JAVA_HOME/bin:$PATH"

NDK="$ANDROID_HOME/ndk/27.2.12479018"
[ -d "$NDK" ] || { echo "NDK not found at $NDK"; exit 1; }

build_abi() {
  local triple="$1" abi="$2" clang="$3"
  local bin="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
  export CC="$bin/${clang}28-clang"
  export CXX="$bin/${clang}28-clang++"
  export AR="$bin/llvm-ar"
  export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$bin/${clang}28-clang"
  export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$bin/${clang}28-clang"
  cargo build --release --target "$triple" --manifest-path rust-core/Cargo.toml
  mkdir -p "app/src/main/jniLibs/$abi"
  cp "rust-core/target/$triple/release/libliquidcrystal_core.so" "app/src/main/jniLibs/$abi/libliquidcrystal_core.so"
}

build_abi aarch64-linux-android arm64-v8a aarch64-linux-android
build_abi x86_64-linux-android x86_64 x86_64-linux-android

echo "sdk.dir=$ANDROID_HOME" > local.properties
./gradlew :app:assembleDebug --no-daemon
ls -lh app/build/outputs/apk/debug/*.apk
