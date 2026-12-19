-keep class com.opensky.android.** { *; }

# Compile-only annotations referenced by Tink (security-crypto) and OkHttp
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.**
