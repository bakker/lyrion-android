# OkHttp and kotlinx.serialization ship their own consumer rules.
# Keep line numbers so crash reports stay readable.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Built-in Tailscale (gomobile): Go calls back into these classes over JNI by name.
-keep class go.** { *; }
-keep class io.github.bakker.lyrion.tailscale.** { *; }
-keep class * implements io.github.bakker.lyrion.tailscale.tsbridge.Logger { *; }
-keep class * implements io.github.bakker.lyrion.tailscale.tsbridge.InterfaceSource { *; }
