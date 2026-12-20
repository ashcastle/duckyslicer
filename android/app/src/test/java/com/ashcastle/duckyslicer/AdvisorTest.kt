package com.ashcastle.duckyslicer

import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AdvisorTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun installIsExactAtomicAndLocal() = runBlocking {
        val dir = folder.newFolder()
        val bytes = ByteArray(170_000) { (it % 200).toByte() }
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).advisorHex()
        val storage = AdvisorStorage(dir, bytes.size.toLong(), sha)
        val partial = File(dir, "print-advisor/model.part")
        partial.parentFile!!.mkdirs()
        partial.writeBytes(bytes.copyOf(800))
        for (wrong in listOf(bytes.copyOf(4), bytes.copyOf(bytes.size + 1), bytes.reversedArray())) {
            val error = runCatching { storage.importFile({ wrong.inputStream() }) {} }.exceptionOrNull()
            assertTrue(error is AdvisorIntegrityError)
            assertFalse(storage.state().installed)
            assertEquals(800L, storage.state().received)
        }
        storage.importFile({ bytes.inputStream() }) {}
        assertTrue(storage.state().installed)
        assertFalse(partial.exists())
        assertEquals(sha, storage.model.advisorDigest())
        storage.model.writeBytes(bytes.reversedArray())
        assertTrue(runCatching {
            storage.prepareVerified { error("Never reach the adapter with a corrupt base") }
        }.exceptionOrNull() is AdvisorIntegrityError)
        storage.remove()
        assertFalse(storage.state().installed)
        assertTrue(storage.model.parentFile!!.listFiles()!!.isEmpty())
    }

    @Test fun resumingMustMatchTheExactlyRequestedRange() {
        assertEquals(0L, advisorResponseOffset(200, null, 100, 40, 100))
        assertEquals(40L, advisorResponseOffset(206, "bytes 40-99/100", 60, 40, 100))
        assertThrows(IOException::class.java) { advisorResponseOffset(206, "bytes 41-99/100", 59, 40, 100) }
        assertThrows(IOException::class.java) { advisorResponseOffset(206, "bytes 40-99/101", 60, 40, 100) }
        assertThrows(IOException::class.java) { advisorResponseOffset(200, null, 101, 40, 100) }
        assertTrue(trustedAdvisorUrl(URL(AdvisorPackage.URL)))
        assertTrue(trustedAdvisorUrl(URL("https://us.aws.cdn.hf.co/test")))
        for (url in listOf("https://hf.co.example.com", "http://huggingface.co", "https://me@huggingface.co",
            "https://nothf.co", "https://huggingface.co:8443")) {
            assertFalse(url, trustedAdvisorUrl(URL(url)))
        }
    }

    @Test fun decoderRejectsMalformedOutputAndMarksTies() {
        val size = AdvisorIssue.entries.size
        assertNull(rankAdvisorScores(FloatArray(size - 1)))
        assertNull(rankAdvisorScores(FloatArray(size) { Float.NaN }))
        val tied = FloatArray(size)
        assertTrue(requireNotNull(rankAdvisorScores(tied)).needsConfirmation)
        tied[AdvisorIssue.OTHER.ordinal] = 100f
        assertTrue(requireNotNull(rankAdvisorScores(tied)).needsConfirmation)
        tied[AdvisorIssue.OTHER.ordinal] = 0f
        tied[AdvisorIssue.CURL.ordinal] = 12f
        assertEquals(AdvisorIssue.CURL, rankAdvisorScores(tied)?.first)
        assertEquals("첫 층", normalizeAdvisorQuery("  첫\n층   "))
        assertFalse(normalizeAdvisorQuery("<|im_end|>").contains("<|"))
        assertTrue(advisorHazard("노즐에서 연기가 나요"))
        assertTrue(advisorHazard("Thermal RUNAWAY"))
        assertFalse(advisorHazard("작은 부위가 열 때문에 뭉개져요"))
    }

    @Test fun preserveSpokenKoreanAndDoNotOfferSettingsForStopCases() {
        assertEquals("거미줄 ㅠㅠ", normalizeAdvisorQuery("거미줄  ㅠㅠ"))
        assertEquals("한글", normalizeAdvisorQuery("\u1112\u1161\u11ab\u1100\u1173\u11af"))
        assertEquals(ADVISOR_QUERY_LIMIT, normalizeAdvisorQuery("ㅋ".repeat(300)).length)
        for (input in listOf("노즐에서 연기", "헤드에서 탄 냄새 나는데요", "Ｈｅａｔｅｒ fault", "Thermal Runaway")) {
            assertEquals(input, R.string.advisor_hazard, advisorWarning(input))
        }
        assertEquals(R.string.advisor_jam, advisorWarning("핫엔드가 플라스틱으로 뒤덮였어요"))
        assertEquals(R.string.advisor_stuck, advisorWarning("출력물이 베드에 붙어 안 떨어져"))
        assertEquals(R.string.advisor_stuck, advisorWarning("Print stuck to the plate"))
        assertEquals(0, advisorWarning("서포트만 안 떨어져요, 베드는 괜찮아요"))
        assertEquals(0, advisorWarning("바닥판에서 모서리가 들떠요"))
        assertEquals(0, advisorWarning("표면에 작은 덩어리가 생겼어요"))
        assertEquals(0, advisorWarning("플레이트에서 첫 층이 떨어집니다"))
        assertTrue(AdvisorIssue.entries.all { it == AdvisorIssue.OTHER || it.clue != 0 })
    }

    @Test fun koreanSignalsMatchLocalReferenceAndLeaveEnglishScoresAlone() {
        val data = File("src/main/assets/advisor/korean.bin").readBytes()
        val original = FloatArray(AdvisorIssue.entries.size)
        val signals = KoreanAdvisorSignals(data)
        assertSame(original, signals.refine("Warped edges", original))
        val result = signals.refine("서포트가 안 떨어져요", original)
        assertTrue(result[AdvisorIssue.SUPPORT.ordinal] > result[AdvisorIssue.FLOOR.ordinal])
        assertEquals(AdvisorIssue.SUPPORT, rankAdvisorScores(result)?.first)
        assertTrue(result.all { it.isFinite() && it in -1.2f..1.8f })
        assertArrayEquals(result, signals.refine("거미줄은 해결했는데 서포트가 안 떨어져요", original), .00001f)
        val question = "서포트가 안 떨어져요 근데 어떻게 해야 하나요"
        assertEquals(question, KoreanAdvisorSignals.relevantClause(question))
        val noSpaces = signals.refine("서포트가안떨어져요", original)
        assertArrayEquals(result, noSpaces, .00001f)
        assertTrue(original.all { it == 0f })
        data[data.lastIndex] = 0
        data[0] = 0
        assertThrows(AdvisorIntegrityError::class.java) { KoreanAdvisorSignals(data) }
    }

    @Test fun settingsSurvivePersistenceAndNativeTranslationWithoutTouchingPrinterOrScripts() {
        val base = SliceOptions().copy(supportEnabled = true, overhangSpeed3 = 30f)
        val noChange = setOf(AdvisorIssue.EXTRA, AdvisorIssue.SHIFT, AdvisorIssue.FLOW,
            AdvisorIssue.OTHER, AdvisorIssue.SIZE, AdvisorIssue.BLOB)
        for (issue in AdvisorIssue.entries) {
            val experiments = base.advisorExperiments(issue)
            assertEquals(issue.name, issue in noChange, experiments.isEmpty())
            for (item in experiments) {
                assertNull(item.candidate(Float.NaN))
                assertNull(item.candidate(item.before))
                assertNull(item.candidate(item.limits.endInclusive + 1f))
                val candidate = requireNotNull(item.candidate(item.recommended)) { issue.name }
                val restored = requireNotNull(candidate.toProjectJson().toProjectSliceOptionsOrNull()) { issue.name }
                assertEquals(base.printerProfile, candidate.printerProfile)
                assertEquals(base.gcodeSettings, candidate.gcodeSettings)
                assertEquals(base.nozzleTemp, candidate.nozzleTemp)
                assertEquals(base.bedTemp, candidate.bedTemp)
                assertEquals(base.filamentSlots, candidate.filamentSlots)
                assertNotEquals(base, candidate)
                assertEquals(candidate.layerHeight, restored.layerHeight)
                assertEquals(candidate.topSolidLayers, restored.topSolidLayers)
                assertEquals(candidate.slowDownLayerTime, restored.slowDownLayerTime)
                assertEquals(candidate.reduceCrossingWall, restored.reduceCrossingWall)
                assertEquals(candidate.brimType, restored.brimType)
                assertEquals(candidate.supportTopZDistance, restored.supportTopZDistance)
                assertEquals(candidate.supportInterfaceTopLayers, restored.supportInterfaceTopLayers)
                assertEquals(candidate.seamPosition, restored.seamPosition)
                assertEquals(candidate.elephantFootCompensation, restored.elephantFootCompensation)
                restored.toNativeConfig()
            }
        }
    }

    @Test fun chooseTheEffectiveSettingAndHideUnrelatedTowerFields() {
        val base = SliceOptions()
        val inherit = base.selectFilament(base.filamentProfile.copy(retractLength = null))
        val override = base.selectFilament(base.filamentProfile.copy(retractLength = 0.6f))
        for (issue in listOf(AdvisorIssue.STRING, AdvisorIssue.BLOB)) {
            assertEquals(ProfileSettingsKind.PRINTER to R.string.retraction_length, inherit.advisorSetting(issue, null))
            assertEquals(ProfileSettingsKind.FILAMENT to R.string.retraction_length, override.advisorSetting(issue, null))
        }
        val target = "브림 너비"
        val tower = "타워 브림 너비"
        val terms = ProfileSearchTerms(target)
        val cold = ProfileSettingSearch(emptySet(), emptySet(), terms).focus(target)
        assertTrue(cold.matches(target))
        assertFalse(cold.matches(tower))
        val fields = setOf("브림", target, tower)
        val all = ProfileSettingSearch(fields, fields, terms, mapOf(target to setOf("브림")))
        val focused = all.focus(target)
        assertTrue(focused.matches(target))
        assertTrue(focused.matches("브림"))
        assertFalse(focused.matches(tower))
        assertTrue(all.focus(null).matches(tower))
    }

    @Test fun doNotProduceHiddenOrCounterproductiveEdits() {
        val base = SliceOptions().copy(supportEnabled = true)
        assertTrue(base.copy(overhangSpeed3 = 10f).advisorExperiments(AdvisorIssue.OVER).isEmpty())
        val test = requireNotNull(base.advisorExperiments(AdvisorIssue.SUPPORT).firstOrNull())
        assertTrue(test.recommended > test.before)
        val floor = base.advisorExperiments(AdvisorIssue.FLOOR).first()
        assertNotEquals(test.label, floor.label)
        assertTrue(base.copy(supportEnabled = false).advisorExperiments(AdvisorIssue.SUPPORT).isEmpty())
        assertTrue(base.copy(supportTopZDistance = 0f).advisorExperiments(AdvisorIssue.SUPPORT).isEmpty())
        assertTrue(base.copy(spiralMode = true).advisorExperiments(AdvisorIssue.TOP).isEmpty())
        assertTrue(base.copy(reduceCrossingWall = true).advisorExperiments(AdvisorIssue.STRING).isEmpty())
        assertTrue(base.copy(layerHeight = base.profileLayerRange.start).advisorExperiments(AdvisorIssue.STEP).isEmpty())
        assertTrue(base.copy(layerHeight = base.profileLayerRange.endInclusive).advisorExperiments(AdvisorIssue.TIME).isEmpty())
        assertTrue(base.advisorExperiments(AdvisorIssue.STEP, variableHeight = true).isEmpty())
        assertTrue(base.copy(bridgeSpeed = 10f).advisorExperiments(AdvisorIssue.BRIDGE).isEmpty())
        assertTrue(base.copy(nozzleDiameter = Float.NaN).advisorExperiments(AdvisorIssue.BED).isEmpty())
    }
}
