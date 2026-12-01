package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.sp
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
        tonalElevation = 3.dp
    ) {
        NavigationBarItem(
            selected = selectedTab == CodexTab.HOME,
            onClick = { onTabSelected(CodexTab.HOME) },
            icon = { AppIcon(AppIconName.HOME, contentDescription = "Home") },
            label = { Text("Home", fontSize = 10.sp) },
            alwaysShowLabel = true
        )
        NavigationBarItem(
            selected = selectedTab == CodexTab.VISUALS,
            onClick = { onTabSelected(CodexTab.VISUALS) },
            icon = { AppIcon(AppIconName.VISUALS, contentDescription = "Visuals") },
            label = { Text("Visuals", fontSize = 10.sp) },
            alwaysShowLabel = true
        )
        NavigationBarItem(
            selected = selectedTab == CodexTab.TOOLS,
            onClick = { onTabSelected(CodexTab.TOOLS) },
            icon = { AppIcon(AppIconName.TOOLS, contentDescription = "Tools") },
            label = { Text("Tools", fontSize = 10.sp) },
            alwaysShowLabel = true
        )
        NavigationBarItem(
            selected = selectedTab == CodexTab.ACCOUNT,
            onClick = { onTabSelected(CodexTab.ACCOUNT) },
            icon = { AppIcon(AppIconName.ACCOUNT, contentDescription = "Account") },
            label = { Text("Account", fontSize = 10.sp) },
            alwaysShowLabel = true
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
