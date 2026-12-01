package com.irminsul.codex.data.catalogue

import android.content.Context
import com.irminsul.codex.domain.analysis.WeaponExperienceRarity

data class EnhancementPlanRequest(
    val entry: EnhancementCatalogueEntry,
    val currentLevel: Int,
    val targetLevel: Int,
    val currentAscensionRank: Int,
    val normalCurrent: Int = 1,
    val normalTarget: Int = 1,
    val skillCurrent: Int = 1,
    val skillTarget: Int = 1,
    val burstCurrent: Int = 1,
    val burstTarget: Int = 1
)

data class EnhancementMaterialRequirement(
    val id: String,
    val name: String,
    val required: Long,
    val iconUrl: String,
    val fallbackIconUrl: String,
    val rarity: Int?
)

data class EnhancementPlanResult(
    val materials: List<EnhancementMaterialRequirement> = emptyList(),
    val issue: String? = null
)

/** Calculates only from complete, version-pinned candidate datasets. */
class BundledEnhancementPlanCalculator(private val context: Context) {
    fun calculate(
        request: EnhancementPlanRequest,
        materialVisuals: Map<String, MaterialVisualMetadata>
    ): EnhancementPlanResult {
        val entry = request.entry
        return if (entry.subjectType == EnhancementSubjectType.CHARACTER) {
            val imported = BundledCharacterProgressionCandidateRepository.loadCandidates(context, entry.id)
                ?: return EnhancementPlanResult(issue = "No progression data is available for this character.")
            val levelPlan = CharacterUpgradePlanCandidateCalculator.calculate(
                CharacterUpgradePlanCandidateRequest(
                    characterId = entry.id,
                    gameVersion = BundledCharacterProgressionCandidateRepository.GAME_VERSION,
                    currentLevel = request.currentLevel,
                    currentExperienceWithinLevel = 0L,
                    currentAscensionRank = request.currentAscensionRank,
                    targetLevel = request.targetLevel
                ),
                GenshinCharacterExperienceCurveCandidate.current.cumulativeExperienceByLevel,
                imported.candidates
            )
            val fullPlan = CharacterFullUpgradePlanCandidateCalculator.calculate(
                levelPlan,
                entry.id,
                BundledCharacterProgressionCandidateRepository.GAME_VERSION,
                listOf(
                    CharacterTalentLevelRange("normal", request.normalCurrent, request.normalTarget),
                    CharacterTalentLevelRange("skill", request.skillCurrent, request.skillTarget),
                    CharacterTalentLevelRange("burst", request.burstCurrent, request.burstTarget)
                ),
                imported.candidates
            )
            if (fullPlan.status != CharacterUpgradePlanCandidateStatus.COMPLETE_CANDIDATE_DATA) {
                EnhancementPlanResult(issue = fullPlan.issue ?: "Complete character cost data is unavailable.")
            } else {
                EnhancementPlanResult(fullPlan.requirements.map { requirement ->
                    val visual = BundledMaterialVisualMetadataRepository.find(materialVisuals, requirement.itemId)
                    EnhancementMaterialRequirement(
                        requirement.itemId, requirement.itemName, requirement.quantity,
                        visual.iconUrl, visual.fallbackIconUrl, visual.rarity
                    )
                })
            }
        } else {
            val rarity = if (entry.rarity == 4) WeaponExperienceRarity.FOUR_STAR else WeaponExperienceRarity.FIVE_STAR
            val candidates = BundledWeaponAscensionCandidateRepository.loadCandidates(context, entry.id)
            val curve = if (entry.rarity == 4) GenshinWeaponExperienceCurveCandidate.fourStar
                else GenshinWeaponExperienceCurveCandidate.fiveStar
            val plan = WeaponUpgradePlanCandidateCalculator.calculate(
                WeaponUpgradePlanCandidateRequest(
                    weaponId = entry.id,
                    gameVersion = BundledWeaponAscensionCandidateRepository.GAME_VERSION,
                    rarity = rarity,
                    currentLevel = request.currentLevel,
                    currentExperienceWithinLevel = 0L,
                    currentAscensionRank = request.currentAscensionRank,
                    targetLevel = request.targetLevel
                ),
                curve.cumulativeExperienceByLevel,
                candidates
            )
            if (plan.status != WeaponUpgradePlanCandidateStatus.COMPLETE_CANDIDATE_DATA) {
                EnhancementPlanResult(issue = plan.issue ?: "Complete weapon cost data is unavailable.")
            } else {
                EnhancementPlanResult(plan.requirements.map { requirement ->
                    val visual = BundledMaterialVisualMetadataRepository.find(materialVisuals, requirement.itemId)
                    EnhancementMaterialRequirement(
                        requirement.itemId, requirement.itemName, requirement.quantity,
                        visual.iconUrl, visual.fallbackIconUrl, visual.rarity
                    )
                })
            }
        }
    }
}
