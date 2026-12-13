package dev.jdtech.jellyfin.player.local.mpv

/** The decoder can be selected before MPV has opened the video or reported an active mode. */
data class MpvDecoderState(val hardwareRequested: Boolean, val hardwareActive: Boolean? = null) {
    val hardwareSelected: Boolean
        get() = hardwareActive ?: hardwareRequested
}

internal fun isHardwareDecodingActive(currentHwdec: String?): Boolean? = currentHwdec?.let {
    it != SOFTWARE_DECODING
}

internal fun requestedHwdec(enabled: Boolean, configuredHwdec: String): String =
    when {
        !enabled -> SOFTWARE_DECODING
        configuredHwdec != SOFTWARE_DECODING -> configuredHwdec
        else -> DEFAULT_HARDWARE_DECODING
    }

private const val SOFTWARE_DECODING = "no"
private const val DEFAULT_HARDWARE_DECODING = "mediacodec"
