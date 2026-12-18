# Media3 session keeps its own rules; keep JNI bridge entry points.
-keepclasseswithmembernames class com.liquidcrystal.app.rust.RustBridge {
    native <methods>;
}
