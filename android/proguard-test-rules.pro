# R8 rules for the instrumented test APK, which R8 processes against the minifiedTest build.
#
# androidx.test refers to Error Prone's annotations, which are compile-only and not in the APK: R8 stops on them as
# missing classes (minifyMinifiedTestAndroidTestWithR8, 2026-12-07). They carry no code, so there is nothing to keep.
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.MustBeClosed
