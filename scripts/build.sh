#!/usr/bin/env bash
#
# 编译 + 签名 BedCC 的三个产物，输出到 dist/。
#
# 单独可用：开发时想装个签名版验证更新链路，跑一次就行，不用走整套发布流程。
# 发布脚本会调用它，所以产物命名规则只在这里维护一处。
#
# 用法:
#   ./scripts/build.sh                 # 全编译（Linux + Windows + APK）
#   ./scripts/build.sh --android-only  # 只出 APK，开发时最常用
#   ./scripts/build.sh --server-only   # 只出服务端
#
# 签名：私钥密码在签名那一刻交互输入，不落盘。可用环境变量覆盖密钥位置：
#   BEDCC_KEYSTORE=/path/to/key.jks
#   BEDCC_KEY_ALIAS=bedcc

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DIST="$ROOT/dist"
ANDROID_ONLY=0
SERVER_ONLY=0

while [ $# -gt 0 ]; do
    case "$1" in
        --android-only) ANDROID_ONLY=1; shift ;;
        --server-only)  SERVER_ONLY=1;  shift ;;
        -h|--help)
            sed -n '2,14p' "${BASH_SOURCE[0]}" | sed 's/^#\{1\} \{0,1\}//'
            exit 0 ;;
        *) echo "未知参数: $1" >&2; exit 2 ;;
    esac
done

say()  { printf '\n\033[1;36m==> %s\033[0m\n' "$*"; }
warn() { printf '\033[1;33m[警告] %s\033[0m\n' "$*"; }
die()  { printf '\033[1;31m[错误] %s\033[0m\n' "$*" >&2; exit 1; }

mkdir -p "$DIST"

install_artifact() {
    local src="$1" dst="$2"
    [ -f "$src" ] || die "找不到产物：$src"
    cp -f "$src" "$DIST/$dst"
    chmod 755 "$DIST/$dst" 2>/dev/null || true
    printf '  %-32s %s\n' "$dst" "$(du -h "$DIST/$dst" | cut -f1)"
}

# ---- 服务端 ----
if [ "$ANDROID_ONLY" -eq 0 ]; then
    say "编译服务端（Linux）"
    cargo build --release --manifest-path "$ROOT/server-rust/Cargo.toml"

    if rustup target list --installed 2>/dev/null | grep -qx "x86_64-pc-windows-gnu"; then
        say "编译服务端（Windows，交叉编译）"
        cargo build --release --target x86_64-pc-windows-gnu \
            --manifest-path "$ROOT/server-rust/Cargo.toml"
    else
        warn "未安装 x86_64-pc-windows-gnu target，跳过 Windows 产物"
        warn "  安装：rustup target add x86_64-pc-windows-gnu && sudo pacman -S mingw-w64-gcc"
    fi
fi

# ---- Android ----
if [ "$SERVER_ONLY" -eq 0 ]; then
    say "编译 Android APK（release，未签名）"
    (cd "$ROOT/android" && ./gradlew :app:assembleRelease -q)

    # 签名不放在 Gradle 里：那样密码得写进 properties 或环境变量，总归要落盘。
    # apksigner 走 stdin 收密码，只在内存里停几秒。
    KEYSTORE="${BEDCC_KEYSTORE:-$HOME/secret/andriod-signature-key/BedCC/bedcc-release.jks}"
    KEY_ALIAS="${BEDCC_KEY_ALIAS:-bedcc}"

    [ -f "$KEYSTORE" ] || die "找不到密钥文件：$KEYSTORE
用 BEDCC_KEYSTORE 环境变量指定路径"

    APKSIGNER=$(ls -1 "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/apksigner 2>/dev/null \
                | sort -V | tail -1)
    [ -n "$APKSIGNER" ] || die "找不到 apksigner，检查 Android SDK 的 build-tools"

    UNSIGNED_APK="$ROOT/android/app/build/outputs/apk/release/app-release-unsigned.apk"
    [ -f "$UNSIGNED_APK" ] || die "找不到未签名 APK：$UNSIGNED_APK"

    say "签名 APK"
    ERRLOG=$(mktemp)
    signed=0
    for attempt in 1 2 3; do
        rm -f "$DIST/bedcc-android.apk"

        printf '  密钥密码（输入不显示）：'
        IFS= read -rs ks_pass
        echo

        if printf '%s\n' "$ks_pass" | "$APKSIGNER" sign \
                --ks "$KEYSTORE" \
                --ks-key-alias "$KEY_ALIAS" \
                --ks-pass stdin \
                --out "$DIST/bedcc-android.apk" \
                "$UNSIGNED_APK" >/dev/null 2>"$ERRLOG"; then
            unset ks_pass
            signed=1
            break
        fi
        unset ks_pass

        # 只转述关键原因，不把整个 Java 堆栈倒给用户
        reason=$(grep -m1 -iE "password was incorrect|bad padding|not found|no key|invalid" "$ERRLOG" \
                 || grep -m1 -E "^(java\.|Caused by)" "$ERRLOG" \
                 || echo "未知错误")
        case "$reason" in
            *password*|*padding*) echo "  密码不对。" ;;
            *not\ found*|*no\ key*) echo "  找不到别名 $KEY_ALIAS，检查密钥文件是否正确。" ;;
            *) echo "  签名失败：$reason" ;;
        esac

        [ "$attempt" -lt 3 ] && echo "  再试一次（$attempt/3）…"
    done
    rm -f "$ERRLOG"

    [ "$signed" -eq 1 ] || die "签名连续失败，已放弃。
密钥：$KEYSTORE
别名：$KEY_ALIAS"

    # 确认签名真的上去了，免得发一个装不上的包出去
    "$APKSIGNER" verify --print-certs "$DIST/bedcc-android.apk" | head -2
fi

# ---- 拷到 dist/ ----
say "整理产物到 dist/"
if [ "$ANDROID_ONLY" -eq 0 ]; then
    install_artifact "$ROOT/server-rust/target/release/bedcc" "bedcc-linux-x86_64"
    if [ -f "$ROOT/server-rust/target/x86_64-pc-windows-gnu/release/bedcc.exe" ]; then
        install_artifact "$ROOT/server-rust/target/x86_64-pc-windows-gnu/release/bedcc.exe" \
                         "bedcc-windows-x86_64.exe"
    fi
fi

[ -f "$DIST/bedcc-android.apk" ] && \
    printf '  %-32s %s\n' "bedcc-android.apk" "$(du -h "$DIST/bedcc-android.apk" | cut -f1)"

say "构建完成"
