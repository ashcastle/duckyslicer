package com.ashcastle.duckyslicer

import java.io.DataInputStream
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import kotlin.math.sqrt

/**
 * Small ridge correction fit on the original Korean examples. It has no independent
 * action or diagnosis path. It can only refine a complete 24-way LoRA score vector.
 */
internal class KoreanAdvisorSignals(data: ByteArray) {
    private class Row(val weight: Double, val scale: Double, val weights: ByteArray)
    private val rows: Map<String, Row>
    private val multiplier: Double
    private val minBonus: Double
    private val maxBonus: Double

    init {
        if (MessageDigest.getInstance("SHA-256").digest(data).advisorHex() != AdvisorPackage.SIGNALS_DIGEST) {
            throw AdvisorIntegrityError()
        }
        val stream = DataInputStream(data.inputStream())
        require(stream.readInt() == 0x4B4F4731) // KOG1
        val names = ByteArray(stream.readUnsignedShort()).also(stream::readFully).decodeToString()
        require(names == AdvisorIssue.entries.joinToString(",") { it.token })
        val size = stream.readInt()
        require(size in 1..100_000)
        multiplier = stream.readFloat().toDouble()
        minBonus = stream.readFloat().toDouble()
        maxBonus = stream.readFloat().toDouble()
        val table = HashMap<String, Row>(size * 4 / 3 + 1)
        repeat(size) {
            val key = ByteArray(stream.readUnsignedByte()).also(stream::readFully).decodeToString()
            val weight = stream.readFloat().toDouble()
            val scale = stream.readFloat().toDouble()
            val coefficients = ByteArray(AdvisorIssue.entries.size).also(stream::readFully)
            require(table.put(key, Row(weight, scale, coefficients)) == null)
        }
        require(stream.read() == -1)
        rows = table
    }

    fun refine(text: String, scores: FloatArray): FloatArray {
        require(scores.size == AdvisorIssue.entries.size)
        if (!supports(text)) return scores
        val joined = Normalizer.normalize(relevantClause(text), Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
        val matches = mutableSetOf<Row>()
        fun collect(value: String, widths: IntRange) {
            for (width in widths) for (start in 0..(value.length - width)) {
                rows[value.substring(start, start + width)]?.let(matches::add)
            }
        }
        collect(joined, 1..4)
        collect(Normalizer.normalize(joined, Normalizer.Form.NFD), 4..6)
        var norm = .0001
        val correction = DoubleArray(scores.size)
        for (row in matches) {
            norm += row.weight * row.weight
            for (i in correction.indices) correction[i] += row.weights[i] * row.weight * row.scale
        }
        val factor = multiplier / sqrt(norm)
        return FloatArray(scores.size) { i ->
            (scores[i] + (correction[i] * factor).coerceIn(minBonus, maxBonus)).toFloat()
        }
    }

    companion object {
        // LoRA always sees the entire question. Use the last contrast clause for
        // lexical cues only, when the user actually describes something there.
        private val boundary = Regex("""(?:괜찮(?:은데|고|아요)|멀쩡(?:한데|하고)|정상(?:인데|이고|입니다만|이라)|(?:은|는|도)\s*정상|문제\s*없(?:는데|고)|해결(?:했고|했는데|하고)|잡았(?:고|는데)|아니라|아니고|말고|상관없(?:이|고)|충분(?:한데|해서|하고)|잘\s*(?!안|못)[가-힣]{1,6}(?:는데|고)|근데|그런데|하지만|반면에)\s*,?\s*""")
        private val followUp = Regex("""^(?:이거|이건|왜|어떻|어떡|설정|무엇|뭘|어떤|방법|해결|고치|알려|고쳐|수정|원인)""")

        internal fun relevantClause(text: String): String {
            val split = boundary.findAll(text).lastOrNull() ?: return text
            val tail = text.substring(split.range.last + 1).trim()
            return tail.takeIf { it.count { c -> c in '가'..'힣' } >= 6 && !followUp.containsMatchIn(it) } ?: text
        }

        fun supports(text: String): Boolean = text.any { it in '가'..'힣' }
    }
}
