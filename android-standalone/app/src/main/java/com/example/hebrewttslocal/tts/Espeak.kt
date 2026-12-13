package com.example.hebrewttslocal.tts

import android.content.Context
import java.io.File

/**
 * English phonemizer: eSpeak NG compiled into libespeakjni.so (see app/src/main/cpp).
 * Equivalent of `phonemizer.phonemize(text)` used by piper-onnx on the server.
 */
object Espeak {
    @Volatile private var ready = false

    init { System.loadLibrary("espeakjni") }

    private external fun nativeInit(dataPath: String): Int
    private external fun nativePhonemize(text: String): String

    /** Copies the bundled (English only) eSpeak data out of the APK once, then initializes. */
    @Synchronized
    fun init(context: Context) {
        if (ready) return
        val dir = File(context.filesDir, "espeak-ng-data")
        val marker = File(dir, ".copied-v1")
        if (!marker.exists()) {
            dir.deleteRecursively()
            copyAsset(context, "espeak-ng-data", dir)
            marker.writeText("ok")
        }
        val rc = nativeInit(dir.absolutePath)
        check(rc > 0) { "espeak_Initialize failed ($rc)" }
        ready = true
    }

    /**
     * English text -> IPA phonemes. By default stress marks are removed, because the Docker
     * server's phonemizer call does the same (with_stress=False).
     */
    @Synchronized
    fun phonemize(text: String, keepStress: Boolean): String {
        val raw = nativePhonemize(text)
        return if (keepStress) raw else raw.replace("\u02c8", "").replace("\u02cc", "")
    }

    private fun copyAsset(ctx: Context, assetPath: String, dest: File) {
        val children = ctx.assets.list(assetPath)
        if (children.isNullOrEmpty()) {
            dest.parentFile?.mkdirs()
            ctx.assets.open(assetPath).use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
        } else {
            dest.mkdirs()
            for (c in children) copyAsset(ctx, "$assetPath/$c", File(dest, c))
        }
    }
}
