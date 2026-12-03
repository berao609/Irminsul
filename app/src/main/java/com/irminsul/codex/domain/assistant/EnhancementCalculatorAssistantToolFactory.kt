package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData

/**
 * App-owned calculator tools bound to the current reducer state.
 * This exposes bounded actions only; it does not calculate materials or persist data.
 */
object EnhancementCalculatorAssistantToolFactory {
    fun create(
        currentState: () -> EnhancementCalculatorConfig,
        updateState: (EnhancementCalculatorConfig) -> Unit
    ): List<AssistantToolRegistration> {
        fun stringArg(args: StructuredData.ObjectValue, key: String) =
            (args.fields[key] as? StructuredData.StringValue)?.value
        fun intArg(args: StructuredData.ObjectValue, key: String) =
            (args.fields[key] as? StructuredData.NumberValue)?.value?.toIntOrNull()

        fun handler(
            action: (StructuredData.ObjectValue) -> EnhancementCalculatorAssistantAction
        ) = object : AssistantToolHandler {
            override fun validateCurrentState(arguments: StructuredData.ObjectValue): AssistantToolStateValidation =
                AssistantToolStateValidation.Valid

            override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome {
                val applied = EnhancementCalculatorAssistantActionAdapter.apply(currentState(), action(arguments))
                return when (applied) {
                    is EnhancementCalculatorAssistantActionResult.Accepted -> {
                        updateState(applied.state)
                        AssistantToolExecutionOutcome.Success("Calculator state updated.")
                    }
                    is EnhancementCalculatorAssistantActionResult.Rejected ->
                        AssistantToolExecutionOutcome.Failure(applied.reason)
                }
            }
        }

        val characterTool = AssistantToolRegistration(
            AssistantToolDefinition(
                id = "calculator.select_character",
                description = "Select an owned or catalogue character by its exact catalogue ID.",
                parameters = listOf(AssistantToolParameter("characterId", AssistantToolValueType.STRING, maxLength = 64)),
                risk = AssistantToolRisk.REVERSIBLE
            ),
            handler { args -> EnhancementCalculatorAssistantAction.SelectCharacter(stringArg(args, "characterId").orEmpty()) }
        )
        val weaponTool = AssistantToolRegistration(
            AssistantToolDefinition(
                id = "calculator.select_weapon",
                description = "Select a weapon by its exact catalogue ID.",
                parameters = listOf(AssistantToolParameter("weaponId", AssistantToolValueType.STRING, maxLength = 64)),
                risk = AssistantToolRisk.REVERSIBLE
            ),
            handler { args -> EnhancementCalculatorAssistantAction.SelectWeapon(stringArg(args, "weaponId").orEmpty()) }
        )
        val levelTool = AssistantToolRegistration(
            AssistantToolDefinition(
                id = "calculator.set_level_targets",
                description = "Set the selected item's current level, target level, and current ascension rank.",
                parameters = listOf(
                    AssistantToolParameter("current", AssistantToolValueType.INTEGER, minimum = "1", maximum = "90"),
                    AssistantToolParameter("target", AssistantToolValueType.INTEGER, minimum = "1", maximum = "90"),
                    AssistantToolParameter("ascensionRank", AssistantToolValueType.INTEGER, minimum = "0", maximum = "6")
                ),
                risk = AssistantToolRisk.REVERSIBLE
            ),
            handler { args -> EnhancementCalculatorAssistantAction.SetLevelTargets(
                intArg(args, "current") ?: 0, intArg(args, "target") ?: 0, intArg(args, "ascensionRank") ?: -1
            ) }
        )
        val talentTool = AssistantToolRegistration(
            AssistantToolDefinition(
                id = "calculator.set_talent_targets",
                description = "Set current and target levels for normal attack, elemental skill, and elemental burst talents.",
                parameters = listOf(
                    AssistantToolParameter("normalCurrent", AssistantToolValueType.INTEGER, minimum = "1", maximum = "10"),
                    AssistantToolParameter("normalTarget", AssistantToolValueType.INTEGER, minimum = "1", maximum = "10"),
                    AssistantToolParameter("skillCurrent", AssistantToolValueType.INTEGER, minimum = "1", maximum = "10"),
                    AssistantToolParameter("skillTarget", AssistantToolValueType.INTEGER, minimum = "1", maximum = "10"),
                    AssistantToolParameter("burstCurrent", AssistantToolValueType.INTEGER, minimum = "1", maximum = "10"),
                    AssistantToolParameter("burstTarget", AssistantToolValueType.INTEGER, minimum = "1", maximum = "10")
                ),
                risk = AssistantToolRisk.REVERSIBLE
            ),
            handler { args -> EnhancementCalculatorAssistantAction.SetTalentTargets(
                intArg(args, "normalCurrent") ?: 0, intArg(args, "normalTarget") ?: 0,
                intArg(args, "skillCurrent") ?: 0, intArg(args, "skillTarget") ?: 0,
                intArg(args, "burstCurrent") ?: 0, intArg(args, "burstTarget") ?: 0
            ) }
        )
        val clearTool = AssistantToolRegistration(
            AssistantToolDefinition(
                id = "calculator.clear_selection",
                description = "Clear the selected calculator item and reset its target settings.",
                parameters = emptyList(),
                risk = AssistantToolRisk.REVERSIBLE
            ),
            handler { EnhancementCalculatorAssistantAction.ClearSelection }
        )
        return listOf(characterTool, weaponTool, levelTool, talentTool, clearTool)
    }
}
