package com.example.llamadroid.data.model

import android.content.Context
import androidx.annotation.StringRes
import com.example.llamadroid.R
import com.example.llamadroid.data.db.ModelType
import com.example.llamadroid.data.db.SD_CAPABILITY_IMG2IMG
import com.example.llamadroid.data.db.SD_CAPABILITY_TXT2IMG
import com.example.llamadroid.data.db.SD_CAPABILITY_VID_GEN
import com.example.llamadroid.data.db.buildSdCapabilities
import com.example.llamadroid.sd.matchesSdFamily
import com.example.llamadroid.service.DownloadService
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.Locale

/** One versioned upstream file in a curated Stable Diffusion bundle. */
data class SdCuratedBundleFile(
    val id: String,
    val repoId: String,
    val revision: String = "main",
    val remotePath: String,
    val modelType: ModelType,
    val sizeBytes: Long,
    val sha256: String,
    val licenseLabel: String,
    val sizeIsApproximate: Boolean = false,
    val isVision: Boolean = false,
    val sdCapabilities: String? = null,
    val sdFamily: String? = null,
    val sdVariant: String? = null,
    val sdCompatProfiles: String? = null,
    /** Stable-diffusion.cpp command role (for example diffusion, llm, llm_vision, or vae). */
    val componentRole: String? = null,
    /** Installed payload name when a converted artifact differs from its upstream source name. */
    val localFilenameOverride: String? = null,
    /** Optional pinned first-party mirror for converted detector payloads. */
    val downloadUrlOverride: String? = null
) {
    val sourceFilename: String
        get() = remotePath.substringAfterLast('/')

    fun localFilename(bundlePrefix: String): String =
        curatedBundleFilename(bundlePrefix, localFilenameOverride ?: sourceFilename)

    /** Canonical upstream URL used for provenance and catalog diagnostics. */
    fun downloadUrl(): String {
        val encodedRevision = revision.urlPathSegment()
        val encodedPath = remotePath
            .split('/')
            .joinToString("/") { segment -> segment.urlPathSegment() }
        return "https://huggingface.co/$repoId/resolve/$encodedRevision/$encodedPath?download=true"
    }

    /** Actual transfer URL; converted first-party artifacts may use a pinned mirror. */
    fun transferUrl(): String = downloadUrlOverride ?: downloadUrl()
}

data class SdCuratedBundle(
    val id: String,
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
    val installPrefix: String,
    val files: List<SdCuratedBundleFile>,
    /** Binary flag contract for bundles whose launcher needs multiple roles. */
    val commandContract: SdCommandContract? = null
) {
    val totalSizeBytes: Long
        get() = files.sumOf { it.sizeBytes }

    val totalSizeIsApproximate: Boolean
        get() = files.any { it.sizeIsApproximate }
}

data class SdCommandContract(
    val requiredFlags: Set<String>,
    val optionalFlags: Set<String> = emptySet(),
    val supportsCpuOffload: Boolean = false,
)

data class SdCuratedDownloadHandle(
    val progressKey: String,
    val filename: String,
    val type: ModelType
)

private val SD15_Q4 = SdCuratedBundleFile(
    id = "sd15-q4",
    repoId = "gpustack/stable-diffusion-v1-5-GGUF",
    remotePath = "stable-diffusion-v1-5-Q4_0.gguf",
    modelType = ModelType.SD_CHECKPOINT,
    sizeBytes = 1_747_190_784L,
    sha256 = "c2f6e92f9d08d69cc673a1003528ac8199274b3c0eaec88d5fbefe5af67bd42b",
    licenseLabel = "CreativeML Open RAIL-M",
    sdCapabilities = buildSdCapabilities(SD_CAPABILITY_TXT2IMG, SD_CAPABILITY_IMG2IMG),
    sdFamily = "checkpoint",
    sdVariant = "sd1"
)

private val SDXL_TURBO_Q4 = SdCuratedBundleFile(
    id = "sdxl-turbo-q4",
    repoId = "gpustack/stable-diffusion-xl-1.0-turbo-GGUF",
    remotePath = "stable-diffusion-xl-1.0-turbo-Q4_0.gguf",
    modelType = ModelType.SD_CHECKPOINT,
    sizeBytes = 3_940_010_720L,
    sha256 = "5282eec23430ca46de87de984521fbf04e3cf78fa4152b05610089bc71d8a535",
    licenseLabel = "Stability AI Community License",
    sizeIsApproximate = true,
    sdCapabilities = buildSdCapabilities(SD_CAPABILITY_TXT2IMG, SD_CAPABILITY_IMG2IMG),
    sdFamily = "checkpoint",
    sdVariant = "sdxl"
)

private val IP_ADAPTER_SD15 = SdCuratedBundleFile(
    id = "ip-adapter-sd15",
    repoId = "h94/IP-Adapter",
    remotePath = "models/ip-adapter_sd15.safetensors",
    modelType = ModelType.SD_IP_ADAPTER,
    sizeBytes = 44_642_768L,
    sha256 = "289b45f16d043d0bf542e45831f971dcdaabe18b656f11e86d9dfba7e9ee3369",
    licenseLabel = "Apache-2.0",
    sdCompatProfiles = "checkpoint:sd1"
)

private val CLIP_VISION_SD15 = SdCuratedBundleFile(
    id = "clip-vision-sd15",
    repoId = "h94/IP-Adapter",
    remotePath = "models/image_encoder/model.safetensors",
    modelType = ModelType.SD_CLIP_VISION,
    sizeBytes = 2_528_373_448L,
    sha256 = "6ca9667da1ca9e0b0f75e46bb030f7e011f44f86cbfb8d5a36590fcd7507b030",
    licenseLabel = "Apache-2.0",
    isVision = true,
    sdCompatProfiles = "checkpoint:sd1"
)

private val FLUX_SCHNELL_Q4 = SdCuratedBundleFile(
    id = "flux-schnell-q4",
    repoId = "city96/FLUX.1-schnell-gguf",
    remotePath = "flux1-schnell-Q4_0.gguf",
    modelType = ModelType.SD_DIFFUSION,
    sizeBytes = 6_770_707_360L,
    sha256 = "90a393d3a44bec691c707003f434fdde06064b870bb3c206eb7a4f109b25ff4e",
    licenseLabel = "Apache-2.0",
    sdCapabilities = buildSdCapabilities(SD_CAPABILITY_TXT2IMG),
    sdFamily = "flux_1",
    sdVariant = "schnell"
)

private val FLUX_SCHNELL_Q6 = SdCuratedBundleFile(
    id = "flux-schnell-q6",
    repoId = "city96/FLUX.1-schnell-gguf",
    remotePath = "flux1-schnell-Q6_K.gguf",
    modelType = ModelType.SD_DIFFUSION,
    sizeBytes = 9_834_955_808L,
    sha256 = "a42fd143cec4d7194da281dc8d23a8fe54b16875a13423c042cb545d1da6fa50",
    licenseLabel = "Apache-2.0",
    sdCapabilities = buildSdCapabilities(SD_CAPABILITY_TXT2IMG),
    sdFamily = "flux_1",
    sdVariant = "schnell"
)

private val FLUX_CLIP_L = SdCuratedBundleFile(
    id = "flux-clip-l",
    repoId = "comfyanonymous/flux_text_encoders",
    remotePath = "clip_l.safetensors",
    modelType = ModelType.SD_CLIP_L,
    sizeBytes = 246_144_152L,
    sha256 = "660c6f5b1abae9dc498ac2d21e1347d2abdb0cf6c0c0c8576cd796491d9a6cdd",
    licenseLabel = "Apache-2.0",
    sdCompatProfiles = "flux_1,flux_1:schnell"
)

private val FLUX_T5_Q4 = SdCuratedBundleFile(
    id = "flux-t5-q4",
    repoId = "city96/t5-v1_1-xxl-encoder-gguf",
    remotePath = "t5-v1_1-xxl-encoder-Q4_K_M.gguf",
    modelType = ModelType.SD_T5XXL,
    sizeBytes = 2_896_123_072L,
    sha256 = "6be2b0b7e2de7cf2919340c88cb802a103a997ce46c53131cec91958c1db1af4",
    licenseLabel = "Apache-2.0",
    sdCompatProfiles = "flux_1,flux_1:schnell"
)

private val FLUX_VAE = SdCuratedBundleFile(
    id = "flux-vae",
    repoId = "flux-safetensors/flux-safetensors",
    remotePath = "ae.safetensors",
    modelType = ModelType.SD_VAE,
    sizeBytes = 335_304_388L,
    sha256 = "afc8e28272cd15db3919bacdb6918ce9c1ed22e96cb12c4d5ed0fba823529e38",
    licenseLabel = "Apache-2.0",
    sdCompatProfiles = "flux_1,flux_1:schnell"
)

private val WAN22_Q4 = SdCuratedBundleFile(
    id = "wan22-ti2v-q4",
    repoId = "QuantStack/Wan2.2-TI2V-5B-GGUF",
    remotePath = "Wan2.2-TI2V-5B-Q4_K_S.gguf",
    modelType = ModelType.SD_DIFFUSION,
    sizeBytes = 3_116_380_512L,
    sha256 = "ab4195ecd022e57455672771d8ec14c2589efc9ddd6b96c3578fbb326797bdbb",
    licenseLabel = "Apache-2.0",
    sdCapabilities = buildSdCapabilities(SD_CAPABILITY_VID_GEN)
)

private val WAN22_UMT5_Q4 = SdCuratedBundleFile(
    id = "wan22-umt5-q4",
    repoId = "city96/umt5-xxl-encoder-gguf",
    remotePath = "umt5-xxl-encoder-Q4_K_M.gguf",
    modelType = ModelType.SD_T5XXL,
    sizeBytes = 3_655_145_312L,
    sha256 = "17cf97a5bbbc60a646d6105b832b6f657ce904a8a1ad970e4b59df0c67584a40",
    licenseLabel = "Apache-2.0",
    sdCompatProfiles = "wan2.2"
)

private val WAN22_VAE = SdCuratedBundleFile(
    id = "wan22-vae",
    repoId = "Comfy-Org/Wan_2.2_ComfyUI_Repackaged",
    remotePath = "split_files/vae/wan2.2_vae.safetensors",
    modelType = ModelType.SD_VAE,
    sizeBytes = 1_409_400_960L,
    sha256 = "e40321bd36b9709991dae2530eb4ac303dd168276980d3e9bc4b6e2b75fed156",
    licenseLabel = "Apache-2.0",
    sdCompatProfiles = "wan2.2"
)

private val LINGBOT_DENSE_13B = SdCuratedBundleFile(
    id = "lingbot-dense-13b",
    repoId = "robbyant/lingbot-video-dense-1.3b",
    revision = "f9789a7d9b4772a47aba62d4eb5282ddefd1da21",
    remotePath = "transformer/diffusion_pytorch_model.safetensors",
    localFilenameOverride = "lingbot-video-dense-1.3b.safetensors",
    modelType = ModelType.SD_DIFFUSION,
    sizeBytes = 2_791_967_328L,
    sha256 = "948b15845c0fe24fdfa598204ffc2d80b96a4ad2ab5b03d303f0b6d8b0e9b494",
    licenseLabel = "Apache-2.0",
    sdCapabilities = buildSdCapabilities(SD_CAPABILITY_VID_GEN),
    sdFamily = "lingbot_video",
    sdVariant = "dense_1.3b",
    sdCompatProfiles = "lingbot_video:dense_1.3b"
)

private val LINGBOT_QWEN3_VL_4B_Q4 = SdCuratedBundleFile(
    id = "lingbot-qwen3-vl-4b-q4",
    repoId = "Qwen/Qwen3-VL-4B-Instruct-GGUF",
    revision = "1cd86afb9a95c410a6038ab3b40d8b578c892266",
    remotePath = "Qwen3VL-4B-Instruct-Q4_K_M.gguf",
    modelType = ModelType.LLM,
    sizeBytes = 2_497_281_664L,
    sha256 = "66358cb18bb6b3b1b6675aa412c7a88ef01d228f481184d13668e5201c730a0a",
    licenseLabel = "Apache-2.0",
    sdCompatProfiles = "lingbot_video:dense_1.3b"
)

private val LINGBOT_TAEW21 = SdCuratedBundleFile(
    id = "lingbot-taew21",
    repoId = "ionden/taew2.1",
    revision = "2ac5ae1c3291a8607a2d6c423b9a0337cef45f2b",
    remotePath = "taew2_1.safetensors",
    modelType = ModelType.SD_TAE,
    sizeBytes = 22_642_902L,
    sha256 = "04766eac0221b5390b985ae3fdcca652cbb4b1e8b82b28ea7ff89dfad1b1a93f",
    licenseLabel = "MIT",
    sdCompatProfiles = "lingbot_video:dense_1.3b,wan2.1",
    downloadUrlOverride = "https://raw.githubusercontent.com/madebyollin/taehv/a1c8e6a2ba77b91f284ef98935ec5bd21a41d786/safetensors/taew2_1.safetensors"
)

private val LINGBOT_WAN21_VAE = SdCuratedBundleFile(
    id = "lingbot-wan21-vae",
    repoId = "Comfy-Org/Wan-2.1",
    revision = "d6258323e18f14c60d37899da97ca555f3118259",
    remotePath = "split_files/vae/wan_2.1_vae.safetensors",
    modelType = ModelType.SD_VAE,
    sizeBytes = 253_815_318L,
    sha256 = "2fc39d31359a4b0a64f55876d8ff7fa8d780956ae2cb13463b0223e15148976b",
    licenseLabel = "Apache-2.0",
    sdCompatProfiles = "lingbot_video:dense_1.3b,wan2.1"
)

private val QWEN_IMAGE_21_DIFFUSION_Q4 = SdCuratedBundleFile(
    id = "qwen-image-21-diffusion-q4",
    repoId = "leejet/Qwen-Image-2.1-GGUF",
    remotePath = "qwen_image_2.1-Q4_K.gguf",
    modelType = ModelType.SD_DIFFUSION,
    sizeBytes = 4_197_494_816L,
    sha256 = "29f9c83c249ff0292fb2943fceddfa2319b446601866c82a4f8be062abea72c2",
    licenseLabel = "Qwen Research License",
    sdCapabilities = buildSdCapabilities(SD_CAPABILITY_TXT2IMG, SD_CAPABILITY_IMG2IMG),
    sdFamily = "qwen_image",
    sdVariant = "2.1",
    // Compatibility tokens are family:variant. Keep the wire role separate
    // from this selector token so all four files are offered together.
    sdCompatProfiles = "qwen_image:2.1",
    componentRole = "diffusion"
)

private val QWEN_IMAGE_21_TEXT_Q4 = SdCuratedBundleFile(
    id = "qwen-image-21-text-q4",
    repoId = "Qwen/Qwen3-VL-8B-Instruct-GGUF",
    // The repository currently publishes this file at main. The size is kept
    // approximate because Hugging Face may replace the Xet object without
    // changing the human-facing quantization label.
    remotePath = "Qwen3VL-8B-Instruct-Q4_K_M.gguf",
    modelType = ModelType.SD_LLM,
    sizeBytes = 5_027_784_800L,
    sha256 = "67d1659bfe71b89d50b45a4ad1a9e5b997e5bb16ce5da66a6a6167abd569e9e2",
    licenseLabel = "Apache-2.0",
    sizeIsApproximate = true,
    sdFamily = "qwen_image",
    sdVariant = "2.1",
    sdCompatProfiles = "qwen_image:2.1",
    componentRole = "llm"
)

private val QWEN_IMAGE_21_VISION_Q8 = SdCuratedBundleFile(
    id = "qwen-image-21-vision-q8",
    repoId = "Qwen/Qwen3-VL-8B-Instruct-GGUF",
    remotePath = "mmproj-Qwen3VL-8B-Instruct-Q8_0.gguf",
    modelType = ModelType.MMPROJ,
    sizeBytes = 752_289_728L,
    sha256 = "c6ba85508d82f42590e6eb77d5340369ab6fecf107a7561d809523d8aa5f3bfd",
    licenseLabel = "Apache-2.0",
    isVision = true,
    sdFamily = "qwen_image",
    sdVariant = "2.1",
    sdCompatProfiles = "qwen_image:2.1",
    componentRole = "llm_vision"
)

/** Official Qwen projector variant preferred for new Qwen Image 2.1 installs. */
private val QWEN_IMAGE_21_VISION_F16 = SdCuratedBundleFile(
    id = "qwen-image-21-vision-f16",
    repoId = "Qwen/Qwen3-VL-8B-Instruct-GGUF",
    revision = "00e7d63528e65d7b64e80e1293a8360b4af6a594",
    remotePath = "mmproj-Qwen3VL-8B-Instruct-F16.gguf",
    modelType = ModelType.MMPROJ,
    sizeBytes = 1_159_029_824L,
    sha256 = "ca524100ebf825c9a870db1c580d03879e0da0ab2541697e2458e64891cf9d38",
    licenseLabel = "Apache-2.0",
    sizeIsApproximate = true,
    isVision = true,
    sdFamily = "qwen_image",
    sdVariant = "2.1",
    sdCompatProfiles = "qwen_image:2.1",
    componentRole = "llm_vision"
)

private val QWEN_IMAGE_21_TURBO_Q4 = SdCuratedBundleFile(
    id = "qwen-image-21-turbo-q4",
    repoId = "unsloth/Qwen-Image-2.1-Turbo-GGUF",
    remotePath = "qwen-image-2.1-turbo-Q4_K_M.gguf",
    modelType = ModelType.SD_DIFFUSION,
    sizeBytes = 4_199_565_120L,
    sha256 = "8940e8b522af886e0c0f5afddf720e82dd223cb9a43580b5f61c4d740452ac20",
    licenseLabel = "Qwen Research License",
    sdCapabilities = buildSdCapabilities(SD_CAPABILITY_TXT2IMG, SD_CAPABILITY_IMG2IMG),
    sdFamily = "qwen_image",
    sdVariant = "2.1",
    sdCompatProfiles = "qwen_image:2.1",
    componentRole = "diffusion"
)

private val LCM_LORA_SD15 = SdCuratedBundleFile(
    id = "lcm-lora-sd15",
    repoId = "latent-consistency/lcm-lora-sdv1-5",
    remotePath = "pytorch_lora_weights.safetensors",
    modelType = ModelType.SD_LORA,
    sizeBytes = 134_621_556L,
    sha256 = "8f90d840e075ff588a58e22c6586e2ae9a6f7922996ee6649a7f01072333afe4",
    licenseLabel = "OpenRAIL++",
    sdFamily = "checkpoint",
    sdVariant = "sd1",
    sdCompatProfiles = "checkpoint:sd1"
)

/** The former curated Q8 filename remains verifiable and usable by installed rows. */
private val SD_CURATED_COMPATIBILITY_FILES = listOf(QWEN_IMAGE_21_VISION_Q8)

private val QWEN_IMAGE_21_VAE = SdCuratedBundleFile(
    id = "qwen-image-21-vae",
    repoId = "Comfy-Org/Qwen-Image-2.1",
    remotePath = "vae/qwen_image_2.1_vae_bf16.safetensors",
    modelType = ModelType.SD_VAE,
    sizeBytes = 675_509_688L,
    sha256 = "bb21f7473051e1ac368515dd3f2e15cd44d7a11748ee8823e1ddca3e4876b7c9",
    licenseLabel = "Qwen Research License",
    sdFamily = "qwen_image",
    sdVariant = "2.1",
    sdCompatProfiles = "qwen_image:2.1",
    componentRole = "vae"
)

private val REALESRGAN_PHOTO_2X = SdCuratedBundleFile(
    id = "realesrgan-photo-2x",
    repoId = "leonelhs/realesrgan",
    remotePath = "RealESRGAN_x2plus.pth",
    modelType = ModelType.SD_UPSCALER,
    sizeBytes = 67_061_725L,
    sha256 = "49fafd45f8fd7aa8d31ab2a22d14d91b536c34494a5cfe31eb5d89c2fa266abb",
    licenseLabel = "MIT",
    sdCompatProfiles = "upscaler"
)

private val REALESRGAN_PHOTO_4X = SdCuratedBundleFile(
    id = "realesrgan-photo-4x",
    repoId = "leonelhs/realesrgan",
    remotePath = "RealESRGAN_x4plus.pth",
    modelType = ModelType.SD_UPSCALER,
    sizeBytes = 67_040_989L,
    sha256 = "4fa0d38905f75ac06eb49a7951b426670021be3018265fd191d2125df9d682f1",
    licenseLabel = "MIT",
    sdCompatProfiles = "upscaler"
)

private val REALESRGAN_ANIME_4X = SdCuratedBundleFile(
    id = "realesrgan-anime-4x",
    repoId = "amd/realesrgan-x4plus-anime-6b",
    remotePath = "RealESRGAN_x4plus_anime_6B.pth",
    modelType = ModelType.SD_UPSCALER,
    sizeBytes = 17_938_799L,
    sha256 = "f872d837d3c90ed2e05227bed711af5671a6fd1c9f7d7e91c911a61f155e99da",
    licenseLabel = "BSD-3-Clause",
    sdCompatProfiles = "upscaler"
)

object SdCuratedBundleCatalog {
    /** Smallest curated txt2img checkpoint, shared with the cross-family ADT starter bundle. */
    val smallestCheckpointFile: SdCuratedBundleFile get() = SD15_Q4

    val bundles: List<SdCuratedBundle> = listOf(
        SdCuratedBundle(
            id = "ipa-starter",
            titleRes = R.string.sd_bundle_ipa_title,
            descriptionRes = R.string.sd_bundle_ipa_desc,
            installPrefix = "IPA-Starter",
            files = listOf(SD15_Q4, IP_ADAPTER_SD15, CLIP_VISION_SD15)
        ),
        SdCuratedBundle(
            id = "low-end",
            titleRes = R.string.sd_bundle_low_title,
            descriptionRes = R.string.sd_bundle_low_desc,
            installPrefix = "Low-End",
            files = listOf(SD15_Q4)
        ),
        SdCuratedBundle(
            id = "midrange",
            titleRes = R.string.sd_bundle_medium_title,
            descriptionRes = R.string.sd_bundle_medium_desc,
            installPrefix = "Midrange",
            files = listOf(SDXL_TURBO_Q4)
        ),
        SdCuratedBundle(
            id = "high-end",
            titleRes = R.string.sd_bundle_high_title,
            descriptionRes = R.string.sd_bundle_high_desc,
            installPrefix = "High-End",
            files = listOf(FLUX_SCHNELL_Q4, FLUX_CLIP_L, FLUX_T5_Q4, FLUX_VAE)
        ),
        SdCuratedBundle(
            id = "distributed",
            titleRes = R.string.sd_bundle_distributed_title,
            descriptionRes = R.string.sd_bundle_distributed_desc,
            installPrefix = "Distributed",
            files = listOf(FLUX_SCHNELL_Q6, FLUX_CLIP_L, FLUX_T5_Q4, FLUX_VAE)
        ),
        SdCuratedBundle(
            id = "local-video",
            titleRes = R.string.sd_bundle_video_title,
            descriptionRes = R.string.sd_bundle_video_desc,
            installPrefix = "Local-Video",
            files = listOf(WAN22_Q4, WAN22_UMT5_Q4, WAN22_VAE)
        ),
        SdCuratedBundle(
            id = "lingbot-phone",
            titleRes = R.string.sd_bundle_lingbot_phone_title,
            descriptionRes = R.string.sd_bundle_lingbot_phone_desc,
            installPrefix = "LingBot-Phone",
            files = listOf(LINGBOT_DENSE_13B, LINGBOT_QWEN3_VL_4B_Q4, LINGBOT_TAEW21, LINGBOT_WAN21_VAE)
        ),
        SdCuratedBundle(
            id = "qwen-image-21-q4-vision",
            titleRes = R.string.sd_bundle_qwen_image_21_title,
            descriptionRes = R.string.sd_bundle_qwen_image_21_desc,
            installPrefix = "Qwen-Image-2.1-Q4",
            files = listOf(
                QWEN_IMAGE_21_DIFFUSION_Q4,
                QWEN_IMAGE_21_TEXT_Q4,
                QWEN_IMAGE_21_VISION_F16,
                QWEN_IMAGE_21_VAE
            ),
            commandContract = SdCommandContract(
                requiredFlags = setOf("--diffusion-model", "--llm", "--llm_vision", "--vae"),
                optionalFlags = setOf("--offload-to-cpu"),
                supportsCpuOffload = true,
            )
        ),
        SdCuratedBundle(
            id = "qwen-image-21-turbo",
            titleRes = R.string.sd_bundle_qwen_image_21_turbo_title,
            descriptionRes = R.string.sd_bundle_qwen_image_21_turbo_desc,
            installPrefix = "Qwen-Image-2.1-Turbo",
            // Encoder, projector and VAE are the base bundle's entries: the SHA fallback in
            // installedSdCuratedModel reuses them, so only the Turbo diffusion file is new.
            files = listOf(
                QWEN_IMAGE_21_TURBO_Q4,
                QWEN_IMAGE_21_TEXT_Q4,
                QWEN_IMAGE_21_VISION_F16,
                QWEN_IMAGE_21_VAE
            ),
            commandContract = SdCommandContract(
                requiredFlags = setOf("--diffusion-model", "--llm", "--llm_vision", "--vae", "--sigmas"),
                optionalFlags = setOf("--offload-to-cpu"),
                supportsCpuOffload = true,
            )
        ),
        SdCuratedBundle(
            id = "sd15-lcm",
            titleRes = R.string.sd_bundle_sd15_lcm_title,
            descriptionRes = R.string.sd_bundle_sd15_lcm_desc,
            installPrefix = "SD15-LCM",
            files = listOf(SD15_Q4, LCM_LORA_SD15)
        ),
        SdCuratedBundle(
            id = "photo-upscale-2x",
            titleRes = R.string.sd_bundle_upscale_photo_2x_title,
            descriptionRes = R.string.sd_bundle_upscale_photo_2x_desc,
            installPrefix = "Photo-2x",
            files = listOf(REALESRGAN_PHOTO_2X)
        ),
        SdCuratedBundle(
            id = "photo-upscale-4x",
            titleRes = R.string.sd_bundle_upscale_photo_4x_title,
            descriptionRes = R.string.sd_bundle_upscale_photo_4x_desc,
            installPrefix = "Photo-4x",
            files = listOf(REALESRGAN_PHOTO_4X)
        ),
        SdCuratedBundle(
            id = "anime-upscale-4x",
            titleRes = R.string.sd_bundle_upscale_anime_title,
            descriptionRes = R.string.sd_bundle_upscale_anime_desc,
            installPrefix = "Anime-4x",
            files = listOf(REALESRGAN_ANIME_4X)
        )
    ) + SdWorkflowPresetCatalog.bundles

    fun byId(id: String): SdCuratedBundle? = bundles.firstOrNull { it.id == id }

    /**
     * Every curated bundle that ships the file installed under [filename]. Bundles that share one
     * payload (Low-End, SD 1.5 Fast and the IP-Adapter starter all pin `sd15-q4`) are matched by
     * file id, so a deduplicated install is attributed to all of them. Catalog order.
     */
    fun bundlesForLocalFilename(filename: String): List<SdCuratedBundle> {
        val fileId = fileForLocalFilename(filename)?.id ?: return emptyList()
        return bundles.filter { bundle -> bundle.files.any { it.id == fileId } }
    }

    fun fileForLocalFilename(filename: String): SdCuratedBundleFile? =
        bundles.firstNotNullOfOrNull { bundle ->
            bundle.files.firstOrNull { file ->
                file.localFilename(bundle.installPrefix) == filename
            }
        } ?: SD_CURATED_COMPATIBILITY_FILES.firstOrNull { file ->
            val qwenBundle = byId("qwen-image-21-q4-vision") ?: return@firstOrNull false
            file.localFilename(qwenBundle.installPrefix) == filename
        }
}

fun curatedBundleFilename(prefix: String, sourceFilename: String): String {
    val normalizedPrefix = prefix
        .trim()
        .replace(Regex("[^A-Za-z0-9._-]+"), "-")
        .trim('-', '_', '.')
        .ifBlank { "Bundle" }
    val normalizedSource = sourceFilename
        .trim()
        .replace(Regex("[^A-Za-z0-9._-]+"), "-")
        .trim('-', '_', '.')
        .ifBlank { "model.bin" }
    return ModelLibraryManager.canonicalFilename("$normalizedPrefix-$normalizedSource")
}

fun SdCuratedBundleFile.isInstalledForBundle(
    bundle: SdCuratedBundle,
    installedModels: List<com.example.llamadroid.data.db.ModelEntity>
): Boolean = installedSdCuratedModel(bundle, installedModels) != null

/**
 * Resolve an installed curated payload by its pinned SHA identity. This lets workflow bundles
 * reuse a model already downloaded by another curated bundle instead of storing a second copy.
 * Every candidate filename belongs to the verified curated catalog; the download service checks
 * that catalog entry's SHA before registration.
 */
fun SdCuratedBundleFile.installedSdCuratedModel(
    bundle: SdCuratedBundle,
    installedModels: List<com.example.llamadroid.data.db.ModelEntity>
): com.example.llamadroid.data.db.ModelEntity? {
    val expectedFilename = localFilename(bundle.installPrefix)
    val usable: (com.example.llamadroid.data.db.ModelEntity) -> Boolean = { model ->
        val installedFile = File(model.path)
        model.type == modelType &&
            installedFile.isFile &&
            (sizeIsApproximate || installedFile.length() == sizeBytes)
    }
    return installedModels.firstOrNull { model ->
        model.filename == expectedFilename && usable(model)
    } ?: installedModels.firstOrNull { model ->
        usable(model) && SdCuratedBundleCatalog.fileForLocalFilename(model.filename)
            ?.sha256
            ?.equals(sha256, ignoreCase = true) == true
    } ?: compatibleInstalledProjector(installedModels)
}

/**
 * A vision-projector entry (Q8 or F16) is satisfied by any installed projector that is family
 * compatible, so a Q8 file already installed does not make the F16 entry look missing.
 */
private fun SdCuratedBundleFile.compatibleInstalledProjector(
    installedModels: List<com.example.llamadroid.data.db.ModelEntity>
): com.example.llamadroid.data.db.ModelEntity? {
    if (componentRole != "llm_vision") return null
    val family = com.example.llamadroid.sd.SdModelFamily.fromStoredValue(sdFamily) ?: return null
    return installedModels.firstOrNull { model ->
        (model.type == ModelType.MMPROJ || model.type == ModelType.VISION_PROJECTOR) &&
            File(model.path).isFile &&
            model.matchesSdFamily(family, sdVariant)
    }
}

internal fun verifySdCuratedFilePayload(
    file: SdCuratedBundleFile,
    downloadedFile: File
) {
    require(downloadedFile.isFile) {
        "Curated bundle file is missing: ${downloadedFile.name}"
    }
    if (!file.sizeIsApproximate) {
        require(downloadedFile.length() == file.sizeBytes) {
            "Curated bundle size mismatch for ${downloadedFile.name}: " +
                "expected ${file.sizeBytes}, found ${downloadedFile.length()}"
        }
    }
    val actualSha256 = downloadedFile.inputStream().buffered().use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var count = input.read(buffer)
        while (count >= 0) {
            if (count > 0) digest.update(buffer, 0, count)
            count = input.read(buffer)
        }
        digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }
    require(actualSha256 == file.sha256.lowercase(Locale.US)) {
        "Curated bundle checksum mismatch for ${downloadedFile.name}"
    }
}

private data class SdCuratedHashCacheKey(
    val path: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val expectedSha256: String
)

/**
 * Hash verification is deliberately cached by file identity.  The workflow gate
 * can therefore remain a cheap UI-thread check while a caller verifies payloads
 * on Dispatchers.IO before launch.
 */
private val verifiedSdCuratedPayloads = ConcurrentHashMap.newKeySet<SdCuratedHashCacheKey>()

internal fun isSdCuratedFilePayloadHashVerified(
    file: SdCuratedBundleFile,
    payload: File
): Boolean = payload.isFile && verifiedSdCuratedPayloads.contains(
    SdCuratedHashCacheKey(
        path = payload.absolutePath,
        sizeBytes = payload.length(),
        lastModified = payload.lastModified(),
        expectedSha256 = file.sha256.lowercase(Locale.US)
    )
)

/** Verify once and remember the result for the current file identity. */
internal fun verifySdCuratedFilePayloadCached(
    file: SdCuratedBundleFile,
    payload: File
) {
    val key = SdCuratedHashCacheKey(
        path = payload.absolutePath,
        sizeBytes = payload.length(),
        lastModified = payload.lastModified(),
        expectedSha256 = file.sha256.lowercase(Locale.US)
    )
    if (verifiedSdCuratedPayloads.contains(key)) return
    verifySdCuratedFilePayload(file, payload)
    verifiedSdCuratedPayloads += key
}

/** Returns true when [localFilename] belongs to a curated bundle and was verified. */
fun verifySdCuratedDownload(localFilename: String, downloadedFile: File): Boolean {
    val file = SdCuratedBundleCatalog.fileForLocalFilename(localFilename) ?: return false
    try {
        verifySdCuratedFilePayloadCached(file, downloadedFile)
    } catch (error: Throwable) {
        downloadedFile.delete()
        throw error
    }
    return true
}

fun startSdCuratedBundleFileDownload(
    context: Context,
    repository: ModelRepository,
    bundle: SdCuratedBundle,
    file: SdCuratedBundleFile
): SdCuratedDownloadHandle {
    val modelDir = repository.getModelDir(file.modelType).apply { mkdirs() }
    val localFilename = ModelLibraryManager.canonicalFilename(
        file.localFilename(bundle.installPrefix)
    )
    val destination = File(modelDir, localFilename)
    val progressKey = buildDownloadTaskId(file.repoId, localFilename, file.modelType)

    DownloadProgressHolder.updateProgress(progressKey, localFilename, 0f)
    PendingDownloadHolder.addPending(
        downloadId = progressKey,
        filename = localFilename,
        repoId = file.repoId,
        progressKey = progressKey,
        type = file.modelType,
        destPath = destination.absolutePath,
        isVision = file.isVision,
        sdCapabilities = file.sdCapabilities,
        sdFamily = file.sdFamily,
        sdVariant = file.sdVariant,
        sdCompatProfiles = file.sdCompatProfiles,
        classificationSource = com.example.llamadroid.data.model.library.ModelClassificationSource.CATALOG.storedValue
    )
    DownloadService.startDownload(
        context = context,
        url = file.transferUrl(),
        destPath = destination.absolutePath,
        filename = localFilename,
        downloadId = progressKey
    )
    return SdCuratedDownloadHandle(
        progressKey = progressKey,
        filename = localFilename,
        type = file.modelType
    )
}

fun expectedSdCuratedDownloadHandle(
    bundle: SdCuratedBundle,
    file: SdCuratedBundleFile
): SdCuratedDownloadHandle {
    val filename = file.localFilename(bundle.installPrefix)
    return SdCuratedDownloadHandle(
        progressKey = buildDownloadTaskId(file.repoId, filename, file.modelType),
        filename = filename,
        type = file.modelType
    )
}

private fun String.urlPathSegment(): String =
    URLEncoder.encode(this, StandardCharsets.UTF_8.name()).replace("+", "%20")

internal fun ModelType.curatedLabel(): String =
    name.lowercase(Locale.US).replace('_', ' ')
