package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.irminsul.codex.domain.model.AccountProfileSummary
import com.irminsul.codex.domain.model.AccountDailyNote
import com.irminsul.codex.domain.model.AccountIntelligenceOverview

@Composable
fun HomeSection(
    uid: String,
    serverName: String,
    accountProfile: AccountProfileSummary?,
    rosterCount: Int?,
    exportedAt: String?,
    hasSnapshot: Boolean,
    dailyNote: AccountDailyNote?,
    dailyNoteStatusMessage: String?,
    accountProfileStatusMessage: String?,
    isLoading: Boolean,
    canSync: Boolean,
    isExporting: Boolean,
    intelligenceOverview: AccountIntelligenceOverview?,
    onOpenAnalysis: () -> Unit,
    onRefreshDailyNote: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(CodexSpacing.xl)
    ) {
        HomeAccountOverviewSection(
            uid = uid,
            serverName = serverName,
            accountProfile = accountProfile,
            statusMessage = accountProfileStatusMessage,
            rosterCount = rosterCount,
            exportedAt = exportedAt,
            hasSnapshot = hasSnapshot,
            onOpenAnalysis = onOpenAnalysis
        )
        HomeDailyNoteSection(
            note = dailyNote,
            statusMessage = dailyNoteStatusMessage,
            isLoading = isLoading,
            canSync = canSync,
            isExporting = isExporting,
            onRefresh = onRefreshDailyNote
        )
        VisualDashboardSection(intelligenceOverview)
    }
}
