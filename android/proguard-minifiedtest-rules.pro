# Keep rules for the minifiedTest build only (never the release): the classes and members the instrumented test APK
# calls that R8 removed from the minified app, or changed, because the app itself never calls them so. The test APK leaves
# out what the app ships, so without them the runner crashes before any test (Instrumented API 36, run 47822412818:
# androidx.tracing.Trace; run 47828022284: Kotlin Lambda's <init>(int)) and the connected run hangs.
#
# Each rule keeps one class and only the members the tests call or override, with allowobfuscation: R8 still renames
# them, and optimises everything else as in the release; AGP maps the test APK onto the new names. Only each kept
# member's shape is fixed (its parameters, static or virtual, open or final, its field type), which the test APK is built
# against: with allowoptimization too, run 47833675860 failed 26 of 40 tests where R8 had swapped create's parameters
# under the tests' coroutine lambdas, made SafBackupTarget.Io.copy final under a test's fake, made a method static and
# changed a field's type. Listed by tools/minified-test-missing.py: run it after adding or changing a test (it prints
# any rule still needed; CI runs it before the emulator starts).

-keep,allowobfuscation class androidx.concurrent.futures.AbstractResolvableFuture { java.lang.Object getUninterruptibly(java.util.concurrent.Future); }
-keep,allowobfuscation class androidx.concurrent.futures.CallbackToFutureAdapter { com.google.common.util.concurrent.ListenableFuture getFuture(androidx.concurrent.futures.CallbackToFutureAdapter$Resolver); }
-keep,allowobfuscation class androidx.concurrent.futures.CallbackToFutureAdapter$Completer { boolean set(java.lang.Object); boolean setException(java.lang.Throwable); }
-keep,allowobfuscation class androidx.concurrent.futures.CallbackToFutureAdapter$Resolver { java.lang.Object attachCompleter(androidx.concurrent.futures.CallbackToFutureAdapter$Completer); }
-keep,allowobfuscation class androidx.concurrent.futures.DirectExecutor { androidx.concurrent.futures.DirectExecutor INSTANCE; }
-keep,allowobfuscation class androidx.concurrent.futures.ResolvableFuture { androidx.concurrent.futures.ResolvableFuture create(); }
-keep,allowobfuscation class androidx.room.PooledConnection { java.lang.Object usePrepared(java.lang.String,kotlin.jvm.functions.Function1,kotlin.coroutines.Continuation); }
-keep,allowobfuscation class androidx.room.RoomDatabaseKt { java.lang.Object useReaderConnection(androidx.room.RoomDatabase,kotlin.jvm.functions.Function2,kotlin.coroutines.Continuation); java.lang.Object useWriterConnection(androidx.room.RoomDatabase,kotlin.jvm.functions.Function2,kotlin.coroutines.Continuation); }
-keep,allowobfuscation class androidx.tracing.Trace { void beginSection(java.lang.String); void endSection(); void forceEnableAppTracing(); }
-keep,allowobfuscation class com.google.common.util.concurrent.ListenableFuture { void addListener(java.lang.Runnable,java.util.concurrent.Executor); }
-keep,allowobfuscation class com.hazia.medicall.AndroidDevice { <init>(android.content.Context,com.hazia.medicall.data.device.SealedFile); com.hazia.medicall.data.device.MedicAllDevice getDevice(); java.lang.Object openAll(kotlin.coroutines.Continuation); java.lang.Object sweepOrphans(kotlin.jvm.functions.Function1,kotlin.coroutines.Continuation); void close(); }
-keep,allowobfuscation class com.hazia.medicall.BiometricGate { boolean hasKey$android(); com.hazia.medicall.BiometricGate INSTANCE; javax.crypto.Cipher cipherForPrompt$android(kotlin.jvm.functions.Function1,kotlin.jvm.functions.Function0); void forget(); }
-keep,allowobfuscation class com.hazia.medicall.DatabaseKey { boolean isNew(); byte[] getBytes(); }
-keep,allowobfuscation class com.hazia.medicall.DeviceAdapter { java.lang.Object join(java.lang.String,java.lang.String,char[],boolean,kotlin.coroutines.Continuation); java.util.List folders(); }
-keep,allowobfuscation class com.hazia.medicall.KeyVault { <init>(android.content.Context,java.io.File,java.io.File); <init>(android.content.Context,java.io.File,java.io.File,int,kotlin.jvm.internal.DefaultConstructorMarker); <init>(android.content.Context,java.io.File,kotlin.jvm.functions.Function0); byte[] load(); char[] loadPassphrase(); com.hazia.medicall.DatabaseKey databaseKey(); com.hazia.medicall.KeyVault$Companion Companion; com.hazia.medicall.data.device.SealedFile sealedFile$android(java.io.File); void store(byte[]); void storePassphrase(char[]); }
-keep,allowobfuscation class com.hazia.medicall.KeyVault$Companion { com.hazia.medicall.KeyVault forFolder(android.content.Context,java.lang.String); javax.crypto.SecretKey existingKey$android(); }
-keep,allowobfuscation class com.hazia.medicall.SafBackupTarget { <init>(android.content.Context,android.net.Uri); <init>(android.content.Context,android.net.Uri,com.hazia.medicall.SafBackupTarget$Io); boolean reachable(); java.io.InputStream openRead(java.lang.String); java.util.List list(); void write(java.lang.String,java.io.File,boolean); }
-keep,allowobfuscation class com.hazia.medicall.SafBackupTarget$Io { <init>(); void copy(java.lang.String,java.io.InputStream,java.io.OutputStream); }
-keep,allowobfuscation class com.hazia.medicall.SafSyncFolder { boolean reachable(); }
-keep,allowobfuscation class com.hazia.medicall.SafSyncFolder$Companion { byte[] seal(byte[]); }
-keep,allowobfuscation class com.hazia.medicall.SafSyncFolder$Io { <init>(); void write(java.lang.String,byte[],java.io.OutputStream); }
-keep,allowobfuscation class com.hazia.medicall.StubDocumentsProvider$Companion { java.io.File base(java.io.File); java.lang.String authority(android.content.Context); void setRenameUnsupported(boolean); void setRevoked(boolean); }
-keep,allowobfuscation class com.hazia.medicall.core.lock.LockState { com.hazia.medicall.core.lock.LockState$Companion Companion; }
-keep,allowobfuscation class com.hazia.medicall.core.lock.LockState$Companion { com.hazia.medicall.core.lock.LockState getUNREADABLE(); }
-keep,allowobfuscation class com.hazia.medicall.data.DatabaseOpen { boolean getRecovered(); java.lang.Object getDatabase(); }
-keep,allowobfuscation class com.hazia.medicall.data.EncryptedDatabase_androidKt { com.hazia.medicall.data.DatabaseOpen openEncryptedDatabase$default(android.content.Context,byte[],java.lang.String,boolean,int,java.lang.Object); com.hazia.medicall.data.DatabaseOpen openEncryptedDatabase(android.content.Context,byte[],java.lang.String,boolean); void ownLogRead(android.content.Context,java.lang.String); }
-keep,allowobfuscation class com.hazia.medicall.data.MedicAllCore { java.lang.Object addFile(java.lang.String,java.lang.String,java.lang.String,byte[],kotlin.coroutines.Continuation); java.lang.Object addProfile$default(com.hazia.medicall.data.MedicAllCore,java.lang.String,java.lang.String,java.lang.String,kotlin.coroutines.Continuation,int,java.lang.Object); java.lang.Object backUp$default(com.hazia.medicall.data.MedicAllCore,com.hazia.medicall.data.backup.BackupTarget,com.hazia.medicall.data.backup.BackupKind,kotlin.coroutines.Continuation,int,java.lang.Object); java.lang.Object profiles(kotlin.coroutines.Continuation); java.lang.Object readFile(java.lang.String,kotlin.coroutines.Continuation); java.lang.Object restoreBackup(com.hazia.medicall.data.backup.BackupTarget,char[],kotlin.coroutines.Continuation); java.lang.Object syncNow(kotlin.coroutines.Continuation); }
-keep,allowobfuscation class com.hazia.medicall.data.Opened$Ready { com.hazia.medicall.data.MedicAllCore getCore(); }
-keep,allowobfuscation class com.hazia.medicall.data.Opened$Refused { com.hazia.medicall.core.crypto.Unlock getReason(); }
-keep,allowobfuscation class com.hazia.medicall.data.ProfileInfo { java.lang.String getName(); }
-keep,allowobfuscation class com.hazia.medicall.data.backup.BackupResult$Written { int getFiles(); }
-keep,allowobfuscation class com.hazia.medicall.data.backup.BackupTarget { com.hazia.medicall.data.backup.BackupTarget$Companion Companion; java.io.InputStream openRead(java.lang.String); void write$default(com.hazia.medicall.data.backup.BackupTarget,java.lang.String,java.io.File,boolean,int,java.lang.Object); }
-keep,allowobfuscation class com.hazia.medicall.data.backup.BackupTarget$Companion { java.lang.String prev(java.lang.String); }
-keep,allowobfuscation class com.hazia.medicall.data.backup.RestoreReport { int getFiles(); int getRows(); }
-keep,allowobfuscation class com.hazia.medicall.data.device.FolderRegistry { <init>(com.hazia.medicall.data.device.SealedFile); com.hazia.medicall.core.lock.LockState lock(); com.hazia.medicall.data.device.JoinedFolder add$default(com.hazia.medicall.data.device.FolderRegistry,java.lang.String,java.lang.String,java.lang.String,int,java.lang.Object); }
-keep,allowobfuscation class com.hazia.medicall.data.device.JoinedFolder { java.lang.String getId(); java.lang.String getLabel(); }
-keep,allowobfuscation class com.hazia.medicall.data.device.MedicAllDevice { java.lang.Object join$default(com.hazia.medicall.data.device.MedicAllDevice,java.lang.String,java.lang.String,char[],boolean,kotlin.coroutines.Continuation,int,java.lang.Object); java.lang.Object join(java.lang.String,java.lang.String,char[],boolean,kotlin.coroutines.Continuation); java.lang.Object leave(java.lang.String,kotlin.coroutines.Continuation); java.lang.Object profiles(kotlin.coroutines.Continuation); java.util.List folders(); }
-keep,allowobfuscation class com.hazia.medicall.data.device.SealedFile { byte[] read(); void write(byte[]); }
-keep,allowobfuscation class com.hazia.medicall.ui.app.FolderView { java.lang.String getLabel(); }
-keep,allowobfuscation class kotlin.LazyKt { kotlin.Lazy lazy(kotlin.jvm.functions.Function0); }
-keep,allowobfuscation class kotlin.Pair { java.lang.Object getSecond(); }
-keep,allowobfuscation class kotlin.Result { boolean isFailure-impl(java.lang.Object); java.lang.Object constructor-impl(java.lang.Object); java.lang.Object unbox-impl(); kotlin.Result$Companion Companion; }
-keep,allowobfuscation class kotlin.Result$Companion
-keep,allowobfuscation class kotlin.ResultKt { java.lang.Object createFailure(java.lang.Throwable); void throwOnFailure(java.lang.Object); }
-keep,allowobfuscation class kotlin.TuplesKt { kotlin.Pair to(java.lang.Object,java.lang.Object); }
-keep,allowobfuscation class kotlin.collections.ArraysKt { boolean contains(java.lang.Object[],java.lang.Object); byte[] plus(byte[],byte); byte[] plus(byte[],byte[]); java.lang.Object single(java.lang.Object[]); java.util.List sorted(java.lang.Comparable[]); java.util.List toList(byte[]); java.util.List toList(java.lang.Object[]); }
-keep,allowobfuscation class kotlin.collections.CollectionsKt { byte[] toByteArray(java.util.Collection); int collectionSizeOrDefault(java.lang.Iterable,int); java.lang.Object firstOrNull(java.util.List); java.lang.Object single(java.lang.Iterable); java.lang.Object single(java.util.List); java.util.List build(java.util.List); java.util.List createListBuilder(); java.util.List emptyList(); java.util.List listOf(java.lang.Object); java.util.List listOf(java.lang.Object[]); java.util.List sorted(java.lang.Iterable); java.util.List windowed$default(java.lang.Iterable,int,int,boolean,int,java.lang.Object); java.util.Set toSet(java.lang.Iterable); }
-keep,allowobfuscation class kotlin.collections.CollectionsKt__MutableCollectionsKt { boolean addAll(java.util.Collection,java.lang.Iterable); }
-keep,allowobfuscation class kotlin.coroutines.ContinuationKt { kotlin.coroutines.Continuation createCoroutine(kotlin.jvm.functions.Function1,kotlin.coroutines.Continuation); }
-keep,allowobfuscation class kotlin.coroutines.intrinsics.IntrinsicsKt { java.lang.Object getCOROUTINE_SUSPENDED(); kotlin.coroutines.Continuation intercepted(kotlin.coroutines.Continuation); }
-keep,allowobfuscation class kotlin.coroutines.jvm.internal.BaseContinuationImpl { kotlin.coroutines.Continuation create(java.lang.Object,kotlin.coroutines.Continuation); }
-keep,allowobfuscation class kotlin.coroutines.jvm.internal.Boxing { java.lang.Integer boxInt(int); }
-keep,allowobfuscation class kotlin.coroutines.jvm.internal.SpillingKt { java.lang.Object nullOutSpilledVariable(java.lang.Object); }
-keep,allowobfuscation class kotlin.coroutines.jvm.internal.SuspendLambda { <init>(int,kotlin.coroutines.Continuation); }
-keep,allowobfuscation class kotlin.io.ByteStreamsKt { byte[] readBytes(java.io.InputStream); }
-keep,allowobfuscation class kotlin.io.CloseableKt { void closeFinally(java.io.Closeable,java.lang.Throwable); }
-keep,allowobfuscation class kotlin.io.FileTreeWalk
-keep,allowobfuscation class kotlin.io.FilesKt { boolean deleteRecursively(java.io.File); byte[] readBytes(java.io.File); java.lang.String readText$default(java.io.File,java.nio.charset.Charset,int,java.lang.Object); kotlin.io.FileTreeWalk walk$default(java.io.File,kotlin.io.FileWalkDirection,int,java.lang.Object); void writeBytes(java.io.File,byte[]); void writeText$default(java.io.File,java.lang.String,java.nio.charset.Charset,int,java.lang.Object); }
-keep,allowobfuscation class kotlin.io.TextStreamsKt { java.lang.String readText(java.io.Reader); }
-keep,allowobfuscation class kotlin.jvm.internal.DefaultConstructorMarker
-keep,allowobfuscation class kotlin.jvm.internal.FunctionReferenceImpl { <init>(int,java.lang.Object,java.lang.Class,java.lang.String,java.lang.String,int); }
-keep,allowobfuscation class kotlin.jvm.internal.Intrinsics { void throwNpe(); }
-keep,allowobfuscation class kotlin.jvm.internal.Lambda { <init>(int); }
-keep,allowobfuscation class kotlin.jvm.internal.Ref$BooleanRef { <init>(); }
-keep,allowobfuscation class kotlin.jvm.internal.Ref$IntRef { <init>(); }
-keep,allowobfuscation class kotlin.jvm.internal.Ref$ObjectRef { <init>(); }
-keep,allowobfuscation class kotlin.jvm.internal.StringCompanionObject { kotlin.jvm.internal.StringCompanionObject INSTANCE; }
-keep,allowobfuscation class kotlin.sequences.SequencesKt { java.util.List toList(kotlin.sequences.Sequence); kotlin.sequences.Sequence filter(kotlin.sequences.Sequence,kotlin.jvm.functions.Function1); kotlin.sequences.Sequence map(kotlin.sequences.Sequence,kotlin.jvm.functions.Function1); }
-keep,allowobfuscation class kotlin.text.Regex { boolean matches(java.lang.CharSequence); }
-keep,allowobfuscation class kotlin.text.StringsKt { boolean contains$default(java.lang.CharSequence,java.lang.CharSequence,boolean,int,java.lang.Object); byte[] encodeToByteArray(java.lang.String); java.lang.String concatToString(char[]); java.lang.String decodeToString$default(byte[],int,int,boolean,int,java.lang.Object); java.lang.String decodeToString(byte[]); java.util.List lines(java.lang.CharSequence); }
-keep,allowobfuscation class kotlin.text.StringsKt__StringsJVMKt { boolean startsWith$default(java.lang.String,java.lang.String,boolean,int,java.lang.Object); java.lang.String replace$default(java.lang.String,java.lang.String,java.lang.String,boolean,int,java.lang.Object); }
-keep,allowobfuscation class kotlin.time.Duration$Companion
-keep,allowobfuscation class kotlin.time.DurationKt { long toDuration(int,kotlin.time.DurationUnit); }
-keep,allowobfuscation class kotlinx.coroutines.BuildersKt { java.lang.Object runBlocking$default(kotlin.coroutines.CoroutineContext,kotlin.jvm.functions.Function2,int,java.lang.Object); java.lang.Object runBlocking(kotlin.coroutines.CoroutineContext,kotlin.jvm.functions.Function2); kotlinx.coroutines.Deferred async(kotlinx.coroutines.CoroutineScope,kotlin.coroutines.CoroutineContext,kotlinx.coroutines.CoroutineStart,kotlin.jvm.functions.Function2); }
-keep,allowobfuscation class kotlinx.coroutines.CancellableContinuation { void invokeOnCancellation(kotlin.jvm.functions.Function1); void resume(java.lang.Object,kotlin.jvm.functions.Function1); }
-keep,allowobfuscation class kotlinx.coroutines.CancellableContinuation$DefaultImpls { boolean cancel$default(kotlinx.coroutines.CancellableContinuation,java.lang.Throwable,int,java.lang.Object); }
-keep,allowobfuscation class kotlinx.coroutines.CancellableContinuationImpl { <init>(kotlin.coroutines.Continuation,int); }
-keep,allowobfuscation class kotlinx.coroutines.Deferred { java.lang.Object await(kotlin.coroutines.Continuation); }
-keep,allowobfuscation class kotlinx.coroutines.Dispatchers { kotlinx.coroutines.CoroutineDispatcher getUnconfined(); kotlinx.coroutines.MainCoroutineDispatcher getMain(); }
-keep,allowobfuscation class kotlinx.coroutines.ExecutorsKt { kotlinx.coroutines.CoroutineDispatcher from(java.util.concurrent.Executor); }
-keep,allowobfuscation class kotlinx.coroutines.Job$DefaultImpls { void cancel$default(kotlinx.coroutines.Job,java.util.concurrent.CancellationException,int,java.lang.Object); }
-keep,allowobfuscation class kotlinx.coroutines.MainCoroutineDispatcher
-keep,allowobfuscation class kotlinx.coroutines.TimeoutKt { java.lang.Object withTimeout-KLykuaI(long,kotlin.jvm.functions.Function2,kotlin.coroutines.Continuation); }

# Kotlin's own rules mark this -assumenosideeffects, so R8 strips it whenever it may optimise: kept as is. It is the
# standard library's, not the app's, so the release loses nothing.
-keep class kotlin.coroutines.jvm.internal.DebugProbesKt { void probeCoroutineSuspended(kotlin.coroutines.Continuation); }

# Members a test overrides that R8 had removed from the app (empty hooks), so the mapping has no name for them: the
# test APK overrides them by their source names, which are kept here as well.
-keep class com.hazia.medicall.SafBackupTarget$Io { void landed(java.lang.String); void moved(java.lang.String,java.lang.String); }
