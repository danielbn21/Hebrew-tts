package com.example.hebrewttslocal.tts

import java.util.ArrayDeque
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Makes the audio for a list of jobs ahead of time, so playback never waits for synthesis.
 *
 * Why this exists: Android's TTS playback queue blocks [android.speech.tts.SynthesisCallback.audioAvailable]
 * while more than ~500 ms of audio is waiting to play. When synthesis and that call share one thread,
 * the next chunk is only started when the current one is almost finished, so every chunk boundary
 * costs a full synthesis time of silence. Here the work happens on its own threads and the caller
 * ([take]) only moves finished audio.
 *
 * Two stages run side by side, each on its own thread:
 *   1. [prepare]  text -> phonemes   (Hebrew: the Phonikud model; English: eSpeak)
 *   2. [render]   phonemes -> PCM    (the Piper voice, trimming, pauses, speed/pitch)
 * so chunk N+1 is being analysed while chunk N is being turned into audio.
 *
 * The finished audio is kept in a queue of at most [maxAheadSeconds], so a long text does not make
 * the phone synthesize pages that may never be heard.
 *
 * Pure JVM: no Android classes, so it can be tested on a desktop.
 */
class SpeechPipeline<J, M : Any>(
    private val jobs: List<J>,
    private val prepare: (J) -> M,
    private val render: (M) -> ByteArray,
    bytesPerSecond: Int,
    maxAheadSeconds: Int = 45,
    /**
     * Audio the caller still has queued elsewhere while it waits in [take] (Android keeps up to ~500 ms).
     * A wait shorter than this is not audible, so [stallMs] only counts the part beyond it.
     */
    private val cushionMs: Long = 0,
) {
    private class Ready(val value: Any)
    private object Finished
    private class Failed(val error: Throwable)

    /** Prepared jobs waiting for the voice. Small on purpose: stage 1 is only kept a little ahead. */
    private val mid = ArrayBlockingQueue<Any>(2)

    private val lock = ReentrantLock()
    private val notEmpty = lock.newCondition()
    private val notFull = lock.newCondition()
    private val out = ArrayDeque<Any>()               // ByteArray, Finished or Failed; guarded by [lock]
    private var queuedBytes = 0L                      // guarded by [lock]
    private var ended = false                         // the end (or a failure) was handed out; guarded by [lock]
    private val maxAheadBytes = maxAheadSeconds.toLong() * bytesPerSecond

    @Volatile private var cancelled = false
    @Volatile private var renderEnded = false         // stage 2 is gone (finished or failed): stage 1 may stop
    private var prepareThread: Thread? = null
    private var renderThread: Thread? = null
    private var startedNs = 0L
    private var gotFirst = false

    /** Milliseconds from [start] until the first audio was handed out; -1 until then. */
    @Volatile var firstAudioMs = -1L; private set

    /** Silence the listener heard: time [take] waited for audio after the first one, beyond [cushionMs]. */
    @Volatile var stallMs = 0L; private set

    fun start() {
        if (cancelled) return
        startedNs = System.nanoTime()
        prepareThread = Thread(::runPrepare, "tts-prepare").apply { isDaemon = true; start() }
        renderThread = Thread(::runRender, "tts-render").apply { isDaemon = true; start() }
    }

    /**
     * Next piece of finished audio. Blocks until there is one. Returns null when everything has been
     * delivered, or after [cancel]. Throws the original exception when a stage failed (audio made
     * before the failure is still delivered first, in order).
     */
    fun take(): ByteArray? {
        val item: Any
        var waitedNs = 0L
        lock.withLock {
            if (ended) return null
            if (out.isEmpty() && !cancelled) {
                val t0 = System.nanoTime()
                while (out.isEmpty() && !cancelled) notEmpty.await()
                waitedNs = System.nanoTime() - t0
            }
            if (cancelled || out.isEmpty()) return null
            item = out.removeFirst()
            if (item !is ByteArray) ended = true
            if (item is ByteArray) {
                queuedBytes -= item.size
                notFull.signalAll()
            }
        }
        return when (item) {
            is ByteArray -> {
                if (!gotFirst) {
                    gotFirst = true
                    firstAudioMs = (System.nanoTime() - startedNs) / 1_000_000
                } else {
                    stallMs += maxOf(0L, waitedNs / 1_000_000 - cushionMs)
                }
                item
            }
            is Failed -> throw item.error
            else -> null
        }
    }

    /** Stops the work (a stage that is inside a model call finishes that call first) and wakes [take]. */
    fun cancel() {
        cancelled = true
        prepareThread?.interrupt()
        renderThread?.interrupt()
        lock.withLock { notEmpty.signalAll(); notFull.signalAll() }
    }

    // ------------------------------------------------------------------ stage 1

    private fun runPrepare() {
        try {
            for (job in jobs) {
                if (cancelled || renderEnded) return
                if (!put(Ready(prepare(job)))) return
            }
            put(Finished)
        } catch (e: InterruptedException) {
            // cancelled
        } catch (t: Throwable) {
            try { put(Failed(t)) } catch (_: InterruptedException) { }
        }
    }

    // ------------------------------------------------------------------ stage 2

    @Suppress("UNCHECKED_CAST")
    private fun runRender() {
        try {
            while (true) {
                val x = mid.poll(POLL_MS, TimeUnit.MILLISECONDS)
                if (x == null) { if (cancelled) return else continue }
                when (x) {
                    is Ready -> {
                        awaitRoom()
                        if (cancelled) return
                        val pcm = render(x.value as M)
                        if (pcm.isNotEmpty()) deliver(pcm)
                    }
                    else -> { deliver(x); return }          // Finished or Failed
                }
            }
        } catch (e: InterruptedException) {
            // cancelled
        } catch (t: Throwable) {
            deliver(Failed(t))
        } finally {
            renderEnded = true
        }
    }

    /** Puts [x] in the hand-over queue; false if cancelled or stage 2 is gone. Polls so neither can be missed. */
    private fun put(x: Any): Boolean {
        while (!cancelled && !renderEnded) if (mid.offer(x, POLL_MS, TimeUnit.MILLISECONDS)) return true
        return false
    }

    /** Holds stage 2 back while enough audio is already waiting to be played. */
    private fun awaitRoom() {
        lock.withLock { while (queuedBytes >= maxAheadBytes && !cancelled) notFull.await() }
    }

    private fun deliver(x: Any) {
        lock.withLock {
            out.addLast(x)
            if (x is ByteArray) queuedBytes += x.size
            notEmpty.signalAll()
        }
    }

    private companion object {
        const val POLL_MS = 100L
    }
}
