# Keep serialization metadata for kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontwarn kotlinx.serialization.**
-keepclassmembers class com.starreacher.app.** { *** Companion; }
