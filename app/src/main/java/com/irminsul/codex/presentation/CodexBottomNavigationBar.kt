package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp

enum class CodexTab(val label: String) {
    HOME("Home"),
    VISUALS("Visuals"),
    TOOLS("Tools"),
    ACCOUNT("Account")
}

@Composable
fun CodexBottomNavigationBar(
    selectedTab: CodexTab,
    onTabSelected: (CodexTab) -> Unit,
    modifier: Modifier = Modifier
) {
    NavigationBar(
        modifier = modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        NavigationBarItem(
            selected = selectedTab == CodexTab.HOME,
            onClick = { onTabSelected(CodexTab.HOME) },
            icon = { AppIcon(AppIconName.HOME, contentDescription = null) },
            label = { Text("Home", style = CodexTextRoles.compactLabel) },
            alwaysShowLabel = true,
            colors = navigationItemColors()
        )
        NavigationBarItem(
            selected = selectedTab == CodexTab.VISUALS,
            onClick = { onTabSelected(CodexTab.VISUALS) },
            icon = { AppIcon(AppIconName.VISUALS, contentDescription = null) },
            label = { Text("Visuals", style = CodexTextRoles.compactLabel) },
            alwaysShowLabel = true,
            colors = navigationItemColors()
        )
        NavigationBarItem(
            selected = selectedTab == CodexTab.TOOLS,
            onClick = { onTabSelected(CodexTab.TOOLS) },
            icon = { AppIcon(AppIconName.TOOLS, contentDescription = null) },
            label = { Text("Tools", style = CodexTextRoles.compactLabel) },
            alwaysShowLabel = true,
            colors = navigationItemColors()
        )
        NavigationBarItem(
            selected = selectedTab == CodexTab.ACCOUNT,
            onClick = { onTabSelected(CodexTab.ACCOUNT) },
            icon = { AppIcon(AppIconName.ACCOUNT, contentDescription = null) },
            label = { Text("Account", style = CodexTextRoles.compactLabel) },
            alwaysShowLabel = true,
            colors = navigationItemColors()
        )
    }
}


@Composable
internal fun CodexPrimaryNavigationBar(
    navigationState: AppNavigationState,
    onTabSelected: (CodexTab) -> Unit
) {
    if (!navigationState.isFullScreenDestination) {
        CodexBottomNavigationBar(
            selectedTab = navigationState.selectedTab,
            onTabSelected = onTabSelected
        )
    }
}

@Composable
private fun navigationItemColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
    // Keep small navigation labels at body-text contrast; the selected icon and
    // indicator retain the accent color to communicate the active destination.
    selectedTextColor = MaterialTheme.colorScheme.onSurface,
    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
)
