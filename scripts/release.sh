#!/usr/bin/env bash
#
# 发布 BedCC：编译三个产物、打 tag、创建 GitHub release 并上传。
#
# 为什么需要脚本：产物必须用固定名字。手机端的 APK_ASSET_NAME 是硬编码的
# 「bedcc-android.apk」，而 Gradle 产出叫 app-debug.apk；电脑端的
# asset_name() 拼的是「bedcc-<os>-<arch>[.exe]」。任何一处名字对不上，
# 更新功能就只会报「release 里没有对应产物」。手工改名容易漏，交给脚本。
#
# 用法:
#   ./scripts/release.sh --bump 0.2.1   # 升版号（写回两个文件）+ 发布
#   ./scripts/release.sh --bump=0.2.1   # 同上，另一种写法
#   ./scripts/release.sh                # 用现有的版本号发布
#   ./scripts/release.sh v0.2.1         # 显式指定 tag
#   ./scripts/release.sh --dry-run      # 只编译打包，不推送
#
# 撤回发布:
#   gh release delete v0.2.1 --cleanup-tag
#
# 前置：gh 已登录（gh auth status），mingw-w64-gcc 已安装（交叉编译 Windows）

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DIST="$ROOT/dist"
DRY_RUN=0
TAG=""
BUMP=""

# 单循环解析：--bump 既能跟 = 也能分开写，用 shift 逐个吃
while [ $# -gt 0 ]; do
    case "$1" in
        --dry-run) DRY_RUN=1; shift ;;
        --bump)    [ $# -ge 2 ] || { echo "--bump 需要一个版本号，如 --bump 0.2.1" >&2; exit 2; }
                   BUMP="$2"; shift 2 ;;
        --bump=*)  BUMP="${1#--bump=}"; shift ;;
        v*)        TAG="$1"; shift ;;
        *)         echo "未知参数: $1" >&2; exit 2 ;;
    esac
done

say()  { printf '\n\033[1;36m==> %s\033[0m\n' "$*"; }
warn() { printf '\033[1;33m[警告] %s\033[0m\n' "$*"; }
die()  { printf '\033[1;31m[错误] %s\033[0m\n' "$*" >&2; exit 1; }

# 找一个可用的编辑器：用户偏好的排前面，找不到再按常见程度退
pick_editor() {
    for candidate in "${EDITOR:-}" "${VISUAL:-}" nano micro vim vi; do
        [ -n "$candidate" ] || continue
        if command -v "$candidate" >/dev/null 2>&1; then
            echo "$candidate"
            return 0
        fi
    done
    echo ""
}

# ---- --bump：只改两个源文件，改完就退出 ----
# 脚本不碰 git 提交：发布是对外的动作，提交应该由人确认后再做。
if [ -n "$BUMP" ]; then
    [[ "$BUMP" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "版本号格式应为 X.Y.Z，收到：$BUMP"

    # 升版号本身不检查工作区：它只改两个文件，和仓库里其他改动互不干扰。
    # 真正需要干净工作区的是发布 —— 那里会把当前代码打成 tag。

    say "升级版本号 → $BUMP"

    # Cargo.toml：只改第一个 version = "..."（即 [package] 里的那个）
    sed -i "0,/^version = \".*\"$/s//version = \"$BUMP\"/" "$ROOT/server-rust/Cargo.toml"

    # build.gradle.kts：versionName 跟着改，versionCode 自增
    OLD_CODE=$(grep -m1 'versionCode' "$ROOT/android/app/build.gradle.kts" | sed 's/[^0-9]//g')
    NEW_CODE=$((OLD_CODE + 1))
    sed -i -e "s/versionName = \"[^\"]*\"/versionName = \"$BUMP\"/" \
           -e "s/versionCode = $OLD_CODE/versionCode = $NEW_CODE/" \
           "$ROOT/android/app/build.gradle.kts"

    printf '  Cargo.toml        → %s\n' "$BUMP"
    printf '  versionName       → %s\n' "$BUMP"
    printf '  versionCode       %s → %s\n' "$OLD_CODE" "$NEW_CODE"
    echo
    echo "  已修改以下文件，请手动提交后重新运行本脚本（不带 --bump）："
    git -C "$ROOT" status --porcelain | sed 's/^/    /'
    exit 0
fi

# ---- 版本号：默认取 Cargo.toml，并与 Android 对齐 ----
CARGO_VER="$(grep -m1 '^version' "$ROOT/server-rust/Cargo.toml" | sed 's/.*"\(.*\)".*/\1/')"
ANDROID_VER="$(grep -m1 'versionName' "$ROOT/android/app/build.gradle.kts" | sed 's/.*"\(.*\)".*/\1/')"

if [ "$CARGO_VER" != "$ANDROID_VER" ]; then
    die "两端版本号不一致：server-rust=$CARGO_VER android=$ANDROID_VER
版本协商依赖两者相同，先统一再发布。"
fi

[ -n "$TAG" ] || TAG="v$CARGO_VER"
VERSION="${TAG#v}"

say "发布 $TAG（版本 $VERSION）"

# ---- 前置检查 ----
if [ "$DRY_RUN" -eq 0 ]; then
    command -v gh >/dev/null || die "未安装 gh（GitHub CLI）"
    gh auth status >/dev/null 2>&1 || die "gh 未登录，先执行 gh auth login"

    # 判定源必须是现场，不是本地 .git：
    # 用户在网页上删了 release/tag，本地 tag 还在，只查本地会误报已存在。
    say "检查 $TAG 是否已被占用"

    if gh release view "$TAG" >/dev/null 2>&1; then
        die "GitHub 上已存在 release $TAG。\n删除后重试：gh release delete $TAG --cleanup-tag\n或升版号：--bump <新版本>"
    fi
    if git -C "$ROOT" ls-remote --tags origin "refs/tags/$TAG" 2>/dev/null | grep -q .; then
        die "远程仓库已有 tag $TAG。\n删除后重试：git push origin :$TAG"
    fi
    # 本地残留的 tag 会让后面的 git tag 失败，一并清掉
    if git -C "$ROOT" rev-parse "$TAG" >/dev/null 2>&1; then
        warn "本地残留 tag $TAG（远程已无），自动删除"
        git -C "$ROOT" tag -d "$TAG" >/dev/null
    fi

    [ -z "$(git -C "$ROOT" status --porcelain)" ] || die "工作区有未提交改动，先提交"
fi

# ---- 编译 ----
say "编译服务端（Linux）"
cargo build --release --manifest-path "$ROOT/server-rust/Cargo.toml"

say "编译服务端（Windows）"
if command -v x86_64-w64-mingw32-gcc >/dev/null; then
    cargo build --release --target x86_64-pc-windows-gnu \
        --manifest-path "$ROOT/server-rust/Cargo.toml"
else
    warn "未安装 mingw-w64-gcc，跳过 Windows 产物"
fi

say "编译 Android APK（release，未签名）"
(cd "$ROOT/android" && ./gradlew :app:assembleRelease -q)

mkdir -p "$DIST"

# ---- 签名 ----
# 不放在 Gradle 里：那样密码得写进 properties 或环境变量，总归要落盘。
# apksigner 会交互式提示输入，密码只在内存里停几秒。
KEYSTORE="${BEDCC_KEYSTORE:-/home/liuqingxue/secret/andriod-signature-key/BedCC/bedcc-release.jks}"
KEY_ALIAS="${BEDCC_KEY_ALIAS:-bedcc}"

[ -f "$KEYSTORE" ] || die "找不到密钥文件：$KEYSTORE
可用 BEDCC_KEYSTORE 环境变量指定路径"

APKSIGNER=$(ls -1 "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1)
[ -n "$APKSIGNER" ] || die "找不到 apksigner，检查 Android SDK 的 build-tools"

say "签名 APK"
UNSIGNED_APK="$ROOT/android/app/build/outputs/apk/release/app-release-unsigned.apk"
[ -f "$UNSIGNED_APK" ] || die "找不到未签名 APK：$UNSIGNED_APK"

# 密码通过 stdin 输给 apksigner，不走它的英文交互界面：
# 这样提示语可控、且失败时不会泼一屏 Java 堆栈。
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

    # 只转述关键原因，不把整个堆栈倒给用户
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

[ "$signed" -eq 1 ] || die "签名连续失败，已放弃。\n密钥：$KEYSTORE\n别名：$KEY_ALIAS"

# 确认签名真的上去了，免得发一个装不上的包出去
"$APKSIGNER" verify --print-certs "$DIST/bedcc-android.apk" | head -2

# ---- 收集其余产物：名字必须与更新逻辑里的常量一致 ----
say "整理服务端产物到 dist/"

install_artifact() {
    local src="$1" dst="$2"
    [ -f "$src" ] || die "找不到产物：$src"
    cp -f "$src" "$DIST/$dst"
    chmod 755 "$DIST/$dst" 2>/dev/null || true
    printf '  %-32s %s\n' "$dst" "$(du -h "$DIST/$dst" | cut -f1)"
}

install_artifact "$ROOT/server-rust/target/release/bedcc" \
                 "bedcc-linux-x86_64"

if [ -f "$ROOT/server-rust/target/x86_64-pc-windows-gnu/release/bedcc.exe" ]; then
    install_artifact "$ROOT/server-rust/target/x86_64-pc-windows-gnu/release/bedcc.exe" \
                     "bedcc-windows-x86_64.exe"
fi

if [ "$DRY_RUN" -eq 1 ]; then
    say "dry-run：产物已生成于 dist/，未推送"
    exit 0
fi

# ---- 打 tag 并发布 ----
# ---- 标题与发布说明 ----
# 标题默认「BedCC X.Y.Z」，可改；说明预填上一个 tag 以来的提交。
# 非交互环境（CI、管道）跳过询问，用默认值。
TITLE="BedCC $VERSION"
NOTES_FILE=$(mktemp)
trap 'rm -f "$NOTES_FILE"' EXIT

PREV_TAG=$(git -C "$ROOT" describe --tags --abbrev=0 HEAD 2>/dev/null || true)
if [ -n "$PREV_TAG" ]; then
    # 当前 HEAD 可能就停在某个 tag 上，那要往前退一步，
    # 否则范围是空的
    [ "$(git -C "$ROOT" rev-list -n1 "$PREV_TAG")" = "$(git -C "$ROOT" rev-list -n1 HEAD)" ] \
        && PREV_TAG=$(git -C "$ROOT" describe --tags --abbrev=0 "$PREV_TAG^" 2>/dev/null || true)
fi

if [ -n "$PREV_TAG" ]; then
    git -C "$ROOT" log --pretty=format:'- %s' "$PREV_TAG"..HEAD > "$NOTES_FILE"
    RANGE_DESC="$PREV_TAG..HEAD"
else
    git -C "$ROOT" log --pretty=format:'- %s' > "$NOTES_FILE"
    RANGE_DESC="全部提交"
fi

if [ -t 0 ] && [ -t 1 ]; then
    say "发布标题"
    read -r -p "  标题 [$TITLE]: " input_title
    [ -n "${input_title:-}" ] && TITLE="$input_title"

    say "发布说明（预填来自 $RANGE_DESC）"
    echo "  当前内容："
    sed 's/^/    /' "$NOTES_FILE"
    echo
    echo "  回车 = 打开编辑器修改（退出编辑器就是继续，不是取消）"
    echo "  s    = 就用上面这些内容"
    echo "  q    = 取消发布"
    read -r -p "  选择 [回车/s/q]: " choice
    case "${choice:-}" in
        q|Q) die "已取消" ;;
        s|S) : ;;
        *)
            EDITOR_BIN=$(pick_editor)
            if [ -z "$EDITOR_BIN" ]; then
                warn "没找到任何可用的编辑器，沿用预填内容"
            else
                echo "  使用 $EDITOR_BIN 打开…"
                "$EDITOR_BIN" "$NOTES_FILE"
                echo
                echo "  修改后的内容："
                sed 's/^/    /' "$NOTES_FILE"
            fi
            ;;
    esac
fi

NOTES=$(cat "$NOTES_FILE")
[ -n "$NOTES" ] || NOTES="BedCC $VERSION"

say "创建 tag $TAG"
# 真正动手前的最后一道确认：ttag 推送出去就不好看了，
# 给一个能反悔的机会。
if [ -t 0 ] && [ -t 1 ]; then
    echo "  将要："
    echo "    1. 打 tag $TAG 并推送到远程"
    echo "    2. 创建 GitHub release 并上传 $(ls -1 "$DIST" | wc -l) 个产物"
    echo "    3. 发布后无法静默撤回，需 gh release delete $TAG --cleanup-tag"
    echo
    read -r -p "  确认发布？[y/N] " confirm
    case "${confirm:-}" in
        y|Y|yes|YES) ;;
        *) die "已取消，什么都没推" ;;
    esac
fi

git -C "$ROOT" tag -a "$TAG" -m "BedCC $VERSION"
git -C "$ROOT" push origin "$TAG"

say "创建 GitHub release 并上传产物"
# gh 在仓库目录下会自动识别 remote，不需要 --repo；
# 同一个 tag 已有 release 时它会返回 422 并拒绝，不会重复发布
ASSETS=("$DIST/bedcc-linux-x86_64" "$DIST/bedcc-android.apk")
[ -f "$DIST/bedcc-windows-x86_64.exe" ] && ASSETS+=("$DIST/bedcc-windows-x86_64.exe")

gh release create "$TAG" \
    --title "$TITLE" \
    --notes "$NOTES" \
    "${ASSETS[@]}"

say "完成：$TAG 已发布"
echo
echo "两端更新功能现在可以验证了："
echo "  电脑端：启动后按 U"
echo "  手机端：启动页点「检查更新」"
