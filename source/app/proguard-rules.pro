# ML Kit creates these by name, from entries in the manifest.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
# The model engine reaches its Kotlin side by name, from native code.
-keep class com.google.ai.edge.litertlm.** { *; }
