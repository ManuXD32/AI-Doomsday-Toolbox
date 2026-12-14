package com.example.llamadroid.service

/** Pure helpers deciding when a CPU Wan VAE decode should be tiled automatically (host data: .agents/b7-results.md). */
object SdVaeMemoryEstimate {
    const val VAE_TILING_FLAG = "--vae-tiling"
    private const val BASE_MIB = 2523.0
    private const val MIB_PER_FRAME_PIXEL = 0.002877
    private const val AVAILABLE_FRACTION = 0.6

    /** Rough peak RSS of an untiled Wan decode: 2523 MiB + 0.002877 x frames x W x H. */
    fun untiledWanDecodeMib(frames: Int, width: Int, height: Int): Long {
        val pixels = frames.coerceAtLeast(0).toDouble() * width.coerceAtLeast(0) * height.coerceAtLeast(0)
        return (BASE_MIB + MIB_PER_FRAME_PIXEL * pixels).toLong()
    }

    fun shouldAutoTile(
        vaeTilingOn: Boolean,
        vaeOnCpu: Boolean,
        isWanFamily: Boolean,
        estimateMib: Long,
        availableMib: Long?
    ): Boolean = !vaeTilingOn && vaeOnCpu && isWanFamily && availableMib != null &&
        estimateMib > availableMib * AVAILABLE_FRACTION

    /** Appends `--vae-tiling` once; a no-op when the argv already carries it. */
    fun withTiling(argv: List<String>): List<String> =
        if (VAE_TILING_FLAG in argv) argv else argv + VAE_TILING_FLAG
}
