package com.example.hebrewttslocal.tts

import android.os.Build
import java.io.File

/** Called from native code with 24 kHz audio; return false to stop. */
fun interface Lfm3Sink { fun onAudio(pcm: FloatArray): Boolean }

internal object Lfm3Native {
    init { System.loadLibrary("lfmjni") }
    external fun load(model: ByteArray, mmproj: ByteArray, threads: Int): Long
    external fun speak(handle: Long, prompt: ByteArray, maxFrames: Int, sink: Lfm3Sink)
    external fun free(handle: Long)
}

class Lfm3(model: File, mmproj: File) : AutoCloseable {
    private var handle: Long

    init {
        check(supported) { "This phone's processor is too old for LFM3" }
        val threads = fastCores((0 until Runtime.getRuntime().availableProcessors()).mapNotNull {
            runCatching { File("/sys/devices/system/cpu/cpu$it/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull()
        })
        handle = Lfm3Native.load(model.path.toByteArray(), mmproj.path.toByteArray(), threads)
    }

    fun speak(text: String, lang: String, voice: String, sink: Lfm3Sink) =
        Lfm3Native.speak(handle, Lfm3Text.prompt(text, lang, voice).toByteArray(), Lfm3Text.maxFrames(text), sink)

    override fun close() {
        if (handle != 0L) Lfm3Native.free(handle)
        handle = 0
    }

    companion object {
        /** The native library uses dot-product instructions and would crash without them. */
        val supported: Boolean by lazy {
            when (Build.SUPPORTED_ABIS.firstOrNull()) {
                "x86_64" -> true
                "arm64-v8a" -> runCatching {
                    val f = File("/proc/cpuinfo").readText()
                    "asimddp" in f && "asimdhp" in f
                }.getOrDefault(false)
                else -> false
            }
        }
    }
}
