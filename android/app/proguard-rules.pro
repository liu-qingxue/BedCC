# R8 混淆规则。
#
# 原则：只保护「通过反射按名字查找」的库，其余交给 R8 自由裁剪。
# 过度 keep 会让体积回到 debug 的水平，等于白开混淆。

# ---- 崩溃排查 ----
# 保留行号，否则崩溃堆栈全是 a.b.c，无法定位
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---- BouncyCastle ----
# Ed25519 走的是 lightweight API，但 BC 内部大量按名字反射加载算法
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

# ---- OkHttp / Okio ----
# 有些路径通过反射访问平台实现
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.jsse.**

# ---- JSch（原项目遗留的 SSH 依赖）----
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**

# ---- ML Kit 条码扫描 ----
# 模型加载与回调依赖类名保持
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**

# ---- 协程 ----
# 内部有按名字查找的调试与异常恢复逻辑
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# ---- 保留 Parcelable / Serializable 的构造函数 ----
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    !static !transient <fields>;
}
