# kotlinx.serialization, OkHttp, Media3, WorkManager and Compose ship their own R8 rules.
# Shrink, but don't rename: stack traces stay readable and nothing breaks because a name changed.
-dontobfuscate
