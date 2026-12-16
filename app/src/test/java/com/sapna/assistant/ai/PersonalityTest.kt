package com.sapna.assistant.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the three personalities are genuinely distinct characters (Dost /
 * Girlfriend / Normal) and that the caring one keeps its safety boundary.
 * Pure JVM test — no Android dependencies.
 */
class PersonalityTest {

    private val friendly = Personality.character("friendly")
    private val girlfriend = Personality.character("professional")
    private val normal = Personality.character("casual")

    @Test
    fun `all three personalities are distinct`() {
        assertNotEquals(friendly, girlfriend)
        assertNotEquals(girlfriend, normal)
        assertNotEquals(friendly, normal)
    }

    @Test
    fun `none of them is empty`() {
        assertTrue(friendly.length > 80)
        assertTrue(girlfriend.length > 80)
        assertTrue(normal.length > 80)
    }

    @Test
    fun `friendly is the dost character`() {
        assertTrue(friendly.contains("Dost"))
        assertTrue(friendly.contains("yaar"))
    }

    @Test
    fun `girlfriend is affectionate but stays respectful`() {
        assertTrue(girlfriend.contains("Girlfriend"))
        assertTrue(girlfriend.contains("jaan"))
        assertTrue(girlfriend.contains("respectful"))
    }

    @Test
    fun `casual is the neutral normal character`() {
        assertTrue(normal.contains("Normal"))
        assertFalse(normal.contains("Girlfriend"))
    }

    @Test
    fun `unknown personality falls back to friendly`() {
        assertNotEquals(girlfriend, Personality.character("whatever"))
        assertNotEquals(normal, Personality.character(""))
    }
}
