# LSPosed loads the entry by its literal name in assets/xposed_init.
-keep class Columbina.Hyposelenia.Entry { *; }
-keep class * implements de.robv.android.xposed.IXposedHookLoadPackage { *; }
# JNI_OnLoad registers this exact class and its native method names.
-keep class Columbina.Hyposelenia.InputNative { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
