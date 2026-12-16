# Keep Room entities, converters, and generated classes
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep class com.clipvault.app.data.local.ClipTypeConverters { *; }
-keepclassmembers enum com.clipvault.app.data.local.** { *; }
-keepclassmembers enum com.clipvault.app.data.preferences.** { *; }
-keepclassmembers class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite { <fields>; }
-dontwarn androidx.room.paging.**
