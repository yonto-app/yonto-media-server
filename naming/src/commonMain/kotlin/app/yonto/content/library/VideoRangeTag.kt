package app.yonto.content.library

import app.yonto.content.VideoRange

/**
 * The dynamic range a video file's name says its picture has (`2160p.DV.HDR10`, `杜比视界`), or null where it says none.
 * A claim only, as [QualityTag]'s are: a file named HDR10 is believed until something reads the file.
 */
object VideoRangeTag {
    fun of(fileName: String): VideoRange? {
        val name = tagText(fileName)
        val hdr = HDR10_PLUS.any(name::hasToken) || HDR10.any(name::hasToken) || name.hasToken("hlg")
        return when {
            DOLBY_VISION.any(name::hasToken) || DOLBY_VISION_CJK.any { it in name } -> VideoRange.DOLBY_VISION
            // DV is also a camcorder's tape, so it counts only beside another sign of a 4K HDR copy.
            name.hasToken("dv") && (hdr || (QualityTag.heightOf(fileName, ambiguous = false) ?: 0) >= UHD_HEIGHT) -> VideoRange.DOLBY_VISION
            HDR10_PLUS.any(name::hasToken) -> VideoRange.HDR10_PLUS
            HDR10.any(name::hasToken) -> VideoRange.HDR10
            name.hasToken("hlg") -> VideoRange.HLG
            else -> null
        }
    }

    private const val UHD_HEIGHT = 2160
    private val DOLBY_VISION = listOf("dovi", "dolbyvision", "dolby vision", "dolby.vision")
    private val DOLBY_VISION_CJK = listOf("杜比视界", "杜比視界")
    private val HDR10_PLUS = listOf("hdr10+", "hdr10plus")
    private val HDR10 = listOf("hdr10", "hdr")
}
