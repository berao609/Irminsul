package com.irminsul.codex.data.local.repository

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.irminsul.codex.domain.repository.SavedEnhancementCalculation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SharedPreferencesSavedEnhancementCalculationStoreTest {
    private lateinit var preferences: android.content.SharedPreferences
    private lateinit var store: SharedPreferencesSavedEnhancementCalculationStore

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        preferences = context.getSharedPreferences("saved_calculations_test", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        store = SharedPreferencesSavedEnhancementCalculationStore(preferences)
    }

    @After
    fun tearDown() {
        preferences.edit().clear().commit()
    }

    @Test
    fun savingSameCharacterRepeatedlyUpdatesOneSavedTarget() {
        repeat(5) { index ->
            store.save(
                calculation(
                    id = "furina-$index",
                    itemId = "10000089",
                    itemName = "Furina",
                    targetLevel = 80 + index
                )
            )
        }

        val saved = store.getAll()
        assertEquals(1, saved.size)
        assertEquals("Furina", saved.single().itemName)
        assertEquals(84, saved.single().targetLevel)
        assertEquals("furina-0", saved.single().id)
    }

    @Test
    fun sameItemIdWithDifferentSubjectTypesRemainsSeparate() {
        store.save(calculation("character", "10000089", "Furina"))
        store.save(
            calculation(
                id = "weapon",
                itemId = "10000089",
                itemName = "Weapon",
                subjectType = SavedEnhancementCalculation.SubjectType.WEAPON
            )
        )

        assertEquals(2, store.getAll().size)
        assertNotEquals(
            store.getAll()[0].subjectType,
            store.getAll()[1].subjectType
        )
    }

    private fun calculation(
        id: String,
        itemId: String,
        itemName: String,
        targetLevel: Int = 90,
        subjectType: SavedEnhancementCalculation.SubjectType =
            SavedEnhancementCalculation.SubjectType.CHARACTER
    ) = SavedEnhancementCalculation(
        id = id,
        subjectType = subjectType,
        itemId = itemId,
        itemName = itemName,
        rarity = 5,
        detail = null,
        iconUrl = "https://example.com/$itemId.png",
        currentLevel = 1,
        targetLevel = targetLevel,
        currentAscensionRank = 0,
        normalCurrent = 1,
        normalTarget = 1,
        skillCurrent = 1,
        skillTarget = 1,
        burstCurrent = 1,
        burstTarget = 1,
        savedAtEpochMillis = System.currentTimeMillis() + targetLevel
    )
}
