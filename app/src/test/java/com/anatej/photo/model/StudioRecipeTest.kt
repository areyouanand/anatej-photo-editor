package com.anatej.photo.model

import org.junit.Assert.*
import org.junit.Test

class StudioRecipeTest {
    @Test fun unusedControlsDoNotTriggerARebake() {
        assertTrue(StudioRecipe(angle = 41f, center = .25f, brush = 1f).isNeutral)
        assertTrue(StudioRecipe(dabs = listOf(Dab(.4f,.1f,.08f))).isNeutral)
    }

    @Test fun eachStudioEffectActivatesTheEditingPipeline() {
        listOf(
            StudioRecipe(shadows = Wheel(.1f,0f)),
            StudioRecipe(mids = Wheel(0f,-.5f)),
            StudioRecipe(highlights = Wheel(.3f,.5f)),
            StudioRecipe(gradient = -1f),
            StudioRecipe(distortion = -.12f),
            StudioRecipe(border = .05f),
            StudioRecipe(brush = .5f, dabs = listOf(Dab(.3f,.3f,.15f)))
        ).forEach {
            assertFalse(it.isNeutral)
            assertTrue(EditorUiState(studio = it).isEdited)
        }
    }
}
