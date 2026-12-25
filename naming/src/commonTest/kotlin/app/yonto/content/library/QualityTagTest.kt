package app.yonto.content.library

import app.yonto.content.VideoRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class QualityTagTest {

    @Test
    fun `a word that is also a tag is left out when asked not to read it as one`() {
        assertEquals(360, QualityTag.heightOf("Dash Cam"))
        assertEquals(null, QualityTag.heightOf("Dash Cam", ambiguous = false))
        assertEquals(480, QualityTag.heightOf("Mr. SD"))
        assertEquals(null, QualityTag.heightOf("Mr. SD", ambiguous = false))
        assertEquals(1080, QualityTag.heightOf("Dash Cam 1080p", ambiguous = false))
        assertEquals(720, QualityTag.heightOf("Rocky HD", ambiguous = false))
        assertEquals(360, QualityTag.heightOf("枪版", ambiguous = false))
    }

    @Test
    fun `a label claims a height`() {
        assertEquals(2160, QualityTag.heightOf("4K"))
        assertEquals(2160, QualityTag.heightOf("UHD 杜比视界"))
        assertEquals(4320, QualityTag.heightOf("8K"))
        assertEquals(1080, QualityTag.heightOf("1080p"))
        assertEquals(1080, QualityTag.heightOf("蓝光"))
        assertEquals(1080, QualityTag.heightOf("超清"))
        assertEquals(720, QualityTag.heightOf("高清"))
        assertEquals(720, QualityTag.heightOf("HD"))
        assertEquals(480, QualityTag.heightOf("标清"))
        assertEquals(360, QualityTag.heightOf("枪版"))
    }

    @Test
    fun `a tag reads the same in Traditional characters`() {
        listOf("藍光" to "蓝光", "原盤" to "原盘", "標清" to "标清", "槍版" to "枪版", "搶先" to "抢先").forEach { (traditional, simplified) ->
            assertEquals(QualityTag.heightOf(simplified), QualityTag.heightOf(traditional), traditional)
        }
        assertEquals(VideoRange.DOLBY_VISION, VideoRangeTag.of("沙丘 杜比視界.mkv"))
    }

    @Test
    fun `the largest claim wins and full HD is not read as HD`() {
        assertEquals(1080, QualityTag.heightOf("全高清"))
        assertEquals(1080, QualityTag.heightOf("HD 1080p"))
        assertEquals(2160, QualityTag.heightOf("流浪地球 蓝光 4K"))
    }

    @Test
    fun `a tag is found beside Chinese and wide characters`() {
        assertEquals(2160, QualityTag.heightOf("４Ｋ"))
        assertEquals(2160, QualityTag.heightOf("流浪地球4K国语"))
    }

    @Test
    fun `a tag is a whole token and not a piece of a word`() {
        assertNull(QualityTag.heightOf("Hits"))
        assertNull(QualityTag.heightOf("Shd"))
        assertNull(QualityTag.heightOf("Tsubasa"))
        assertNull(QualityTag.heightOf("1080px"))
    }

    @Test
    fun `no claim is none`() {
        assertNull(QualityTag.heightOf(""))
        assertNull(QualityTag.heightOf("国语"))
        assertNull(QualityTag.heightOf("线路1"))
    }
}
