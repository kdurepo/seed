# Samsung Health Sensor SDK is reached by reflection (SamsungBridge).
-keep class com.samsung.** { *; }
-dontwarn com.samsung.**
# App classes are small; keep names so reflection, JSON tool names and stack traces stay readable.
-keep class app.s.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
