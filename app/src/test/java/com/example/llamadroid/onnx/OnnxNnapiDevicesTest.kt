package com.example.llamadroid.onnx

import com.example.llamadroid.onnx.qnn.QnnCpuRetry
import com.example.llamadroid.onnx.qnn.QnnFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnnxNnapiDevicesTest {
    @Test fun noManifestIsUnknown() {
        assertEquals(OnnxNnapiHardware.UNKNOWN, OnnxNnapiDevices.classify(emptyList()))
    }

    @Test fun manifestWithoutHalIsReferenceOnly() {
        assertEquals(OnnxNnapiHardware.REFERENCE_ONLY, OnnxNnapiDevices.classify(listOf("<hal><name>android.hardware.audio</name></hal>")))
    }

    @Test fun manifestWithHalIsHardware() {
        assertEquals(OnnxNnapiHardware.HARDWARE_DRIVER, OnnxNnapiDevices.classify(listOf("<name>android.hardware.neuralnetworks</name>")))
    }

    @Test fun warningOnlyForReferenceOnly() {
        assertEquals("adt:nnapi_no_driver:unet", OnnxNnapiDevices.resolvedWarning(OnnxNnapiHardware.REFERENCE_ONLY, "unet"))
        assertNull(OnnxNnapiDevices.resolvedWarning(OnnxNnapiHardware.UNKNOWN, "unet"))
        assertNull(OnnxNnapiDevices.resolvedWarning(OnnxNnapiHardware.HARDWARE_DRIVER, "unet"))
    }

    @Test fun qnnCpuRetryOnlyForNpuSideFailures() {
        assertTrue(QnnCpuRetry.offersCpuRetry(QnnFailure.RUNTIME_LOAD))
        assertTrue(QnnCpuRetry.offersCpuRetry(QnnFailure.INFERENCE))
        assertFalse(QnnCpuRetry.offersCpuRetry(QnnFailure.BAD_ARGUMENTS))
        assertFalse(QnnCpuRetry.offersCpuRetry(QnnFailure.TOKENIZER))
    }
}
