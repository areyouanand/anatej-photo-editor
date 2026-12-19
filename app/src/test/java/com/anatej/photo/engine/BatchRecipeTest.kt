package com.anatej.photo.engine

import com.anatej.photo.model.Adjustments
import com.anatej.photo.model.EditorUiState
import com.anatej.photo.model.PortraitLight
import com.anatej.photo.model.StudioRecipe
import com.anatej.photo.ui.editor.forBatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchRecipeTest {
    private val original = EditorUiState(
        adjustments = Adjustments(exposure = 1f, skinSmooth = .4f, backgroundDim = .7f),
        light = PortraitLight(enabled = true),
        squarePic = true,
        studio = StudioRecipe(distortion = .25f)
    )

    @Test fun toneDoesNotImplicitlyTransferLocalEditsOrFraming() {
        val recipe = original.forBatch(setOf("Tone & finish"))
        assertEquals(Adjustments(exposure = 1f), recipe.adjustments)
        assertFalse(recipe.light.enabled)
        assertFalse(recipe.squarePic)
        assertTrue(recipe.studio.isNeutral)
    }

    @Test fun selectedLocalEditsDoNotTransferGlobalExposure() {
        val recipe = original.forBatch(setOf("Retouch", "Relight", "Frame", "Studio effects"))
        assertEquals(Adjustments(skinSmooth = .4f, backgroundDim = .7f), recipe.adjustments)
        assertTrue(recipe.light.enabled)
        assertTrue(recipe.squarePic)
        assertEquals(original.studio, recipe.studio)
    }
}
