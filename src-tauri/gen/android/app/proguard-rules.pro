# Tauri's Rust <-> Kotlin JNI bridge relies on reflection to invoke plugin
# commands; keep the generated bindings and plugin classes intact under R8.
-keep class app.harbor.** { *; }
-keep class app.tauri.** { *; }
-keepclassmembers class * {
    @app.tauri.annotation.Command <methods>;
}
