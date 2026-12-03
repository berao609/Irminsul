package com.irminsul.codex.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.irminsul.codex.domain.model.AccountProfileSummary
import com.irminsul.codex.domain.model.GenshinServer

@Composable
fun HomeAccountOverviewSection(
    uid: String,
    accountProfile: AccountProfileSummary?,
    statusMessage: String?,
    rosterCount: Int?,
    exportedAt: String?,
    hasSnapshot: Boolean,
    onOpenAnalysis: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(CodexSpacing.md)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Row(
                modifier = Modifier.padding(CodexSpacing.xl),
                horizontalArrangement = Arrangement.spacedBy(CodexSpacing.lg),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val avatarUrl = accountProfile?.avatarUrl
                if (!avatarUrl.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = avatarUrl,
                        contentDescription = "HoYoLAB profile avatar",
                        modifier = Modifier.size(72.dp).clip(CircleShape),
                        contentScale = ContentScale.Crop,
                        loading = { ProfileAvatarFallback(accountProfile?.nickname) },
                        error = { ProfileAvatarFallback(accountProfile?.nickname) }
                    )
                } else {
                    ProfileAvatarFallback(accountProfile?.nickname)
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(CodexSpacing.xs)
                ) {
                    Text(
                        text = "ADVENTURER PROFILE",
                        style = CodexTextRoles.compactLabel,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = accountProfile?.nickname?.takeIf { it.isNotBlank() }
                            ?: if (uid.isNotBlank()) "Genshin Impact" else "No account connected",
                        style = CodexTextRoles.secondaryTitle,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val profileUid = accountProfile?.uid?.takeIf { it.isNotBlank() } ?: uid
                    if (profileUid.isNotBlank()) {
                        Text(
                            text = "UID $profileUid",
                            style = CodexTextRoles.supportingBody,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    serverLabel(accountProfile?.serverName, profileUid)?.let { server ->
                        Text(
                            text = server,
                            style = CodexTextRoles.supportingBody,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    if (uid.isBlank()) {
                        Text(
                            text = "Connect your HoYoLAB account from Account to get started",
                            style = CodexTextRoles.body,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        statusMessage?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        if (hasSnapshot) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(CodexSpacing.sm)
            ) {
                Text(
                    text = "Account snapshot",
                    modifier = Modifier.semantics { heading() },
                    style = CodexTextRoles.sectionTitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(CodexSpacing.xxs)
                    ) {
                        Text(
                            text = rosterCount?.toString() ?: "—",
                            style = CodexTextRoles.display.merge(CodexTabularNumericStyle),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (rosterCount == null) "Roster unavailable" else "Characters retrieved",
                            style = CodexTextRoles.supportingBody,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onOpenAnalysis) { Text("View analysis") }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Last retrieved",
                        style = CodexTextRoles.supportingBody,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = exportedAt?.takeIf { it.isNotBlank() } ?: "Time unavailable",
                        style = CodexTextRoles.compactLabel,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Text(
                text = "No account snapshot yet. Retrieve your account data from Visuals to build your profile.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun serverLabel(serverName: String?, uid: String): String? {
    val source = serverName?.trim()?.takeIf { it.isNotBlank() }
        ?: GenshinServer.fromUid(uid).takeIf { uid.isNotBlank() }
        ?: return null

    return when (source.lowercase()) {
        "os_asia" -> "Asia Server"
        "os_usa" -> "America Server"
        "os_euro" -> "Europe Server"
        "os_cht" -> "TW, HK, MO Server"
        else -> if (source.endsWith("server", ignoreCase = true)) source else "$source Server"
    }
}

@Composable
private fun ProfileAvatarFallback(nickname: String?) {
    Surface(
        modifier = Modifier.size(72.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = nickname?.firstOrNull()?.uppercase() ?: "?",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
