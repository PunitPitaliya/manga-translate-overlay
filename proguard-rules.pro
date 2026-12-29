# Manga Translate Overlay — Play Store R8 Optimization Rules

-keepattributes Signature,InnerClasses,EnclosingMethod,AnnotationDefault,*Annotation*,SourceFile,LineNumberTable

# App entry points invoked by Android Framework
-keep class com.bravescreen.mangatranslator.MainActivity { *; }
-keep class com.bravescreen.mangatranslator.OverlayService { *; }

# Google AI Edge LiteRT-LM JNI + Kotlin runtime bridge
-keep class com.google.ai.edge.litertlm.** { *; }
-keep class kotlin.jvm.internal.** { *; }
-keep class kotlin.Metadata { *; }

# Google ML Kit Vision OCR, On-Device Translation & Startup Reflection
-keep class com.google.mlkit.** { *; }
-keep interface com.google.firebase.components.ComponentRegistrar { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
-keep class com.google.firebase.components.** { *; }
-keep class com.google.android.datatransport.** { *; }
-keep class androidx.startup.** { *; }
-keep class androidx.emoji2.** { *; }
-keep class androidx.lifecycle.** { *; }
-keep class com.google.android.gms.tasks.** { *; }
-keep class com.google.android.gms.common.** { *; }

# Ignore optional compile-only annotations & desktop references
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.checkerframework.**
-dontwarn java.lang.management.**
-dontwarn sun.misc.**
-dontwarn org.slf4j.**
