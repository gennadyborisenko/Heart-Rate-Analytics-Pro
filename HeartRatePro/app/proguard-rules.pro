# Keep Room generated classes
-keep class * extends androidx.room.RoomDatabase
-keepclassmembers class * { @androidx.room.* <methods>; }

# MPAndroidChart
-keep class com.github.mikephil.charting.** { *; }

# Health Connect
-keep class androidx.health.connect.client.records.** { *; }
