# Keep rules for the minifiedTest build only (never the release): the classes the instrumented test APK calls that R8
# removed from the minified app, because the app itself never uses them as classes. The test APK leaves out what the app
# ships, so without them the runner crashes in onCreate and the connected run hangs: Instrumented (API 36), run
# 47822412818, NoClassDefFoundError androidx.tracing.Trace in AndroidJUnitRunner.onCreate. Listed by
# tools/minified-test-missing.py (run it after adding a test; it prints any rule still needed). One class per rule.

-keep class androidx.concurrent.futures.CallbackToFutureAdapter { *; }
-keep class androidx.concurrent.futures.CallbackToFutureAdapter$Completer { *; }
-keep class androidx.concurrent.futures.CallbackToFutureAdapter$Resolver { *; }
-keep class androidx.concurrent.futures.DirectExecutor { *; }
-keep class androidx.room.RoomDatabaseKt { *; }
-keep class androidx.tracing.Trace { *; }
-keep class com.google.common.util.concurrent.ListenableFuture { *; }
-keep class com.hazia.medicall.DatabaseKey { *; }
-keep class com.hazia.medicall.KeyVault { *; }
-keep class com.hazia.medicall.SafBackupTarget { *; }
-keep class com.hazia.medicall.SafBackupTarget$Io { *; }
-keep class com.hazia.medicall.SafSyncFolder$Companion { *; }
-keep class com.hazia.medicall.SafSyncFolder$Io { *; }
-keep class com.hazia.medicall.StubDocumentsProvider$Companion { *; }
-keep class com.hazia.medicall.core.lock.LockState$Companion { *; }
-keep class com.hazia.medicall.data.DatabaseOpen { *; }
-keep class com.hazia.medicall.data.EncryptedDatabase_androidKt { *; }
-keep class com.hazia.medicall.data.backup.BackupTarget { *; }
-keep class com.hazia.medicall.data.backup.BackupTarget$Companion { *; }
-keep class com.hazia.medicall.data.backup.RestoreReport { *; }
-keep class com.hazia.medicall.data.device.SealedFile { *; }
-keep class kotlin.LazyKt { *; }
-keep class kotlin.Result$Companion { *; }
-keep class kotlin.ResultKt { *; }
-keep class kotlin.TuplesKt { *; }
-keep class kotlin.coroutines.ContinuationKt { *; }
-keep class kotlin.coroutines.intrinsics.IntrinsicsKt { *; }
-keep class kotlin.coroutines.jvm.internal.Boxing { *; }
-keep class kotlin.coroutines.jvm.internal.DebugProbesKt { *; }
-keep class kotlin.coroutines.jvm.internal.SpillingKt { *; }
-keep class kotlin.io.ByteStreamsKt { *; }
-keep class kotlin.io.CloseableKt { *; }
-keep class kotlin.io.FileTreeWalk { *; }
-keep class kotlin.io.FilesKt { *; }
-keep class kotlin.io.TextStreamsKt { *; }
-keep class kotlin.jvm.internal.DefaultConstructorMarker { *; }
-keep class kotlin.jvm.internal.StringCompanionObject { *; }
-keep class kotlin.text.Regex { *; }
-keep class kotlin.time.Duration$Companion { *; }
-keep class kotlin.time.DurationKt { *; }
-keep class kotlinx.coroutines.BuildersKt { *; }
-keep class kotlinx.coroutines.CancellableContinuation$DefaultImpls { *; }
-keep class kotlinx.coroutines.Deferred { *; }
-keep class kotlinx.coroutines.ExecutorsKt { *; }
-keep class kotlinx.coroutines.Job$DefaultImpls { *; }
-keep class kotlinx.coroutines.MainCoroutineDispatcher { *; }
-keep class kotlinx.coroutines.TimeoutKt { *; }
