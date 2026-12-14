package com.example.llamadroid.service

import androidx.annotation.StringRes
import com.example.llamadroid.R

/**
 * Stage text for video/image progress snapshots that carry no ETA yet, so the UI shows what the
 * native process is doing instead of a generic "Starting, calculating ETA".
 * Returns null for phases that should show a percentage (diffusion) instead.
 */
@StringRes
internal fun sdStageStatusResId(phase: SdProgressPhase, video: Boolean): Int? = when (phase) {
    SdProgressPhase.INSPECTING_MODEL -> R.string.gen_status_inspecting_model
    SdProgressPhase.PREPARING -> R.string.gen_status_preparing
    SdProgressPhase.LOADING_MODEL -> R.string.gen_status_loading_model
    SdProgressPhase.LOADING_VAE -> R.string.gen_status_loading_vae
    SdProgressPhase.LOADING_TEXT_ENCODERS -> R.string.gen_status_loading_text_encoders
    SdProgressPhase.LOADING_LORAS -> R.string.gen_status_loading_loras
    SdProgressPhase.VAE_ENCODING -> R.string.gen_status_vae_encoding
    SdProgressPhase.CONDITIONING -> R.string.gen_status_conditioning
    SdProgressPhase.DIFFUSION -> null
    SdProgressPhase.VAE_DECODING -> if (video) R.string.video_gen_status_decoding else R.string.gen_status_vae_decoding
    SdProgressPhase.COMPOSITING -> R.string.gen_status_compositing
    SdProgressPhase.SAVING -> R.string.gen_status_saving
}
