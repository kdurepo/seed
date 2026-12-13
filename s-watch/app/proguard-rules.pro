# Samsung Health Sensor SDK is reached by reflection (SamsungBridge).
-keep class com.samsung.** { *; }
-dontwarn com.samsung.**
# App classes are small; keep names so reflection, JSON tool names and stack traces stay readable.
-keep class app.s.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# 3.1 launch crash on the watch: NoClassDefFoundError androidx.collection.ArraySet (used by play-services-base).
-keep class androidx.collection.** { *; }
# OpenAI SDK ships its own rules (META-INF/proguard); these cover optional parts it references.
-dontwarn com.github.victools.**
-dontwarn io.swagger.**
-dontwarn org.slf4j.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
