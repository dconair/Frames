# Zustand der Enums steht mit `raw` in den Einstellungen, Namen dürfen also gekürzt werden.
# Die gespeicherten Zugänge (kotlinx.serialization) bringen ihre Regeln selbst mit.
-dontwarn org.checkerframework.**
-dontwarn com.google.errorprone.**
# Keine Protokollausgaben im Release: Adressen von Debrid-Addons tragen persönliche Schlüssel.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}
