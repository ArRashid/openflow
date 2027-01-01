# Phase 5.2 shrinking rules. R8: the JNI bridge lowers Kotlin `external fun`
# methods to native symbols (Java_com_openflow_asr_TinyAsrNative_*); shrinking
# must not rename them or the native library cannot find them.

# Keep the JNI object and every native (external) method in it.
-keepclassmembers class com.openflow.asr.TinyAsrNative {
    native *;
}

# Reflection-free app: keep entry points (activities/services) and the
# Application class name stable for the manifest.
-keepclass public * extends android.app.Activity
-keepclass public * extends android.app.Application
-keepclass public * extends android.app.Service

# JSON/UTF-8 byte arrays cross the JNI boundary; keep the error helpers too.
-keepclassmembers class com.openflow.asr.TinyAsrNative {
    public *;
}
