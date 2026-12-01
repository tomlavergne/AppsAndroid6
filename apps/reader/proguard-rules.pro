# Pont JavaScript du lecteur (reader/Bridge.kt) : ses méthodes sont appelées par leur nom depuis reader.js.
-keepclassmembers class fr.lecture.reader.Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
