# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.kts.

# Keep line numbers for crash reporting
-keepattributes SourceFile,LineNumberTable

# Compose
-keep class androidx.compose.** { *; }

-keep class com.sun.jna.** { *; }
-keep class * extends com.sun.jna.** { *; }
-keep class breez_sdk_spark.** { *; }
-keep class org.bitcoindevkit.** { *; }
-dontwarn java.awt.**

-keep class com.possatstack.app.navigation.AppDestination { *; }
-keep class com.possatstack.app.navigation.AppDestination$* { *; }
