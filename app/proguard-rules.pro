# JNI 桥：Rust 核心按类名/方法名查找回调，NativeBridge 及其成员不可混淆或裁剪
-keep class com.ferry.transfer.core.NativeBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Rust 通过 JNI 调用 NativeBridge.onNativeEvent(String, String)
-keepclassmembers class com.ferry.transfer.core.NativeBridge {
    public void onNativeEvent(java.lang.String, java.lang.String);
}