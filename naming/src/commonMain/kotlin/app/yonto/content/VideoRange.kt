package app.yonto.content

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class VideoRange {
    @SerialName("sdr") SDR,
    @SerialName("hdr10") HDR10,
    @SerialName("hdr10plus") HDR10_PLUS,
    @SerialName("hlg") HLG,
    @SerialName("dolbyVision") DOLBY_VISION,
}
