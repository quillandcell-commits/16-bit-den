# 16-Bit Den release (R8) rules.
#
# Room, Compose, Play Billing, AndroidX and kotlinx-coroutines ship their own consumer rules;
# only what R8 can't see on its own is listed here.

# JNI: libdenfrontend.so binds to these by name (Java_com_quillandcell_bitden_emu_NativeBridge_*).
# Renaming the class or any external method would make System.loadLibrary succeed but every
# call fail with UnsatisfiedLinkError.
-keep class com.quillandcell.bitden.emu.NativeBridge { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Enum names are stored in SharedPreferences and in Room (aspect/shader/region/chip/cheat format,
# controller actions, touch control ids). Keep the names so saved settings still match after an
# update built with different obfuscation.
-keepclassmembers enum com.quillandcell.bitden.** {
    <fields>;
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Readable crash stack traces (Play Console de-obfuscates with the uploaded mapping.txt).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Room: the generated DenDatabase_Impl is created by reflection (Room.databaseBuilder). Room's own
# consumer rules already cover this; repeated here so the release build never depends on them.
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# Play Billing (freemium flavor only; matches nothing in the paid flavor). The library ships
# consumer rules too; keeping its small public API whole costs ~100 KB and removes any doubt
# about the purchase flow working in minified builds.
-keep class com.android.billingclient.api.** { *; }
-dontwarn com.android.billingclient.**

# .7z support (commons-compress + its commons-io/lang3/codec helpers). Optional formats it can
# also handle (Brotli, Zstandard, Pack200) need libraries the app doesn't ship and never calls.
-dontwarn org.brotli.dec.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**
-dontwarn org.osgi.**
-dontwarn java.beans.**
-dontwarn java.lang.StackWalker**
-dontwarn javax.annotation.**
