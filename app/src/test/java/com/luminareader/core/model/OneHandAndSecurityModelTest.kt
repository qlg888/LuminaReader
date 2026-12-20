package com.luminareader.core.model

import com.luminareader.core.security.SecretCipher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OneHandAndSecurityModelTest {

    @Test
    fun oneHandSettingsNormalizationClampsAllBounds() {
        val extreme = OneHandControllerSettings(
            opacity = 0.01f,
            sizeDp = 12,
            spacingDp = 99,
            guardPaddingDp = 80,
            holdMs = 10,
            repeatMs = 999,
            portraitX = 2.5f,
            portraitY = -0.3f,
        ).normalized()

        assertEquals(0.20f, extreme.opacity, 0.001f)
        assertEquals(48, extreme.sizeDp)
        assertEquals(48, extreme.spacingDp)
        assertEquals(44, extreme.guardPaddingDp)
        assertEquals(80, extreme.holdMs)
        assertEquals(400, extreme.repeatMs)
        assertEquals(1f, extreme.portraitX, 0.001f)
        assertEquals(0f, extreme.portraitY, 0.001f)
    }

    @Test
    fun oneHandVisibilityMatchesOrientationAccurately() {
        val landscapeOnly = OneHandControllerSettings(visibility = OneHandVisibility.LANDSCAPE)
        assertTrue(landscapeOnly.matchesOrientation(isLandscape = true))
        assertFalse(landscapeOnly.matchesOrientation(isLandscape = false))

        val portraitOnly = OneHandControllerSettings(visibility = OneHandVisibility.PORTRAIT)
        assertFalse(portraitOnly.matchesOrientation(isLandscape = true))
        assertTrue(portraitOnly.matchesOrientation(isLandscape = false))

        val both = OneHandControllerSettings(visibility = OneHandVisibility.BOTH)
        assertTrue(both.matchesOrientation(isLandscape = true))
        assertTrue(both.matchesOrientation(isLandscape = false))
    }

    @Test
    fun switchingHandMirrorsCustomEdgePositionToOppositeSide() {
        val right = OneHandControllerSettings(rightHand = true, portraitX = 0.85f)
        val left = right.withRightHand(false)
        assertFalse(left.rightHand)
        assertEquals(0.15f, left.portraitX, 0.001f)
    }

    @Test
    fun secretCipherDetectsEncryptedPrefixAndPassesLegacyPlaintext() {
        assertTrue(SecretCipher.isEncryptedFormat("enc_v1:abc123:def456"))
        assertFalse(SecretCipher.isEncryptedFormat("legacy_plain_pass"))
        assertEquals("legacy_plain_pass", SecretCipher.decrypt("legacy_plain_pass"))
        assertEquals("", SecretCipher.decrypt(""))
    }
}
