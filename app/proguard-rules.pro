# Keep native methods
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep Kotlin data classes for serialization
-keep class com.example.llamadroid.data.** { *; }

# Portable runtime metadata and crash-recovery plans are durable Gson contracts.
-keep class com.example.llamadroid.harness.HarnessTransferMetadata$* { *; }
-keep class com.example.llamadroid.harness.HarnessTransferPublication$* { *; }

# SnakeYAML 2.4 detects absent JavaBeans support and uses field access on Android.
# Runtime transfers use SafeConstructor data maps; desktop bean introspection is optional.
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.FeatureDescriptor
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor

# The Agent remote worker exchanges Gson DTOs through app-private files. Keep
# this graph explicitly: a broad `service.**.*` rule did not retain Kotlin
# generic element signatures under R8, so List<ChatMessage> was restored as a
# List<LinkedTreeMap> in release builds.
-keep class com.example.llamadroid.service.AgentRemoteChatRequest { *; }
-keep class com.example.llamadroid.service.AgentTool { *; }
-keep class com.example.llamadroid.service.LlamaServerSamplingParams { *; }
-keep class com.example.llamadroid.service.LlamaServerRequestOptions { *; }
-keep class com.example.llamadroid.service.LlamaSlotOwnerKey { *; }
-keep class com.example.llamadroid.service.LlamaSlotAffinityMode { *; }
-keep class com.example.llamadroid.service.OllamaService$ChatMessage { *; }
-keep class com.example.llamadroid.service.OllamaService$ChatResponse { *; }
-keep class com.example.llamadroid.service.OllamaService$ChatUsage { *; }
-keep class com.example.llamadroid.service.OllamaService$ToolCall { *; }

# Gson roots audited for R8 (W33, 1.00005). Without these, R8 full mode strips the
# generic Signature of non-kept members and Gson restores List/Map fields as
# LinkedTreeMap (device crash: LinkedTreeMap cannot be cast to DistributedLayerAllocation).
# GsonKeepRulesTest reflects over every Gson root and fails if a class here is missing.
# Distributed launch profile graph (DistributedLlamaLaunchProfile, ResolvedDistributedLaunch).
-keep class com.example.llamadroid.service.DistributedLlamaLaunchProfile { *; }
-keep class com.example.llamadroid.service.ResolvedDistributedLaunch { *; }
-keep class com.example.llamadroid.service.DistributedWorkerLaunchSpec { *; }
-keep class com.example.llamadroid.service.DistributedLayerAllocation { *; }
-keep class com.example.llamadroid.service.DistributedKvPlacement { *; }
-keep class com.example.llamadroid.service.DistributedKvPlacementMode { *; }
-keep class com.example.llamadroid.service.DistributedSpeculativePlacement { *; }
-keep class com.example.llamadroid.service.DistributedPlanWarning { *; }
-keep class com.example.llamadroid.service.DistributedPlanWarningType { *; }
-keep class com.example.llamadroid.service.DistributedDeviceKind { *; }
-keep class com.example.llamadroid.service.DistributedDeviceRef { *; }
-keep class com.example.llamadroid.service.HelperTransfer { *; }
-keep class com.example.llamadroid.service.LlamaConfig { *; }
-keep class com.example.llamadroid.service.LlamaMoeOptions { *; }
-keep class com.example.llamadroid.service.LlamaExtraOptions { *; }
-keep class com.example.llamadroid.service.LlamaLoraSpec { *; }
-keep class com.example.llamadroid.service.LlamaSpeculativeMode { *; }
-keep class com.example.llamadroid.service.LlamaServerLaunchProfile { *; }
# Llama server session/owner stores and the OCR exclusive lease.
-keep class com.example.llamadroid.service.LlamaServerSessionOwner { *; }
-keep class com.example.llamadroid.service.LlamaServerSessionSnapshot { *; }
-keep class com.example.llamadroid.service.LlamaServerSessionStatus { *; }
-keep class com.example.llamadroid.service.LlamaOcrExclusiveLease { *; }
-keep class com.example.llamadroid.service.LlamaOcrCapturedRuntime { *; }
-keep class com.example.llamadroid.service.LlamaOcrCapturedRuntimeKind { *; }
-keep class com.example.llamadroid.service.LlamaOcrLeasePhase { *; }
# LiteRT-LM worker request/response DTOs and backend doctor result.
-keep class com.example.llamadroid.service.LiteRtLmWorkerRequestDto { *; }
-keep class com.example.llamadroid.service.LiteRtLmDoctorRequestDto { *; }
-keep class com.example.llamadroid.service.LiteRtLmChatStatsDto { *; }
-keep class com.example.llamadroid.service.LiteRtConversationMessageDto { *; }
-keep class com.example.llamadroid.service.LiteRtConversationOverrideDto { *; }
-keep class com.example.llamadroid.service.LiteRtToolCallSpecDto { *; }
-keep class com.example.llamadroid.service.LiteRtToolDefinitionDto { *; }
-keep class com.example.llamadroid.service.LiteRtOllamaToolCallDto { *; }
-keep class com.example.llamadroid.service.LiteRtBackendDoctorResult { *; }
# Agent remote stream snapshot and locked-screen perf report.
-keep class com.example.llamadroid.service.AgentRemoteStreamSnapshot { *; }
-keep class com.example.llamadroid.service.perf.LockedScreenReport { *; }
# Chat/notes export payloads (import/export JSON files).
-keep class com.example.llamadroid.ui.ai.llama.LlamaChatExportPayload { *; }
-keep class com.example.llamadroid.ui.ai.llama.LlamaChatSerializedMessage { *; }
-keep class com.example.llamadroid.ui.ai.llama.NoteExportPayload { *; }
-keep class com.example.llamadroid.ui.ai.llama.NotesExportPayload { *; }

# Keep Room entities
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }

# Keep JSch for SSH
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jzlib.**
-dontwarn org.ietf.jgss.**
-dontwarn com.jcraft.jsch.jgss.**
-dontwarn com.jcraft.jsch.jcraft.Compression

# MINA SSHD's Android recovery SFTP path passes a bundled BC provider instance. BC registers its
# services by class name, so retain the provider mapping and implementation names for R8. The
# instance is the default SSHD provider for every JCA factory after the Android `BC` registrar is
# disabled; retaining the complete provider mapping avoids a later RSA/signature/HMAC lookup
# falling back to a class name that R8 renamed.
-keep class org.bouncycastle.jce.provider.BouncyCastleProvider { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jcajce.provider.asymmetric.EC { *; }
-keep class org.bouncycastle.jcajce.provider.asymmetric.EC$Mappings { *; }
-keep class org.bouncycastle.jcajce.provider.asymmetric.ec.** { *; }
-keep class org.bouncycastle.jcajce.provider.util.** { *; }
-keep class org.bouncycastle.jcajce.provider.config.** { *; }
-keep class org.bouncycastle.asn1.sec.** { *; }
-keep class org.bouncycastle.asn1.x9.** { *; }
-dontwarn com.gemalto.jp2.**

# Keep OkHttp
-dontwarn okhttp3.**
-keep class okhttp3.** { *; }

# Keep enums for TypeConverters
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep Compose classes
-keep class androidx.compose.** { *; }

# Keep model classes that might be serialized
-keep class com.example.llamadroid.**.model.** { *; }

# Preserve line numbers for crash reports
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Gson - preserve Signature and annotations for reflection
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses

# Keep Gson-serialized classes with their generic signatures
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Queue snapshots survive app upgrades. Keep the JSON field and enum names of
# the frozen image/video request graph stable across R8 builds.
-keep class com.example.llamadroid.service.SDConfig { *; }
-keep class com.example.llamadroid.service.SDUpscaleConfig { *; }
-keep class com.example.llamadroid.service.VideoGenerationConfig { *; }
-keep class com.example.llamadroid.service.SdIpAdapterConfig { *; }
-keep class com.example.llamadroid.service.SdADetailerConfig { *; }
-keep class com.example.llamadroid.service.SdDistributedRuntimeConfig { *; }
-keep class com.example.llamadroid.service.SdDistributedPlacementMode { *; }
-keep class com.example.llamadroid.service.SdDistributedSplitMode { *; }
-keep class com.example.llamadroid.service.SamplingMethod { *; }
-keep class com.example.llamadroid.service.SdScheduler { *; }
-keep class com.example.llamadroid.service.SdCacheMode { *; }
-keep class com.example.llamadroid.service.SdCacheScmPolicy { *; }
-keep class com.example.llamadroid.service.SDMode { *; }
-keep class com.example.llamadroid.service.VideoGenerationMode { *; }
-keep class com.example.llamadroid.sd.SdVideo* { *; }
-keep class com.example.llamadroid.sd.SdLoraSpec { *; }
-keep class com.example.llamadroid.sd.SdLoraApplyMode { *; }
-keep class com.example.llamadroid.sd.SdMainLayout { *; }

# Explicitly keep HuggingFace API DTOs (Gson needs these for generic List<T>)
-keep class com.example.llamadroid.data.api.HfModelDto { *; }
-keep class com.example.llamadroid.data.api.HfRepoInfoDto { *; }
-keep class com.example.llamadroid.data.api.HfSiblingDto { *; }
-keep class com.example.llamadroid.data.api.HfTreeItemDto { *; }

# Keep all API data classes
-keep class com.example.llamadroid.data.api.** { *; }

# Keep ONNX Runtime Java bindings
-keep class ai.onnxruntime.** { *; }

# Keep PDFBox Android extraction internals used by document imports.
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
-dontwarn com.tom_roush.**

# LiteRT-LM is loaded through a reflection bridge because the current app Kotlin
# toolchain cannot compile directly against its newer metadata yet.
-keep class com.google.ai.edge.litertlm.** { *; }
-dontwarn com.google.ai.edge.litertlm.**

# Parquet/Hadoop local dataset imports reference optional desktop/server JVM APIs.
-dontwarn com.fasterxml.jackson.core.JsonFactory
-dontwarn com.fasterxml.jackson.databind.ObjectMapper
-dontwarn java.lang.management.ManagementFactory
-dontwarn java.lang.management.ThreadMXBean
-dontwarn javax.management.DynamicMBean
-dontwarn javax.management.InstanceAlreadyExistsException
-dontwarn javax.management.MBeanServer
-dontwarn javax.management.MBeanException
-dontwarn javax.management.ObjectInstance
-dontwarn javax.management.ObjectName
-dontwarn javax.management.ReflectionException
-dontwarn javax.naming.NamingException
-dontwarn javax.naming.directory.DirContext
-dontwarn javax.naming.directory.InitialDirContext
-dontwarn javax.security.auth.callback.NameCallback
-dontwarn javax.security.auth.kerberos.KerberosPrincipal
-dontwarn javax.security.auth.kerberos.KerberosTicket
-dontwarn javax.security.auth.kerberos.KeyTab
-dontwarn javax.security.auth.login.AppConfigurationEntry$LoginModuleControlFlag
-dontwarn javax.security.auth.login.AppConfigurationEntry
-dontwarn javax.security.auth.login.Configuration$Parameters
-dontwarn javax.security.auth.login.Configuration
-dontwarn javax.security.auth.login.LoginContext
# Android exposes LoginException but not these two JDK-only exceptions. MINA SSHD reaches them
# only while parsing encrypted PEM/private-key material; this app generates an unencrypted,
# app-private host key and uses password authentication, so that optional branch is unsupported.
-dontwarn javax.security.auth.login.CredentialException
-dontwarn javax.security.auth.login.FailedLoginException
-dontwarn javax.security.auth.spi.LoginModule
-dontwarn javax.security.sasl.RealmCallback
-dontwarn javax.security.sasl.RealmChoiceCallback
-dontwarn javax.security.sasl.Sasl
-dontwarn javax.security.sasl.SaslClient
-dontwarn javax.security.sasl.SaslClientFactory
-dontwarn javax.security.sasl.SaslException
-dontwarn javax.security.sasl.SaslServer
-dontwarn javax.security.sasl.SaslServerFactory
-dontwarn javax.xml.stream.Location
-dontwarn javax.xml.stream.XMLEventFactory
-dontwarn javax.xml.stream.XMLEventReader
-dontwarn javax.xml.stream.XMLInputFactory
-dontwarn javax.xml.stream.XMLOutputFactory
-dontwarn javax.xml.stream.XMLReporter
-dontwarn javax.xml.stream.XMLResolver
-dontwarn javax.xml.stream.XMLStreamConstants
-dontwarn javax.xml.stream.XMLStreamException
-dontwarn javax.xml.stream.XMLStreamReader
-dontwarn javax.xml.stream.XMLStreamWriter
-dontwarn javax.xml.stream.events.DTD
-dontwarn javax.xml.stream.events.EntityDeclaration
-dontwarn javax.xml.stream.events.NotationDeclaration
-dontwarn javax.xml.stream.events.XMLEvent
-dontwarn javax.xml.stream.util.XMLEventAllocator
-dontwarn lombok.Generated
-dontwarn net.jpountz.lz4.LZ4Factory
-dontwarn net.jpountz.lz4.LZ4SafeDecompressor
-dontwarn org.apache.hadoop.shaded.com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn org.apache.hadoop.shaded.com.google.errorprone.annotations.CheckReturnValue
-dontwarn org.apache.hadoop.shaded.com.google.errorprone.annotations.Immutable
-dontwarn org.apache.hadoop.shaded.com.google.protobuf.GeneratedMessage$ExtendableMessageOrBuilder
-dontwarn org.apache.hadoop.shaded.com.sun.jersey.server.spi.component.ResourceComponentProviderFactory
-dontwarn org.apache.hadoop.shaded.com.sun.jersey.server.spi.component.ResourceComponentProviderFactoryClass
-dontwarn org.apache.hadoop.shaded.com.sun.jna.Library
-dontwarn org.apache.hadoop.shaded.com.sun.jna.Memory
-dontwarn org.apache.hadoop.shaded.com.sun.jna.Native
-dontwarn org.apache.hadoop.shaded.com.sun.jna.Pointer
-dontwarn org.apache.hadoop.shaded.com.sun.jna.Structure$ByReference
-dontwarn org.apache.hadoop.shaded.com.sun.jna.Structure$FieldOrder
-dontwarn org.apache.hadoop.shaded.com.sun.jna.Structure
-dontwarn org.apache.hadoop.shaded.com.sun.jna.WString
-dontwarn org.apache.hadoop.shaded.com.sun.jna.platform.win32.Win32Exception
-dontwarn org.apache.hadoop.shaded.com.sun.jna.ptr.IntByReference
-dontwarn org.apache.hadoop.shaded.com.sun.jna.win32.StdCallLibrary
-dontwarn org.apache.hadoop.shaded.com.sun.jna.win32.W32APIOptions
-dontwarn org.apache.hadoop.shaded.com.sun.msv.reader.GrammarReaderController
-dontwarn org.apache.hadoop.shaded.com.sun.msv.reader.util.IgnoreController
-dontwarn org.apache.hadoop.shaded.org.apache.curator.shaded.com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn org.apache.hadoop.shaded.org.apache.curator.shaded.com.google.errorprone.annotations.CheckReturnValue
-dontwarn org.apache.hadoop.shaded.org.apache.curator.shaded.com.google.errorprone.annotations.Immutable
-dontwarn org.apache.hadoop.shaded.org.fusesource.jansi.Ansi
-dontwarn org.slf4j.impl.StaticLoggerBinder
-dontwarn sun.net.spi.nameservice.NameServiceDescriptor

# ========== RETROFIT - CRITICAL RULES FOR GENERIC TYPES ==========
# Keep Retrofit service interfaces with their method signatures
-keep,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

# Keep all Retrofit service interfaces in the api package
-keep interface com.example.llamadroid.data.api.HuggingFaceService { *; }

# Keep method signature information for all Retrofit interfaces
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.GET <methods>;
    @retrofit2.http.POST <methods>;
    @retrofit2.http.PUT <methods>;
    @retrofit2.http.DELETE <methods>;
    @retrofit2.http.Path <methods>;
    @retrofit2.http.Query <methods>;
}

# Keep kotlinx.serialization classes
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable *;
}

# Keep the generated serializers
-keep class **$$serializer { *; }
-keepclassmembers class * {
    *** Companion;
}

# Stable Audio 3 is entered through JNI from the isolated worker process.
-keep class com.example.llamadroid.audio.music.StableAudio3Native { *; }
-keep class com.example.llamadroid.audio.music.StableAudio3Native$ProgressSink { *; }
-keep class com.example.llamadroid.audio.music.StableAudio3WorkerService { *; }
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}

# Retrofit 2.9 predates these R8 full-mode rules. Suspend response reflection
# needs generic signatures on both Continuation and Response (upstream retrofit2.pro).
-keep,allowoptimization,allowshrinking,allowobfuscation class kotlin.coroutines.Continuation
-keep,allowoptimization,allowshrinking,allowobfuscation class retrofit2.Response

# Termux terminal-emulator enters this class from the locally built libtermux.so PTY helper.
# The Java native method names must remain stable in minified release builds.
-keep class com.termux.terminal.JNI { *; }

# The native DSH terminal view installs a parser-only TerminalSession by field name; retain
# only the two members used by that adapter, without keeping the whole Termux dependency.
-keepclassmembers,allowoptimization class com.termux.terminal.TerminalSession {
    com.termux.terminal.TerminalEmulator mEmulator;
    int mTerminalFileDescriptor;
}
