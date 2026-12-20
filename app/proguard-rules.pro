# R8 rules for the release build (isMinifyEnabled = true in app/build.gradle.kts).
#
# Most libraries ship their own rules inside their AAR (Compose, Room, DataStore, CameraX,
# AppCompat, Lifecycle, Navigation), and R8 picks those up by itself. What is here is what they
# do not cover. Each rule says why it exists, so the next person can tell whether it is still
# needed rather than leaving everything in out of fear.

# --- Crash reports you can read ---------------------------------------------------------------
# Keep file names and line numbers in stack traces. Play de-obfuscates names with the mapping
# file that AGP puts inside the bundle; line numbers it cannot recover if they are thrown away.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# --- MediaPipe (pose detection) ---------------------------------------------------------------
# The native pose landmarker calls back into Java by class and method name through JNI, and
# reads its options as protobuf messages whose fields are found by reflection. R8 cannot see
# either, so renaming or removing anything here passes every unit test and then fails the
# moment the camera screen opens. Kept whole, deliberately: being clever here is how pose
# detection breaks on a phone.
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }

# MediaPipe's logging (Flogger) finds its backend by class name.
-keep class com.google.common.flogger.** { *; }

# The telemetry library MediaPipe builds unconditionally (see app/build.gradle.kts). It is
# found through a service registry, so its components must keep their names.
-keep class com.google.android.datatransport.** { *; }

# Classes MediaPipe and its dependencies refer to but never use on Android: annotation
# processors, compile-time annotations, desktop-only code. Without these, R8 stops on
# "missing class" rather than warning.
-dontwarn com.google.mediapipe.**
-dontwarn com.google.protobuf.**
-dontwarn com.google.common.flogger.**
-dontwarn com.google.auto.value.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn javax.annotation.**
-dontwarn javax.lang.model.**
-dontwarn org.checkerframework.**
-dontwarn autovalue.shaded.**

# --- Room --------------------------------------------------------------------------------------
# Room.databaseBuilder finds PhysioDatabase_Impl by name at run time. Room's own rules cover
# this today; this line is here so the database still opens if they ever stop doing so.
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# --- Credential Manager (Google sign-in) -------------------------------------------------------
# From Android's Credential Manager documentation: the Play services provider is loaded by
# reflection, so R8 would otherwise remove it and the Google button would fail with
# "no provider dependencies found".
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }

# --- What needs no rule ------------------------------------------------------------------------
# kotlinx-serialization is only pinned (for Room's migration tests); the app's own code does
# its JSON with Android's org.json, which is part of the platform and never shrunk.
# Enums read back with valueOf() (Side, the backup's enums) are safe: R8 keeps the names that
# name() returns and valueOf() reads.
