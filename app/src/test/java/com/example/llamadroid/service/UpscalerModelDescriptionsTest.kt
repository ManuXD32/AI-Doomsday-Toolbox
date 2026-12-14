package com.example.llamadroid.service

import org.junit.Assert.assertTrue
import org.junit.Test

class UpscalerModelDescriptionsTest {
    @Test
    fun everyModelWithDescriptionHasLocalizedResource() {
        UpscalerModels.models.filter { it.description.isNotBlank() }.forEach {
            assertTrue("${it.name} needs descriptionRes", it.descriptionRes != 0)
        }
    }
}
