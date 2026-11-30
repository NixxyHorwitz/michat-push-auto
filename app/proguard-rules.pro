# Aturan R8 untuk build release MiChat Push Auto.
# Kelas yang dirujuk di AndroidManifest (Activity, Service, Receiver) otomatis dipertahankan.

# Simpan info baris untuk membaca crash report, tapi sembunyikan nama file asli
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Buang log debug/verbose/info di release (tidak membocorkan alur lisensi lewat logcat)
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
