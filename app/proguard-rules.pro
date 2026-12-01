# OPTIMA R8 rules.
# Room, WorkManager, DataStore, Compose and Navigation ship their own consumer rules.

# Keep worker classes instantiated reflectively by WorkManager's default factory.
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Keep enum names used for persistence (stored by name in DataStore/Room).
-keepclassmembers enum com.optima.optimizer.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
