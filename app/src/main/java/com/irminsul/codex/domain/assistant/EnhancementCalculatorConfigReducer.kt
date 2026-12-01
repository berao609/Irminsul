package com.irminsul.codex.domain.assistant

/**
 * Shared, immutable enhancement-calculator configuration.
 * UI and future assistant actions must reduce this state rather than maintain separate copies.
 */
data class EnhancementCalculatorConfig(
    val page: Page = Page.CHOOSE_TYPE,
    val subjectType: SubjectType = SubjectType.CHARACTER,
    val selectedItemId: String? = null,
    val currentLevel: Int = 1,
    val targetLevel: Int = 90,
    val currentAscensionRank: Int = 0,
    val normalCurrent: Int = 1,
    val normalTarget: Int = 1,
    val skillCurrent: Int = 1,
    val skillTarget: Int = 1,
    val burstCurrent: Int = 1,
    val burstTarget: Int = 1,
    val elementFilter: String? = null,
    val weaponTypeFilter: String? = null,
    val rarityFilter: Int? = null,
    val ownedOnly: Boolean = false
) {
    enum class Page { CHOOSE_TYPE, CHOOSE_ITEM, PLAN }
    enum class SubjectType { CHARACTER, WEAPON }
}

/** Typed configuration changes. This reducer deliberately performs no calculations or persistence. */
sealed interface EnhancementCalculatorConfigAction {
    data class ChooseSubject(val subject: EnhancementCalculatorConfig.SubjectType) : EnhancementCalculatorConfigAction
    data class SelectItem(
        val itemId: String,
        val subject: EnhancementCalculatorConfig.SubjectType,
        val currentLevel: Int = 1,
        val targetLevel: Int = 90,
        val ascensionRank: Int = 0,
        val normalCurrent: Int = 1,
        val normalTarget: Int = 10,
        val skillCurrent: Int = 1,
        val skillTarget: Int = 10,
        val burstCurrent: Int = 1,
        val burstTarget: Int = 10
    ) : EnhancementCalculatorConfigAction
    data class SetLevelTargets(val current: Int, val target: Int, val ascensionRank: Int) : EnhancementCalculatorConfigAction
    data class SetTalentTargets(
        val normalCurrent: Int, val normalTarget: Int,
        val skillCurrent: Int, val skillTarget: Int,
        val burstCurrent: Int, val burstTarget: Int
    ) : EnhancementCalculatorConfigAction
    data class SetFilters(
        val element: String? = null,
        val weaponType: String? = null,
        val rarity: Int? = null,
        val ownedOnly: Boolean = false
    ) : EnhancementCalculatorConfigAction
    data class Navigate(val page: EnhancementCalculatorConfig.Page) : EnhancementCalculatorConfigAction
    data object ClearSelection : EnhancementCalculatorConfigAction
}

sealed interface EnhancementCalculatorConfigResult {
    data class Accepted(val state: EnhancementCalculatorConfig) : EnhancementCalculatorConfigResult
    data class Rejected(val reason: String) : EnhancementCalculatorConfigResult
}

/** Pure, bounded reducer. All invalid target ranges are rejected without silently coercing values. */
object EnhancementCalculatorConfigReducer {
    private val levelBounds = 1..90
    private val talentBounds = 1..10

    fun reduce(
        state: EnhancementCalculatorConfig,
        action: EnhancementCalculatorConfigAction
    ): EnhancementCalculatorConfigResult {
        val next = when (action) {
            is EnhancementCalculatorConfigAction.ChooseSubject -> state.copy(
                page = EnhancementCalculatorConfig.Page.CHOOSE_ITEM,
                subjectType = action.subject,
                selectedItemId = null
            )
            is EnhancementCalculatorConfigAction.SelectItem -> {
                if (action.itemId.isBlank()) return EnhancementCalculatorConfigResult.Rejected("Item ID must not be blank.")
                if (action.currentLevel !in levelBounds || action.targetLevel !in levelBounds) {
                    return EnhancementCalculatorConfigResult.Rejected("Character and weapon levels must be between 1 and 90.")
                }
                if (action.currentLevel > action.targetLevel) {
                    return EnhancementCalculatorConfigResult.Rejected("Current level cannot exceed target level.")
                }
                if (action.ascensionRank !in 0..6) return EnhancementCalculatorConfigResult.Rejected("Ascension rank must be between 0 and 6.")
                val talents = listOf(action.normalCurrent, action.normalTarget, action.skillCurrent, action.skillTarget, action.burstCurrent, action.burstTarget)
                if (action.subject == EnhancementCalculatorConfig.SubjectType.CHARACTER && talents.any { it !in talentBounds }) {
                    return EnhancementCalculatorConfigResult.Rejected("Talent levels must be between 1 and 10.")
                }
                if (action.subject == EnhancementCalculatorConfig.SubjectType.CHARACTER &&
                    listOf(action.normalCurrent > action.normalTarget, action.skillCurrent > action.skillTarget, action.burstCurrent > action.burstTarget).any { it }) {
                    return EnhancementCalculatorConfigResult.Rejected("Current talent level cannot exceed target level.")
                }
                state.copy(
                    page = EnhancementCalculatorConfig.Page.PLAN,
                    subjectType = action.subject,
                    selectedItemId = action.itemId,
                    currentLevel = action.currentLevel,
                    targetLevel = action.targetLevel,
                    currentAscensionRank = action.ascensionRank,
                    normalCurrent = action.normalCurrent,
                    normalTarget = action.normalTarget,
                    skillCurrent = action.skillCurrent,
                    skillTarget = action.skillTarget,
                    burstCurrent = action.burstCurrent,
                    burstTarget = action.burstTarget
                )
            }
            is EnhancementCalculatorConfigAction.SetLevelTargets -> {
                if (action.current !in levelBounds || action.target !in levelBounds || action.current > action.target) {
                    return EnhancementCalculatorConfigResult.Rejected("Level targets must be between 1 and 90, with current level not above target.")
                }
                if (action.ascensionRank !in 0..6) return EnhancementCalculatorConfigResult.Rejected("Ascension rank must be between 0 and 6.")
                state.copy(currentLevel = action.current, targetLevel = action.target, currentAscensionRank = action.ascensionRank)
            }
            is EnhancementCalculatorConfigAction.SetTalentTargets -> {
                val targets = listOf(action.normalCurrent, action.normalTarget, action.skillCurrent, action.skillTarget, action.burstCurrent, action.burstTarget)
                if (targets.any { it !in talentBounds } ||
                    action.normalCurrent > action.normalTarget || action.skillCurrent > action.skillTarget || action.burstCurrent > action.burstTarget) {
                    return EnhancementCalculatorConfigResult.Rejected("Talent targets must be between 1 and 10, with current levels not above targets.")
                }
                if (state.subjectType != EnhancementCalculatorConfig.SubjectType.CHARACTER) {
                    return EnhancementCalculatorConfigResult.Rejected("Talent targets only apply to characters.")
                }
                state.copy(
                    normalCurrent = action.normalCurrent, normalTarget = action.normalTarget,
                    skillCurrent = action.skillCurrent, skillTarget = action.skillTarget,
                    burstCurrent = action.burstCurrent, burstTarget = action.burstTarget
                )
            }
            is EnhancementCalculatorConfigAction.SetFilters -> {
                if (action.rarity != null && action.rarity !in 1..5) {
                    return EnhancementCalculatorConfigResult.Rejected("Rarity filter must be between 1 and 5.")
                }
                state.copy(
                    elementFilter = action.element,
                    weaponTypeFilter = action.weaponType,
                    rarityFilter = action.rarity,
                    ownedOnly = action.ownedOnly
                )
            }
            is EnhancementCalculatorConfigAction.Navigate -> {
                if (action.page == EnhancementCalculatorConfig.Page.PLAN && state.selectedItemId == null) {
                    return EnhancementCalculatorConfigResult.Rejected("Select an item before opening its plan.")
                }
                state.copy(page = action.page)
            }
            EnhancementCalculatorConfigAction.ClearSelection -> state.copy(
                page = EnhancementCalculatorConfig.Page.CHOOSE_TYPE,
                selectedItemId = null,
                currentLevel = 1,
                targetLevel = 90,
                currentAscensionRank = 0,
                normalCurrent = 1,
                normalTarget = 1,
                skillCurrent = 1,
                skillTarget = 1,
                burstCurrent = 1,
                burstTarget = 1
            )
        }
        return EnhancementCalculatorConfigResult.Accepted(next)
    }
}
