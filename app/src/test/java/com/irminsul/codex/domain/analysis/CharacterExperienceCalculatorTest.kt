package com.irminsul.codex.domain.analysis

import com.irminsul.codex.data.catalogue.GenshinCharacterExperienceCurveCandidate
import com.irminsul.codex.domain.model.KnowledgePermissionState
import com.irminsul.codex.domain.model.KnowledgeReviewState
import org.junit.Assert.*
import org.junit.Test

class CharacterExperienceCalculatorTest {
    private val curve = GenshinCharacterExperienceCurveCandidate.current.cumulativeExperienceByLevel

    private fun request(
        current: Int = 1,
        currentExp: Long = 0L,
        target: Int = 20,
        cap: Int = 90
    ) = CharacterExperienceCalculationRequest(current, currentExp, target, cap)

    private fun result(request: CharacterExperienceCalculationRequest) =
        CharacterExperienceCalculator.calculate(request, curve)

    @Test fun candidateCurveHasAllNinetyStrictlyIncreasingLevelsAndKnownCheckpoints() {
        assertEquals(90, curve.size)
        assertEquals(0L, curve.first())
        assertEquals(120_175L, curve[19])
        assertEquals(698_500L, curve[39])
        assertEquals(1_277_600L, curve[49])
        assertEquals(2_131_725L, curve[59])
        assertEquals(3_327_650L, curve[69])
        assertEquals(4_939_525L, curve[79])
        assertEquals(8_362_650L, curve[89])
        assertTrue(curve.zipWithNext().all { (a, b) -> b > a })
    }

    @Test fun levelOneToTwentyMatchesPublishedBookAndMoraTotals() {
        val calculated = result(request(target = 20))
        assertEquals(CharacterExperienceCalculationStatus.CANDIDATE_DATA, calculated.status)
        assertEquals(120_175L, calculated.requiredExperience)
        assertEquals(140_000L, calculated.grantedExperience)
        assertEquals(19_825L, calculated.wastedExperience)
        assertEquals(28_000L, calculated.moraRequired)
        assertEquals(
            mapOf(
                CharacterExperienceCalculator.HEROS_WIT_ITEM_ID to 7L
            ),
            calculated.materials.filter { it.itemId != CharacterExperienceCalculator.MORA_ITEM_ID }
                .associate { it.itemId to it.quantity }
        )
    }

    @Test fun levelOneToNinetyMatchesPublishedTotals() {
        val calculated = result(request(target = 90))
        assertEquals(8_362_650L, calculated.requiredExperience)
        assertEquals(8_420_000L, calculated.grantedExperience)
        assertEquals(57_350L, calculated.wastedExperience)
        assertEquals(1_684_000L, calculated.moraRequired)
        assertEquals(
            mapOf(
                CharacterExperienceCalculator.HEROS_WIT_ITEM_ID to 421L,
                CharacterExperienceCalculator.MORA_ITEM_ID to 1_684_000L
            ),
            calculated.materials.associate { it.itemId to it.quantity }
        )
    }

    @Test fun currentLevelExperienceIsSubtractedBeforeBookRounding() {
        val calculated = result(request(current = 20, currentExp = 5_000L, target = 40, cap = 40))
        assertEquals(573_325L, calculated.requiredExperience)
        assertEquals(580_000L, calculated.grantedExperience)
        assertEquals(6_675L, calculated.wastedExperience)
        assertEquals(116_000L, calculated.moraRequired)
        assertEquals(29L, calculated.materials.single {
            it.itemId == CharacterExperienceCalculator.HEROS_WIT_ITEM_ID
        }.quantity)
    }

    @Test fun expBooksAreRoundedSeparatelyAtEachAscensionCap() {
        val calculated = result(request(target = 90))
        assertEquals(421L, calculated.materials.single { it.itemId == CharacterExperienceCalculator.HEROS_WIT_ITEM_ID }.quantity)
        assertTrue(calculated.materials.none {
            it.itemId == CharacterExperienceCalculator.ADVENTURERS_EXPERIENCE_ITEM_ID ||
                it.itemId == CharacterExperienceCalculator.WANDERERS_ADVICE_ITEM_ID
        })
    }

    @Test fun aCharacterAtItsUnlockedLevelCapCannotHaveUnspentWithinLevelExperience() {
        val calculated = result(request(current = 20, currentExp = 1L, target = 20, cap = 20))
        assertEquals(CharacterExperienceCalculationIssue.INVALID_CURRENT_EXPERIENCE, calculated.issue)
    }

    @Test fun targetCannotExceedCurrentAscensionUnlockedCap() {
        val calculated = result(request(current = 20, target = 40, cap = 20))
        assertEquals(CharacterExperienceCalculationStatus.INVALID_REQUEST, calculated.status)
        assertEquals(CharacterExperienceCalculationIssue.TARGET_EXCEEDS_ASCENSION_CAP, calculated.issue)
        assertTrue(calculated.materials.isEmpty())
    }


    @Test fun futureLevelsCanBePlannedAcrossAscensionGatesWhenTargetCapIsIncluded() {
        val calculated = result(
            request(current = 20, target = 90, cap = 20).copy(targetMaximumUnlockedLevel = 90)
        )
        assertEquals(CharacterExperienceCalculationStatus.CANDIDATE_DATA, calculated.status)
        assertEquals(8_242_475L, calculated.requiredExperience)
        assertTrue(calculated.grantedExperience >= calculated.requiredExperience)
        assertTrue(calculated.materials.isNotEmpty())
    }

    @Test fun targetAboveThePlannedAscensionCapIsRejected() {
        val calculated = result(
            request(current = 20, target = 50, cap = 20).copy(targetMaximumUnlockedLevel = 40)
        )
        assertEquals(CharacterExperienceCalculationStatus.INVALID_REQUEST, calculated.status)
        assertEquals(CharacterExperienceCalculationIssue.TARGET_EXCEEDS_ASCENSION_CAP, calculated.issue)
        assertTrue(calculated.materials.isEmpty())
    }

    @Test fun plannedAscensionCapCannotMoveBehindTheCurrentUnlockedCap() {
        val calculated = result(
            request(current = 20, target = 20, cap = 40).copy(targetMaximumUnlockedLevel = 20)
        )
        assertEquals(CharacterExperienceCalculationStatus.INVALID_REQUEST, calculated.status)
        assertEquals(CharacterExperienceCalculationIssue.INVALID_LEVEL_RANGE, calculated.issue)
    }

    @Test fun sameLevelDoesNotChargeForAlreadyCompletedProgression() {
        val calculated = result(request(current = 40, currentExp = 0L, target = 40, cap = 40))
        assertEquals(CharacterExperienceCalculationStatus.CANDIDATE_DATA, calculated.status)
        assertEquals(0L, calculated.requiredExperience)
        assertEquals(0L, calculated.moraRequired)
        assertTrue(calculated.materials.isEmpty())
    }

    @Test fun levelNinetyIsAValidNoOpTargetWithZeroCurrentExperience() {
        val calculated = result(request(current = 90, currentExp = 0L, target = 90, cap = 90))
        assertEquals(CharacterExperienceCalculationStatus.CANDIDATE_DATA, calculated.status)
        assertEquals(0L, calculated.requiredExperience)
        assertEquals(0L, calculated.grantedExperience)
        assertTrue(calculated.materials.isEmpty())
    }

    @Test fun rejectsExperienceAtOrAboveTheNextLevelBoundary() {
        val calculated = result(request(current = 20, currentExp = 14_875L, target = 40, cap = 40))
        assertEquals(CharacterExperienceCalculationIssue.INVALID_CURRENT_EXPERIENCE, calculated.issue)
    }

    @Test fun rejectsInvalidLevelsAndMalformedCurves() {
        assertEquals(
            CharacterExperienceCalculationIssue.INVALID_LEVEL_RANGE,
            result(request(current = 0)).issue
        )
        assertEquals(
            CharacterExperienceCalculationIssue.INVALID_PROGRESSION_DATA,
            CharacterExperienceCalculator.calculate(request(), curve.dropLast(1)).issue
        )
        assertEquals(
            CharacterExperienceCalculationIssue.INVALID_PROGRESSION_DATA,
            CharacterExperienceCalculator.calculate(request(), curve.toMutableList().also { it[5] = it[4] })
                .issue
        )
    }

    @Test fun curveRemainsExplicitlyUnreviewedAndPermissionPending() {
        val candidate = GenshinCharacterExperienceCurveCandidate.current
        assertEquals(KnowledgeReviewState.CANDIDATE, candidate.reviewState)
        assertEquals(KnowledgePermissionState.PENDING_REVIEW, candidate.permissionState)
        assertEquals("CC BY-SA 3.0", candidate.sourceLicense)
        assertTrue(candidate.sourceReference.canonicalUrl.contains("Character_EXP"))
    }
}
