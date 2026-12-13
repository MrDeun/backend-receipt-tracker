# ML Kit text recognition is bundled in the dependency.
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**

# Keep kotlinx.serialization generated serializers.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class org.example.receipttracker.** {
    *** Companion;
}
-keepclasseswithmembers class org.example.receipttracker.** {
    kotlinx.serialization.KSerializer serializer(...);
}
