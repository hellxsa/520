# JS bridge must keep its annotated members
-keepclassmembers class com.gamer520.app.QrBridge {
    public *;
}
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**
