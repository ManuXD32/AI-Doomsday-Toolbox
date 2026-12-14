package com.example.llamadroid.util

/** One per-folder zip published on the `upscaler-models-v1` release. */
data class UpscalerReleaseEntry(
    val folder: String,
    val asset: String,
    val sizeBytes: Long,
    val sha256: String,
    /** `esr` (Real-ESRGAN / realsr models, BSD-3) or `cugan` (Real-CUGAN, MIT). */
    val license: String,
    /** Expected model files inside `<folder>/` with their sizes. */
    val files: Map<String, Long>
)

/**
 * Generated from `.tmp/upscaler-release/manifest.json` by
 * `tools/gen_upscaler_release_table.py`; pinned to the manifest by `UpscalerReleaseModelsTest`.
 * Do not edit by hand.
 */
object UpscalerReleaseTable {
    const val TAG = "upscaler-models-v1"

    val entries: List<UpscalerReleaseEntry> = listOf(
        UpscalerReleaseEntry(
            folder = "models-Real-ESRGAN",
            asset = "models-Real-ESRGAN.zip",
            sizeBytes = 30994721L,
            sha256 = "0693b8fe91b06170d4152c1766402a011dd6c9e36cccd55092711710ca44ed19",
            license = "esr",
            files = mapOf(
                "x4.bin" to 33424520L,
                "x4.param" to 116029L
            )
        ),
        UpscalerReleaseEntry(
            folder = "models-Real-ESRGAN-anime",
            asset = "models-Real-ESRGAN-anime.zip",
            sizeBytes = 8295983L,
            sha256 = "b4bdf2dec3f54d53dde0c2d55ccb630695f5c3ed778c5c2abdf4e964805687f6",
            license = "esr",
            files = mapOf(
                "x4.bin" to 8943500L,
                "x4.param" to 30290L
            )
        ),
        UpscalerReleaseEntry(
            folder = "models-Real-ESRGAN-animevideov3",
            asset = "models-Real-ESRGAN-animevideov3.zip",
            sizeBytes = 3507324L,
            sha256 = "e4af9f4ba2b369f345cb6bc2ddb1e470b7bdf63843d296f628f563100382c822",
            license = "esr",
            files = mapOf(
                "x2.bin" to 1247368L,
                "x2.param" to 3173L,
                "x3.bin" to 1247368L,
                "x3.param" to 3173L,
                "x4.bin" to 1247368L,
                "x4.param" to 3077L
            )
        ),
        UpscalerReleaseEntry(
            folder = "models-Real-ESRGAN-plus",
            asset = "models-Real-ESRGAN-plus.zip",
            sizeBytes = 30994761L,
            sha256 = "d965ace448ddf36b45f07e48a42af0fc15528ea2b419283a61676aca77afbdf3",
            license = "esr",
            files = mapOf(
                "x4.bin" to 33424520L,
                "x4.param" to 116029L
            )
        ),
        UpscalerReleaseEntry(
            folder = "models-Real-ESRGAN-plus-anime",
            asset = "models-Real-ESRGAN-plus-anime.zip",
            sizeBytes = 8296023L,
            sha256 = "157e1a024e1bf009c762c841da82ece5d07fe10435c8f1ae3a759dcea4e923bc",
            license = "esr",
            files = mapOf(
                "x4.bin" to 8943500L,
                "x4.param" to 30290L
            )
        ),
        UpscalerReleaseEntry(
            folder = "models-Real-ESRGANv2-anime",
            asset = "models-Real-ESRGANv2-anime.zip",
            sizeBytes = 2297781L,
            sha256 = "14d1147ff401d512cd8925ad4b07cbcca1eabc934b0f5ef729512cb965f387bb",
            license = "esr",
            files = mapOf(
                "x2.bin" to 1205752L,
                "x2.param" to 3076L,
                "x4.bin" to 1247368L,
                "x4.param" to 3077L
            )
        ),
        UpscalerReleaseEntry(
            folder = "models-Real-ESRGANv3-anime",
            asset = "models-Real-ESRGANv3-anime.zip",
            sizeBytes = 3507244L,
            sha256 = "dfaed9e5b5bd9fd86c0d5f2fbd2016ddebf70e402fbeda8ccdc6b36c0c1725dc",
            license = "esr",
            files = mapOf(
                "x2.bin" to 1247368L,
                "x2.param" to 3173L,
                "x3.bin" to 1247368L,
                "x3.param" to 3173L,
                "x4.bin" to 1247368L,
                "x4.param" to 3077L
            )
        ),
        UpscalerReleaseEntry(
            folder = "models-RealeSR-general-v3",
            asset = "models-RealeSR-general-v3.zip",
            sizeBytes = 2287746L,
            sha256 = "8d6b8534e0f1782383b7933e9eb0771e0cff3e60dbf3476889588ad76847aec4",
            license = "esr",
            files = mapOf(
                "x4.bin" to 2435272L,
                "x4.param" to 8348L
            )
        ),
        UpscalerReleaseEntry(
            folder = "models-RealeSR-general-v3-wdn",
            asset = "models-RealeSR-general-v3-wdn.zip",
            sizeBytes = 4535085L,
            sha256 = "cdeb3abdc1dd69a42a555e160347f2a1d61dfbc0d43617e9d891276228422e63",
            license = "esr",
            files = mapOf(
                "x4.bin" to 4853320L,
                "x4.param" to 7152L
            )
        ),
        UpscalerReleaseEntry(
            folder = "models-nose",
            asset = "models-nose.zip",
            sizeBytes = 2370888L,
            sha256 = "4863fe3bb3384accf4a19e182b58f331c2da3c6e0b33ebe9afd926603116c444",
            license = "cugan",
            files = mapOf(
                "up2x-no-denoise.bin" to 2551408L,
                "up2x-no-denoise.param" to 3346L
            )
        ),
        UpscalerReleaseEntry(
            folder = "models-pro",
            asset = "models-pro.zip",
            sizeBytes = 14396810L,
            sha256 = "f752c8ae1481d3656e6df50be9427b05e0b8ad4e374bbd247235c83ed76ce322",
            license = "cugan",
            files = mapOf(
                "up2x-conservative.bin" to 2573648L,
                "up2x-conservative.param" to 4822L,
                "up2x-denoise3x.bin" to 2573648L,
                "up2x-denoise3x.param" to 4822L,
                "up2x-no-denoise.bin" to 2573648L,
                "up2x-no-denoise.param" to 4822L,
                "up3x-conservative.bin" to 2577104L,
                "up3x-conservative.param" to 4822L,
                "up3x-denoise3x.bin" to 2577104L,
                "up3x-denoise3x.param" to 4822L,
                "up3x-no-denoise.bin" to 2577104L,
                "up3x-no-denoise.param" to 4822L
            )
        ),
        UpscalerReleaseEntry(
            folder = "models-se",
            asset = "models-se.zip",
            sizeBytes = 26981710L,
            sha256 = "79e174126dce5b9a964e4c78f80a5e205a42f5b3f9a84d241411cb78db4f99b3",
            license = "cugan",
            files = mapOf(
                "up2x-conservative.bin" to 2573648L,
                "up2x-conservative.param" to 4818L,
                "up2x-denoise1x.bin" to 2573648L,
                "up2x-denoise1x.param" to 4818L,
                "up2x-denoise2x.bin" to 2573648L,
                "up2x-denoise2x.param" to 4818L,
                "up2x-denoise3x.bin" to 2573648L,
                "up2x-denoise3x.param" to 4818L,
                "up2x-no-denoise.bin" to 2573648L,
                "up2x-no-denoise.param" to 4818L,
                "up3x-conservative.bin" to 2577104L,
                "up3x-conservative.param" to 4818L,
                "up3x-denoise3x.bin" to 2577104L,
                "up3x-denoise3x.param" to 4818L,
                "up3x-no-denoise.bin" to 2577104L,
                "up3x-no-denoise.param" to 4818L,
                "up4x-conservative.bin" to 2818348L,
                "up4x-conservative.param" to 5078L,
                "up4x-denoise3x.bin" to 2818348L,
                "up4x-denoise3x.param" to 5078L,
                "up4x-no-denoise.bin" to 2818348L,
                "up4x-no-denoise.param" to 5078L
            )
        )
    )
}
