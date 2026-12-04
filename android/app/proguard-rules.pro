# Room 实体 / DAO / Database 依赖注解与反射，必须完整保留
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class com.dailyrecord.app.data.** { *; }
-keep class androidx.room.** { *; }
-dontwarn androidx.room.**

# Compose / Navigation 运行时依赖
-dontwarn androidx.compose.**
-dontwarn androidx.lifecycle.**
-keep class androidx.navigation.compose.** { *; }

# 系统指纹验证：内部使用 Fragment 与反射，R8 下显式保留，避免真机上弹不出来
-keep class androidx.biometric.** { *; }
-dontwarn androidx.biometric.**

# Kotlin 协程兜底
-dontwarn kotlinx.coroutines.**
-keepclassmembers class kotlinx.coroutines.** { *; }

# DataStore Preferences 内置 protobuf-lite 通过反射按名字查找 DEFAULT_INSTANCE 字段。
# AGP 9.5.3 的新 R8 会把字段名混淆成 f，导致真机崩溃：Field xxx.f not found。
# 必须保留 PreferencesProto 各消息类的字段名不被混淆。
-keep class androidx.datastore.preferences.PreferencesProto$** { *; }
-keepclassmembers class androidx.datastore.preferences.protobuf.** {
    public static final ** DEFAULT_INSTANCE;
    public static final ** PARSER;
}
# 桌面小组件的 Glance 也内置了 protobuf-lite，存在同类反射字段崩溃风险
-keep class androidx.glance.appwidget.protobuf.** {
    public static final ** DEFAULT_INSTANCE;
    public static final ** PARSER;
}
