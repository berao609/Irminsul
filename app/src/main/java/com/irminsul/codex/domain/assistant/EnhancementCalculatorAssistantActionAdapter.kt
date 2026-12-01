package com.irminsul.codex.domain.assistant

/**
 * Typed AI-facing calculator actions. The adapter delegates every mutation to the
 * existing reducer so UI and assistant share one immutable state model.
 */
sealed interface EnhancementCalculatorAssistantAction {
    data class SelectCharacter(val characterId: String) : EnhancementCalculatorAssistantAction
    data class SelectWeapon(val weaponId: String) : EnhancementCalculatorAssistantAction
    data class SetLevelTargets(val current: Int, val target: Int, val ascensionRank: Int) : EnhancementCalculatorAssistantAction
    data class SetTalentTargets(
        val normalCurrent: Int, val normalTarget: Int,
        val skillCurrent: Int, val skillTarget: Int,
        val burstCurrent: Int, val burstTarget: Int
    ) : EnhancementCalculatorAssistantAction
    data object ClearSelection : EnhancementCalculatorAssistantAction
}

sealed interface EnhancementCalculatorAssistantActionResult {
    data class Accepted(val state: EnhancementCalculatorConfig) : EnhancementCalculatorAssistantActionResult
    data class Rejected(val reason: String, val state: EnhancementCalculatorConfig) : EnhancementCalculatorAssistantActionResult
}

object EnhancementCalculatorAssistantActionAdapter {
    fun apply(
        state: EnhancementCalculatorConfig,
        action: EnhancementCalculatorAssistantAction
    ): EnhancementCalculatorAssistantActionResult {
        val reducerAction = when (action) {
            is EnhancementCalculatorAssistantAction.SelectCharacter -> EnhancementCalculatorConfigAction.SelectItem(
                itemId = action.characterId,
                subject = EnhancementCalculatorConfig.SubjectType.CHARACTER
            )
            is EnhancementCalculatorAssistantAction.SelectWeapon -> EnhancementCalculatorConfigAction.SelectItem(
                itemId = action.weaponId,
                subject = EnhancementCalculatorConfig.SubjectType.WEAPON
            )
            is EnhancementCalculatorAssistantAction.SetLevelTargets ->
                EnhancementCalculatorConfigAction.SetLevelTargets(action.current, action.target, action.ascensionRank)
            is EnhancementCalculatorAssistantAction.SetTalentTargets ->
                EnhancementCalculatorConfigAction.SetTalentTargets(
                    action.normalCurrent, action.normalTarget,
                    action.skillCurrent, action.skillTarget,
                    action.burstCurrent, action.burstTarget
                )
            EnhancementCalculatorAssistantAction.ClearSelection -> EnhancementCalculatorConfigAction.ClearSelection
        }
        return when (val result = EnhancementCalculatorConfigReducer.reduce(state, reducerAction)) {
            is EnhancementCalculatorConfigResult.Accepted ->
                EnhancementCalculatorAssistantActionResult.Accepted(result.state)
            is EnhancementCalculatorConfigResult.Rejected ->
                EnhancementCalculatorAssistantActionResult.Rejected(result.reason, state)
        }
    }
}
