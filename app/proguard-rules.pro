# Royal YT Music (com.royalyt.music) Production ProGuard & R8 Rules

# Keep source file and line numbers for crash diagnostics
-keepattributes SourceFile,LineNumberTable
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep all Room Entities, DAOs, Database classes, DataStore models, and Repositories intact
-keep class com.royalyt.music.data.** { *; }
-keepclassmembers class com.royalyt.music.data.** { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }
-keep @androidx.room.Database class * { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Keep AudioPlaybackService, DownloadForegroundService, AudioEffects, and Utility classes intact
-keep class com.royalyt.music.service.** { *; }
-keepclassmembers class com.royalyt.music.service.** { *; }
-keep class com.royalyt.music.util.** { *; }
-keepclassmembers class com.royalyt.music.util.** { *; }

# Keep DataStore Preferences & Protobuf classes
-keep class androidx.datastore.** { *; }
-dontwarn androidx.datastore.**

# Keep Media3 ExoPlayer & MediaSession classes
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Keep OkHttp & org.json for YouTube InnerTube extractor
-keep class org.json.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**

# Keep TeamNewPipe NewPipeExtractor & Rhino JS engine classes
-keep class org.schabi.newpipe.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class com.grack.nanojson.** { *; }
-dontwarn org.schabi.newpipe.**
-dontwarn org.mozilla.javascript.**

# Keep Firebase Auth, Firestore, Core & Play Services classes
-keep class com.google.firebase.** { *; }
-keepclassmembers class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**

# Keep Jetpack Credential Manager & Google Identity Sign-In
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
-dontwarn androidx.credentials.**
-dontwarn com.google.android.libraries.identity.googleid.**

# Keep BiometricPrompt & Coil image loader
-keep class androidx.biometric.** { *; }
-keep class coil.** { *; }
-dontwarn coil.**

# Keep home screen AppWidgetProvider
-keep class com.royalyt.music.widget.** { *; }
-keepclassmembers class com.royalyt.music.widget.** { *; }

# Keep Start.io (StartApp) In-App Android SDK classes
-keep class com.startapp.** { *; }
-keepattributes Exceptions, InnerClasses, Signature, Deprecated, SourceFile, LineNumberTable, *Annotation*, EnclosingMethod
-dontwarn com.startapp.**
