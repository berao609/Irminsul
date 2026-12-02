package com.irminsul.codex.domain.repository

/** A user-saved enhancement target. It stores inputs, not a frozen material total. */
data class SavedEnhancementCalculation(
    val id: String,
    val subjectType: SubjectType,
    val itemId: String,
    val itemName: String,
    val rarity: Int,
    val detail: String?,
    val iconUrl: String?,
    val currentLevel: Int,
    val targetLevel: Int,
    val currentAscensionRank: Int,
    val normalCurrent: Int,
    val normalTarget: Int,
    val skillCurrent: Int,
    val skillTarget: Int,
    val burstCurrent: Int,
    val burstTarget: Int,
    val savedAtEpochMillis: Long
) {
    enum class SubjectType { CHARACTER, WEAPON }

    init {
        require(id.isNotBlank())
        require(itemId.isNotBlank())
        require(itemName.isNotBlank())
        require(rarity in 1..5)
        require(currentLevel in 1..90 && targetLevel in currentLevel..90)
        require(currentAscensionRank in 0..6)
        require(normalCurrent in 1..10 && normalTarget in normalCurrent..10)
        require(skillCurrent in 1..10 && skillTarget in skillCurrent..10)
        require(burstCurrent in 1..10 && burstTarget in burstCurrent..10)
        require(savedAtEpochMillis > 0L)
    }
}

/** Local persistence boundary for explicit user-saved calculator plans. */
interface SavedEnhancementCalculationStore {
    fun getAll(): List<SavedEnhancementCalculation>
    fun save(calculation: SavedEnhancementCalculation)
    fun delete(id: String)
}
