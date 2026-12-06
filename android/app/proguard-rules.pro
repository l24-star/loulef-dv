# Keep the yt-dlp / jackson models used through reflection
-keep class com.yausername.youtubedl_android.mapper.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn org.apache.commons.**
