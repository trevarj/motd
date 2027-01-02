# The signed-bundle verifier reads this exact constant from DEX, even if all callers inline it.
-keep class io.github.trevarj.motd.BuildConfig {
    public static final java.lang.String MOTD_SOURCE_COMMIT;
}

# NavGraph compares these qualified names with the serializer's route strings.
-keep,allowshrinking,allowoptimization class io.github.trevarj.motd.ui.nav.ChatListRoute
-keep,allowshrinking,allowoptimization class io.github.trevarj.motd.ui.nav.ChatRoute
-keep,allowshrinking,allowoptimization class io.github.trevarj.motd.ui.nav.DickordPortalRoute

# AGP's optimized defaults cover native declarations; libbox supplies its own binding rules.
# whisper_jni.cpp and nemotron_jni.cpp use FindClass + ThrowNew, including cancellation.
-keepclasseswithmembers class io.github.trevarj.motd.ai.whisper.Whisper*Exception {
    public <init>(java.lang.String);
}

# FindClass + GetMethodID in whisper_jni.cpp and text_jni.cpp.
-keep class io.github.trevarj.motd.ai.whisper.WhisperModelInfo {
    <init>(java.lang.String,boolean,int,int,int,int,java.lang.String,int,int,int);
}
-keep class io.github.trevarj.motd.ai.text.TextException {
    <init>(int);
}
-keep class io.github.trevarj.motd.ai.text.TextModelInfo {
    <init>(java.lang.String,java.lang.String,int,java.lang.String,int);
}
-keep class io.github.trevarj.motd.ai.text.NativeTextResult {
    <init>(byte[],int);
}
