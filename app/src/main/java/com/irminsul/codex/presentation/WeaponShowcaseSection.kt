package com.irminsul.codex.presentation

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.irminsul.codex.domain.model.CharacterSnapshot

@Composable
internal fun WeaponShowcaseSection(characters: List<CharacterSnapshot>) {
    val weapons = remember(characters) { WeaponRosterRules.entries(characters) }
        .filter { it.weapon.rarity == 4 || it.weapon.rarity == 5 }
    var selectedRarity by remember { mutableStateOf("All") }
    var selectedType by remember { mutableStateOf("All") }

    val rarities = listOf("All", "5★", "4★")
    val types = remember(weapons) {
        listOf("All") + weapons.map { it.weapon.typeName?.takeIf(String::isNotBlank) ?: "Unknown" }
            .distinct().sorted()
    }
    val filtered = remember(weapons, selectedRarity, selectedType) {
        WeaponRosterRules.filter(
            entries = weapons,
            rarity = selectedRarity.removeSuffix("★").toIntOrNull(),
            weaponType = selectedType.takeIf { it != "All" }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Weapons equipped on retrieved characters. Unequipped weapons are not included.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                rarities.forEach { rarity ->
                    FilterChip(
                        selected = selectedRarity == rarity,
                        onClick = { selectedRarity = rarity },
                        label = { Text(if (rarity == "All") "All" else rarity, fontSize = 13.sp) },
                        modifier = Modifier.heightIn(min = 32.dp),
                        shape = RoundedCornerShape(50)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                types.forEach { type ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = { selectedType = type },
                        label = {
                            Text(
                                if (type == "All") "All weapons" else type,
                                fontSize = 12.sp,
                                maxLines = 1
                            )
                        },
                        modifier = Modifier.heightIn(min = 32.dp),
                        shape = RoundedCornerShape(50)
                    )
                }
            }
        }

        Text(
            "${filtered.size} of ${weapons.size} weapons",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (weapons.isEmpty()) {
            Text(
                "No 4-star or 5-star equipped weapon data is available in the retrieved character roster.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else if (filtered.isEmpty()) {
            Text(
                "No weapons match these filters.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier.fillMaxWidth().heightIn(max = 640.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.weapon.id }) { entry ->
                    WeaponRosterCard(entry)
                }
            }
        }
    }
}

@Composable
private fun WeaponRosterCard(entry: WeaponRosterEntry) {
    val weapon = entry.weapon
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(9.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            AsyncImage(
                model = weapon.icon,
                contentDescription = weapon.name ?: "Weapon",
                modifier = Modifier.size(68.dp),
                contentScale = ContentScale.Fit
            )
            Text(
                weapon.name ?: "Weapon #${weapon.id}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                minLines = 2
            )
            Text(
                weapon.rarity?.let { "★".repeat(it.coerceIn(1, 5)) } ?: "Rarity unavailable",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Lv. ${weapon.level ?: "—"} · R${weapon.refinementLevel ?: "—"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                entry.equippedBy.joinToString(", "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
        }
    }
}
