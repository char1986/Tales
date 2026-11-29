# Keep kotlinx.serialization DTOs for book.json contract
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class com.family.tales.domain.** {
    *** Companion;
}
