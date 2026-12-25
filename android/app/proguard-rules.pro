# Keep kotlinx.serialization & WebRTC classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class com.vaanilocal.app.model.**$$serializer { *; }
-keepclassmembers class com.vaanilocal.app.model.** { *** Companion; }
-keep class org.webrtc.** { *; }
