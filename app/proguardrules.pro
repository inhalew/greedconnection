-keepattributes JavascriptInterface,RuntimeVisibleAnnotations
-keepclassmembers class com.greedconnection.webbridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class in.dragonbra.javasteam.** { *; }
-keep class com.google.protobuf.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class com.github.luben.zstd.** { *; }
-dontwarn in.dragonbra.javasteam.**
-dontwarn org.bouncycastle.**
-dontwarn com.google.protobuf.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.naming.**
-dontwarn java.lang.invoke.**
-dontwarn org.slf4j.**
