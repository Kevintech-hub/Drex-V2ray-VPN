-keep class libv2ray.** { *; }
-keep class go.** { *; }
# AndroidLibXrayLite calls these generated Java bindings from Go/JNI.
-keep class libv2ray.** { *; }
-keep class go.** { *; }
-keep class * implements libv2ray.CoreCallbackHandler { *; }
