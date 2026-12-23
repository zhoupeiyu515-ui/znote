package app.znote.data

import app.znote.theme.MotionLevel
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 动效档位判定（纯函数 → JVM 可测）—— `SPEC-ui.md` §3.6 与设计稿 09。
 */
class MotionLevelTest {

    @Test
    fun `默认状态为 FULL`() {
        assertEquals(
            MotionLevel.FULL,
            motionLevelOf(uiMotion = true, reduceMotion = false, systemScale = 1f),
        )
    }

    @Test
    fun `应用内减弱动效开为 REDUCED`() {
        assertEquals(
            MotionLevel.REDUCED,
            motionLevelOf(uiMotion = true, reduceMotion = true, systemScale = 1f),
        )
    }

    @Test
    fun `系统动画关闭也为 REDUCED`() {
        assertEquals(
            MotionLevel.REDUCED,
            motionLevelOf(uiMotion = true, reduceMotion = false, systemScale = 0f),
        )
    }

    @Test
    fun `界面动效关为 OFF`() {
        assertEquals(
            MotionLevel.OFF,
            motionLevelOf(uiMotion = false, reduceMotion = false, systemScale = 1f),
        )
    }

    @Test
    fun `界面动效关优先于减弱动效`() {
        assertEquals(
            MotionLevel.OFF,
            motionLevelOf(uiMotion = false, reduceMotion = true, systemScale = 1f),
        )
    }
}
