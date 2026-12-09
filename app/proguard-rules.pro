# Keep Android entry points (Application, Activity, Services)
-keep class com.example.NetCruiserApp { *; }
-keep class com.example.MainActivity { *; }
-keep class com.example.media.NetCruiserMediaService { *; }

# Keep JavascriptInterface methods used by WebView media sniffer, touch context, and blob downloads
-keepattributes *Annotation*,JavascriptInterface
-keepclassmembers class com.example.browser.NetCruiserMediaJsBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Room Database
-keep class * extends androidx.room.RoomDatabase { *; }
-dontwarn androidx.room.room-compiler**

# WireGuard Tunnel & JNI Go backend (keep only GoBackend JNI methods and Android VpnService entry point)
-keep class com.wireguard.android.backend.GoBackend {
    public <init>(android.content.Context);
    native <methods>;
}
-keep class com.wireguard.android.backend.GoBackend$VpnService {
    public <init>();
}

# Media3 / ExoPlayer (consumer rules inside androidx.media3 AARs handle internal components;
# keep only the MediaSessionService entry point and FFmpeg decoder JNI bridge)
-keep class * extends androidx.media3.session.MediaSessionService { *; }
-keep class androidx.media3.decoder.ffmpeg.FfmpegLibrary {
    native <methods>;
    public static boolean isAvailable(...);
}
-keep class androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer {
    public <init>(...);
}
-keep class androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder {
    native <methods>;
}

# WorkManager background download queue
-keep class com.example.media.MediaDownloadWorker { *; }
-keep class * extends androidx.work.CoroutineWorker { *; }
-keep class * extends androidx.work.Worker { *; }

# Transitive snakeyaml optional JavaBeans classes unavailable on Android
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.FeatureDescriptor
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor

