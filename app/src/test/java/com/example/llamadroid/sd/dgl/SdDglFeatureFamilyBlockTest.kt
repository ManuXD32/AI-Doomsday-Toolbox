package com.example.llamadroid.sd.dgl

import com.example.llamadroid.sd.SdMainLayout
import com.example.llamadroid.sd.SdModelFamily
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SdDglFeatureFamilyBlockTest {
    private val full = SdMainLayout.FULL_MODEL

    private fun block(feature: SdDglFeature, family: SdModelFamily?, variant: String?, layout: SdMainLayout? = full) =
        sdDglFeatureFamilyBlock(feature, family, variant, layout)

    @Test fun `adetailer ip adapter and slg need an sd1 or sdxl checkpoint`() {
        listOf(SdDglFeature.ADETAILER, SdDglFeature.IP_ADAPTER, SdDglFeature.SLG).forEach { f ->
            assertNull(block(f, SdModelFamily.CHECKPOINT, "sd1"))
            assertNull(block(f, SdModelFamily.CHECKPOINT, "sdxl"))
            assertNotNull(block(f, SdModelFamily.CHECKPOINT, null))
            assertNotNull(block(f, SdModelFamily.CHECKPOINT, "sd2"))
            assertNotNull(block(f, SdModelFamily.CHECKPOINT, "sd1", SdMainLayout.COMPONENT))
            assertNotNull(block(f, null, null))
        }
    }

    @Test fun `photomaker needs sdxl and slg alone also runs on sd3`() {
        assertNull(block(SdDglFeature.PHOTOMAKER, SdModelFamily.CHECKPOINT, "sdxl"))
        assertNotNull(block(SdDglFeature.PHOTOMAKER, SdModelFamily.CHECKPOINT, "sd1"))
        assertNull(block(SdDglFeature.SLG, SdModelFamily.SD3, null))
        assertNotNull(block(SdDglFeature.ADETAILER, SdModelFamily.SD3, null))
    }

    @Test fun `reference image is never gated here`() {
        assertNull(block(SdDglFeature.REF_IMAGE, SdModelFamily.QWEN_IMAGE, null))
    }
}
