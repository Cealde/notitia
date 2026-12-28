# Room database & entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepclassmembers class * {
    @androidx.room.ColumnInfo <fields>;
}
-dontwarn androidx.room.paging.**

# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.notitia.app.**$$serializer { *; }
-keepclassmembers class com.notitia.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.notitia.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Android components & WorkManager workers
-keep public class com.notitia.app.service.WhatsAppListenerService
-keep public class com.notitia.app.service.LiveClassProgressService
-keep public class com.notitia.app.domain.reminder.BootCompletedReceiver
-keep public class com.notitia.app.domain.reminder.ClassRingerReceiver
-keep public class com.notitia.app.domain.reminder.DeadlineReminderWorker
-keep public class com.notitia.app.domain.update.AppUpdateWorker

# Keep Notification.ProgressStyle / reflection calls for Samsung Now Bar & Live Alerts
-keepclassmembers class android.app.Notification$ProgressStyle { *; }
-keepclassmembers class android.app.Notification$Builder {
    public android.app.Notification$Builder setRequestPromotedOngoing(boolean);
}
-keepclassmembers class android.app.NotificationManager {
    public boolean canPostPromotedNotifications();
}
-keep public class com.notitia.app.NotitiaApplication
-keep public class com.notitia.app.MainActivity

# Keep WhatsApp notification listener, MessagingStyle parsing, Room enums, and ML classifier safe under R8
-keep class com.notitia.app.service.** { *; }
-keep class com.notitia.app.domain.classifier.** { *; }
-keep enum com.notitia.app.data.local.** { *; }
-keep class androidx.core.app.NotificationCompat$MessagingStyle** { *; }
-keep class androidx.core.app.Person** { *; }
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepattributes SourceFile,LineNumberTable
