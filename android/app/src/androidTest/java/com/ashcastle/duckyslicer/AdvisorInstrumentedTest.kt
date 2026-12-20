package com.ashcastle.duckyslicer

import android.os.Bundle
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opt-in benchmark using only the two fixed public fixtures. It never downloads a model,
 * loads a project or prints a symptom. Run with tools/advisor/evaluate_android.py.
 */
@RunWith(AndroidJUnit4::class)
class AdvisorInstrumentedTest {
    @Test fun localFixture() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("advisorFixture") == "v1")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assumeTrue(context.packageName == "com.ashcastle.duckyslicer.workbench")
        assertTrue("Install the optional base model from the AI button first.",
            AdvisorStorage(context.noBackupFilesDir).state().installed)
        instrumentation.sendStatus(2, Bundle().apply {
            putString("stream", "\nADVISOR_MODEL " + AdvisorPackage.ADAPTER_DIGEST + "\n")
        })
        runBlocking {
            val tests = listOf(
                "holdout" to "4edb285a1acf570a57ca1312db166070a5ebeb47a057b2d1d7d586432d752e3c",
                "challenge-ko" to "a6230ae602724beaf48c1bc89a83ce534259449801a9e1e0ebcc63a551de370d",
            )
            for ((key, hash) in tests) {
                val cases = File(context.cacheDir, "advisor-$key.tsv")
                assertEquals(hash, cases.advisorDigest())
                val lines = cases.readLines()
                assertEquals(if (key == "holdout") 216 else 120, lines.size)
                for ((index, line) in lines.withIndex()) {
                    val text = normalizeAdvisorQuery(line.substringAfter('\t'))
                    val warning = advisorWarning(text) != 0 || text.count(Char::isLetter) < 2
                    val start = SystemClock.elapsedRealtime()
                    // Evaluate the classifier even for warnings, and mark those cases
                    // separately so policy decisions are reported apart from accuracy.
                    val reply = context.classifySymptom(text)
                    val elapsed = SystemClock.elapsedRealtime() - start
                    val scores = requireNotNull(reply.scores) { "No result at $key $index" }
                    val rank = requireNotNull(rankAdvisorScores(scores))
                    val picks = listOf(rank.first.token, rank.second?.token ?: "-",
                        if (rank.needsConfirmation) "ask" else "show", if (warning) "skip" else "ok")
                    val output = listOf(key, index, elapsed, picks.joinToString(" "), scores.joinToString(" "))
                    instrumentation.sendStatus(2, Bundle().apply {
                        putString("stream", "\nADVISOR_ROW " + output.joinToString(" ") + "\n")
                    })
                }
            }
        }
    }
}
