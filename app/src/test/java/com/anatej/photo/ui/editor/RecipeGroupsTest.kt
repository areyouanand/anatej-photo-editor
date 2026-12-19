package com.anatej.photo.ui.editor

import com.anatej.photo.model.*
import org.junit.Assert.*
import org.junit.Test

class RecipeGroupsTest {
    private val edited = EditorUiState(
        adjustments = Adjustments.Neutral.copy(exposure = .5f, skinSmooth = .3f),
        light = PortraitLight(enabled = true),
        squarePic = true,
        studio = StudioRecipe(border = .1f)
    )

    @Test fun basicRecipeDoesNotTransferSpatialEdits() {
        val output = edited.forBatch(setOf("Tone & finish"))
        assertEquals(.5f, output.adjustments.exposure, .001f)
        assertEquals(0f, output.adjustments.skinSmooth, .001f)
        assertFalse(output.light.enabled)
        assertFalse(output.squarePic)
        assertTrue(output.studio.isNeutral)
    }

    @Test fun localGroupsCanBeSelectedWithoutTone() {
        val output = edited.forBatch(setOf("Studio effects", "Retouch", "Relight", "Frame"))
        assertEquals(0f, output.adjustments.exposure, .001f)
        assertEquals(.3f, output.adjustments.skinSmooth, .001f)
        assertTrue(output.light.enabled)
        assertTrue(output.squarePic)
        assertEquals(edited.studio, output.studio)
    }
}
