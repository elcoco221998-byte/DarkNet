# Keep gomobile JNI bindings intact for libgojni.so
-keep class go.** { *; }
-keep class engine.** { *; }

# Keep Shizuku UserService and AIDL
-keep class dev.darknet.service.PrivilegedService { *; }
-keep class dev.darknet.IDarkNetService { *; }
-keep class dev.darknet.IDarkNetService$** { *; }
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep class org.lsposed.hiddenapibypass.** { *; }

# Keep Android entry points
-keep class dev.darknet.DarkNetApp { *; }
-keep class dev.darknet.MainActivity { *; }
-keep class dev.darknet.ShareService { *; }
-keep class dev.darknet.DarkNetWidget { *; }
-keep class dev.darknet.DarkNetTileService { *; }

-dontwarn org.lsposed.hiddenapibypass.**
-dontwarn rikka.shizuku.**
