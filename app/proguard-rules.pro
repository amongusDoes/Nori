# Hina release rules. R8 shrinks and obfuscates the release build; only what it cannot see from the code is kept here.

# Settings persist enum names (clock style, wallpaper fit...); keep the lookups R8 would otherwise strip.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ML Kit subject segmentation (depth wallpapers) wires itself up with Dagger and reflection.
# R8 broke that before, so keep these packages whole.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_subject_segmentation.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-keep class com.google.android.odml.** { *; }
-keep class dagger.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.odml.**
-dontwarn dagger.**
