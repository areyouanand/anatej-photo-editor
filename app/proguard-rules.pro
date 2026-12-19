# Anatej keeps
-keep class com.anatej.photo.model.** { *; }
-keep class org.tensorflow.lite.** { *; }
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-dontwarn org.tensorflow.lite.**
# ML Kit registers MediaPipe methods by their original class names and JNI signatures.
-keep class com.google.android.gms.internal.mlkit_vision_mediapipe.** { *; }
# LiteRT loads both its interpreter and runtime bindings through JNI.
-keep class com.google.ai.edge.litert.** { *; }
