# BouncyCastle is used only to create the phone's client certificate. Parts of it are
# looked up by name at runtime, so keep it whole rather than risk a broken first launch.
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
