package com.irminsul.codex.domain.repository

import com.irminsul.codex.domain.model.WeaponPassive

interface WeaponPassiveRepository {
    suspend fun getPassive(weaponName: String?, refinementLevel: Int): WeaponPassive?
}
