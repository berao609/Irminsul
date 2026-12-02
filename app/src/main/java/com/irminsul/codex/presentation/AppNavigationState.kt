package com.irminsul.codex.presentation

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver

internal enum class HomeDestination {
    OVERVIEW
}

internal enum class ToolsDestination(val title: String, val isFullScreen: Boolean = false) {
    OVERVIEW("Tools"),
    ENHANCEMENT_CALCULATOR("Enhancement Calculator", isFullScreen = true)
}

internal enum class AccountDestination {
    OVERVIEW,
    SETTINGS
}

/**
 * Owns one independent navigation stack per primary destination.
 *
 * Keep route changes immutable so the whole navigation state can be saved
 * and restored without coupling one tab's history to another tab.
 */
internal data class AppNavigationState(
    val selectedTab: CodexTab = CodexTab.HOME,
    val homeStack: List<HomeDestination> = listOf(HomeDestination.OVERVIEW),
    val visualsStack: List<VisualsDestination> = listOf(VisualsDestination.OVERVIEW),
    val toolsStack: List<ToolsDestination> = listOf(ToolsDestination.OVERVIEW),
    val accountStack: List<AccountDestination> = listOf(AccountDestination.OVERVIEW)
) {
    val currentVisualsDestination: VisualsDestination
        get() = visualsStack.last()

    val currentToolsDestination: ToolsDestination
        get() = toolsStack.last()

    val currentAccountDestination: AccountDestination
        get() = accountStack.last()

    val currentTabCanGoBack: Boolean
        get() = when (selectedTab) {
            CodexTab.HOME -> homeStack.size > 1
            CodexTab.VISUALS -> visualsStack.size > 1
            CodexTab.TOOLS -> toolsStack.size > 1
            CodexTab.ACCOUNT -> accountStack.size > 1
        }

    val isFullScreenDestination: Boolean
        get() = when (selectedTab) {
            CodexTab.VISUALS -> currentVisualsDestination.isFullScreen
            CodexTab.TOOLS -> currentToolsDestination.isFullScreen
            CodexTab.HOME, CodexTab.ACCOUNT -> false
        }

    fun selectTab(tab: CodexTab): AppNavigationState =
        if (selectedTab == tab) this else copy(selectedTab = tab)

    fun navigateVisuals(destination: VisualsDestination): AppNavigationState =
        copy(visualsStack = push(visualsStack, destination))

    fun navigateTools(destination: ToolsDestination): AppNavigationState =
        copy(toolsStack = push(toolsStack, destination))

    fun navigateAccount(destination: AccountDestination): AppNavigationState =
        copy(accountStack = push(accountStack, destination))

    fun back(): AppNavigationState {
        if (!currentTabCanGoBack) return this
        return when (selectedTab) {
            CodexTab.HOME -> copy(homeStack = homeStack.dropLast(1))
            CodexTab.VISUALS -> copy(visualsStack = visualsStack.dropLast(1))
            CodexTab.TOOLS -> copy(toolsStack = toolsStack.dropLast(1))
            CodexTab.ACCOUNT -> copy(accountStack = accountStack.dropLast(1))
        }
    }

    companion object {
        val Saver: Saver<AppNavigationState, *> = listSaver(
            save = { state ->
                listOf(
                    state.selectedTab.name,
                    state.homeStack.joinToString(",") { it.name },
                    state.visualsStack.joinToString(",") { it.name },
                    state.toolsStack.joinToString(",") { it.name },
                    state.accountStack.joinToString(",") { it.name }
                )
            },
            restore = { values ->
                AppNavigationState(
                    selectedTab = enumValueOf(values[0]),
                    homeStack = values[1].split(",").filter(String::isNotBlank).map(::enumValueOf),
                    visualsStack = values[2].split(",").filter(String::isNotBlank).map(::enumValueOf),
                    toolsStack = values[3].split(",").filter(String::isNotBlank).map(::enumValueOf),
                    accountStack = values[4].split(",").filter(String::isNotBlank).map(::enumValueOf)
                ).normalized()
            }
        )

        private fun <T> push(stack: List<T>, destination: T): List<T> =
            if (stack.lastOrNull() == destination) stack else stack + destination
    }

    private fun normalized(): AppNavigationState = copy(
        homeStack = homeStack.ifEmpty { listOf(HomeDestination.OVERVIEW) },
        visualsStack = visualsStack.ifEmpty { listOf(VisualsDestination.OVERVIEW) },
        toolsStack = toolsStack.ifEmpty { listOf(ToolsDestination.OVERVIEW) },
        accountStack = accountStack.ifEmpty { listOf(AccountDestination.OVERVIEW) }
    )
}
