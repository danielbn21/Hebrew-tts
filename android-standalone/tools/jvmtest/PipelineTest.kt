import com.example.hebrewttslocal.core.Chunker
import com.example.hebrewttslocal.tts.SpeechPipeline
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess

private var failures = 0
private fun check(ok: Boolean, what: String) {
    println((if (ok) "  ok    " else "  FAIL  ") + what)
    if (!ok) failures++
}

private fun now() = System.nanoTime() / 1_000_000

/**
 * Stands in for Android's playback queue: audio plays in real time, and audioAvailable() BLOCKS while
 * more than 500 ms of audio is waiting (SynthesisPlaybackQueueItem.MAX_UNCONSUMED_AUDIO_MS).
 */
private class FakePlayer {
    private var started = false
    private var playEnd = 0L
    var gapMs = 0L; private set
    fun push(durationMs: Long) {
        val t = now()
        if (!started) { started = true; playEnd = t }
        else if (t > playEnd) { gapMs += t - playEnd; playEnd = t }     // nothing was playing: a gap
        playEnd += durationMs
        val unconsumed = playEnd - now()
        if (unconsumed > 500) Thread.sleep(unconsumed - 500)             // the blocking audioAvailable()
    }
}

// ---------------------------------------------------------------------------------------------- planner

private fun testPlanner() {
    println("Chunk planner")
    val he = "שלום לכולם, היום נדבר על נושא חשוב מאוד שמשפיע על כולנו בחיי היום יום, ואנחנו נרחיב עליו בהמשך בפירוט רב, תוך מתן דוגמאות מהחיים עצמם. " +
        "זה משפט שני קצר. וזה משפט שלישי שהוא קצת יותר ארוך מהקודם ומכיל עוד כמה מילים. " +
        "הנה עוד משפט, כדי להגיע לאורך מכובד של טקסט שלם! האם הכול ברור עד כאן? כן, בהחלט ברור."
    val en = "Hello everyone. This is the first paragraph, and it has a few sentences. Here is another one!\n\n" +
        "Second paragraph starts here. It also has several sentences, so that the planner has to pack them " +
        "into chunks of growing size and still keep everything in order.\n\nThird and last paragraph."

    for ((name, text) in listOf("hebrew" to he, "english" to en)) {
        val jobs = Chunker.plan(text)
        val norm = { s: String -> s.replace(Regex("\\s+"), " ").trim() }
        check(norm(jobs.joinToString(" ") { it.text }) == norm(text), "$name: nothing lost or reordered")
        check(jobs.all { it.text.isNotBlank() && it.text.length <= 300 }, "$name: every chunk non-empty and <= 300 chars")
        println("        sizes: ${jobs.map { it.text.length }}")
    }

    val jobs = Chunker.plan(en)
    check(jobs.first().text.length <= 105 && jobs.first().text.length >= 35, "first chunk is small but not tiny (${jobs.first().text.length} chars) so speech starts early")
    check(jobs.count { it.paragraphEnd } == 2, "3 paragraphs -> exactly 2 paragraph-end flags")
    check(!jobs.last().paragraphEnd, "no paragraph pause after the last paragraph")

    val longHe = Chunker.plan(he)
    check(longHe.first().text.length < he.length / 2, "long first Hebrew sentence is cut at a clause for a quick start")
    check(longHe.first().text.endsWith(","), "...and the cut is at a comma")

    val blob = "word ".repeat(400).trim()
    val bj = Chunker.plan(blob)
    check(bj.all { it.text.length <= 300 } && bj.joinToString(" ") { it.text } == blob, "1,999-char text with no punctuation is split safely")

    check(Chunker.plan("   \n\n  ").isEmpty(), "blank text -> no jobs")
    check(Chunker.plan("Hi.").size == 1, "one short sentence -> one job")
}

// ---------------------------------------------------------------------------------------------- pipeline

private class Case(val prepMs: Long, val renderMs: Long, val durMs: Long, val n: Int)

/** The OLD service: synthesize and hand over on the same thread. */
private fun runSerial(c: Case): Pair<Long, Long> {
    val player = FakePlayer()
    val t0 = now()
    var first = -1L
    repeat(c.n) {
        Thread.sleep(c.prepMs + c.renderMs)
        if (first < 0) first = now() - t0
        player.push(c.durMs)
    }
    return first to player.gapMs
}

/** The NEW service: stages on their own threads, the caller only moves finished audio. */
private fun runPipelined(c: Case): Triple<Long, Long, Long> {
    val player = FakePlayer()
    val p = SpeechPipeline<Int, Int>(
        jobs = (0 until c.n).toList(),
        prepare = { Thread.sleep(c.prepMs); it },
        render = { Thread.sleep(c.renderMs); ByteArray(c.durMs.toInt()) },
        bytesPerSecond = 1000,
        cushionMs = 500,
    )
    p.start()
    var first = -1L
    val t0 = now()
    while (true) {
        val a = p.take() ?: break
        if (first < 0) first = now() - t0
        player.push(a.size.toLong())
    }
    return Triple(first, player.gapMs, p.stallMs)
}

private fun testSimulation() {
    println("Gap simulation (8 chunks of 1.0 s audio; Android blocks the caller above 500 ms queued)")
    val cases = listOf(
        "synthesis 0.7 s per chunk (faster than real time)" to Case(prepMs = 250, renderMs = 450, durMs = 1000, n = 8),
        "synthesis 1.1 s per chunk, two stages 0.6 + 0.5" to Case(prepMs = 600, renderMs = 500, durMs = 1000, n = 8),
    )
    for ((label, c) in cases) {
        val (f1, gap1) = runSerial(c)
        val (f2, gap2, stall) = runPipelined(c)
        println("  $label")
        println("        old: first audio after $f1 ms, total silence between chunks $gap1 ms")
        println("        new: first audio after $f2 ms, total silence between chunks $gap2 ms (pipeline reports $stall ms)")
        check(gap1 > 500, "old behaviour really leaves gaps here")
        check(gap2 < 150 && stall < 150, "new behaviour has no audible gaps")
    }
}

private fun testPipelineBehaviour() {
    println("Pipeline behaviour")

    // order + completeness, with a fast consumer
    val p = SpeechPipeline<Int, Int>((0 until 20).toList(), { it * 2 }, { ByteArray(10) { _ -> it.toByte() } }, 1000)
    p.start()
    val seen = ArrayList<Int>()
    while (true) { val a = p.take() ?: break; seen.add(a[0].toInt()) }
    check(seen == (0 until 20).map { it * 2 }, "all 20 chunks arrive, in order")
    check(p.take() == null, "take() keeps returning null after the end")

    // a stage-1 failure: audio made before it is still delivered, then the error surfaces
    val f = SpeechPipeline<Int, Int>((0 until 6).toList(), { if (it == 3) error("boom") else it }, { ByteArray(5) { _ -> it.toByte() } }, 1000)
    f.start()
    var got = 0
    var err: Throwable? = null
    try { while (f.take() != null) got++ } catch (t: Throwable) { err = t }
    check(got == 3 && err?.message == "boom", "failure in chunk 3: chunks 0-2 delivered ($got), then the error is thrown")

    // a stage-2 failure
    val f2 = SpeechPipeline<Int, Int>((0 until 6).toList(), { it }, { if (it == 1) error("render") else ByteArray(5) }, 1000)
    f2.start()
    var got2 = 0
    var err2: Throwable? = null
    try { while (f2.take() != null) got2++ } catch (t: Throwable) { err2 = t }
    check(got2 == 1 && err2?.message == "render", "failure while rendering chunk 1 is reported too")

    // cancel wakes a consumer that is waiting
    val c = SpeechPipeline<Int, Int>(listOf(1), { Thread.sleep(5000); it }, { ByteArray(1) }, 1000)
    c.start()
    Thread { Thread.sleep(200); c.cancel() }.start()
    val t0 = now()
    val r = c.take()
    check(r == null && now() - t0 < 1500, "cancel() releases a blocked take() promptly (${now() - t0} ms)")

    // cancel() before start() (Android's onStop can arrive at that moment) must not leave threads behind
    val e = SpeechPipeline<Int, Int>((0 until 5).toList(), { it }, { ByteArray(10) }, 1000)
    e.cancel(); e.start()
    Thread.sleep(400)
    val leaked = Thread.getAllStackTraces().keys.count { it.isAlive && (it.name == "tts-prepare" || it.name == "tts-render") }
    check(leaked == 0 && e.take() == null, "cancel before start: no leaked threads ($leaked), take() returns null")

    // cancel while stages are blocked (nobody consuming) ends both threads
    val h = SpeechPipeline<Int, Int>((0 until 50).toList(), { it }, { ByteArray(1000) }, 1000, maxAheadSeconds = 2)
    h.start(); Thread.sleep(300); h.cancel(); Thread.sleep(400)
    val leaked2 = Thread.getAllStackTraces().keys.count { it.isAlive && (it.name == "tts-prepare" || it.name == "tts-render") }
    check(leaked2 == 0, "cancel while blocked: both stage threads end ($leaked2 left)")

    // look-ahead is bounded
    val made = AtomicInteger()
    val b = SpeechPipeline<Int, Int>((0 until 100).toList(), { it }, { made.incrementAndGet(); ByteArray(1000) }, 1000, maxAheadSeconds = 3)
    b.start()
    Thread.sleep(600)
    check(made.get() in 3..5, "with nobody consuming, only ~3 s of audio is made ahead (made ${made.get()} of 100)")
    b.cancel()
}

fun main() {
    testPlanner()
    testPipelineBehaviour()
    testSimulation()
    println(if (failures == 0) "\nALL OK" else "\n$failures FAILED")
    exitProcess(if (failures == 0) 0 else 1)
}
