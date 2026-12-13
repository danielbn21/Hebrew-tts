import com.example.hebrewttslocal.core.*
import java.io.File

/** Reads test cases (one per line, tab separated: input) and prints Kotlin phonemize() output. */
fun main(args: Array<String>) {
    val lines = File(args[0]).readLines(Charsets.UTF_8)
    val out = StringBuilder()
    for (l in lines) {
        val r = try { HebrewPhonemizer.phonemize(l) } catch (e: Throwable) { "!!EXC:" + e.javaClass.simpleName }
        out.append(r).append('\n')
    }
    File(args[1]).writeText(out.toString(), Charsets.UTF_8)
    // also segments check
    val segFile = File(args[0] + ".seg")
    if (segFile.exists()) {
        val so = StringBuilder()
        for (l in segFile.readLines(Charsets.UTF_8)) {
            so.append(splitSegments(l).joinToString("|") { it.lang + ":" + it.text }).append('\n')
        }
        File(args[1] + ".seg").writeText(so.toString(), Charsets.UTF_8)
    }
}
