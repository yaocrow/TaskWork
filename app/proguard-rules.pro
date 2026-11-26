# TaskWork R8 rules
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-dontnote kotlinx.serialization.**

# kotlinx.serialization: generated serializers and their Companion accessors.
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.taskwork.**$$serializer { *; }
-keepclassmembers class com.taskwork.** {
    *** Companion;
}

# Room generates the implementation at build time and the app references it directly.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-dontwarn androidx.room.paging.**

# OkHttp uses optional platform integrations that are absent on Android.
-dontwarn okhttp3.**
-dontwarn okio.**
# R8 may rename enum constants. Several enum *names* cross a persistence or wire boundary:
#  - ProviderType / ProviderProtocol are stored in Room and parsed back with fromName();
#  - ChatRole is stored in messages and parsed with ChatRole.valueOf();
#  - ChatRole is also lowercased into the OpenAI wire role;
#  - StopReason is stored as the task status;
#  - AgentToolMode / ScreenshotMode are stored preference names.
-keep enum com.taskwork.ai.model.ProviderType { *; }
-keep enum com.taskwork.ai.model.ProviderProtocol { *; }
-keep enum com.taskwork.ai.provider.ChatRole { *; }
-keep enum com.taskwork.agent.StopReason { *; }
-keep enum com.taskwork.agent.AgentToolMode { *; }
-keep enum com.taskwork.agent.ScreenshotMode { *; }

# Tink (pulled in by androidx.security:security-crypto) only carries these Error Prone
# annotations at compile time; they are not present on the Android runtime classpath.
-dontwarn com.google.errorprone.annotations.**

# PDFBox-Android optionally uses a JPEG2000 decoder that is not bundled. Text extraction
# never invokes it; scanning pages render through Android's PdfRenderer instead.
-dontwarn com.gemalto.jp2.**
# PDFBox has optional ImageIO code paths that do not exist on Android.
-dontwarn javax.imageio.**

# ONNX Runtime is driven entirely through JNI, so R8 must not rename or strip its classes.
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Vosk talks to libvosk.so through JNA. Both layers resolve classes by name at runtime, so
# R8 must keep them intact.
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-dontwarn org.vosk.**
-dontwarn com.sun.jna.**
-dontwarn java.awt.**
