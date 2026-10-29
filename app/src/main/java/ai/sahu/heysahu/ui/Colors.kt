package ai.sahu.heysahu.ui

import ai.sahu.heysahu.core.SahuState
import androidx.compose.ui.graphics.Color

// Sampled from design/home-mockup.png.
internal val Bg = Color(0xFF0B1117)
internal val NavBg = Color(0xFF0E1419)
internal val CardBg = Color(0xFF131A20)
internal val CardOutline = Color(0xFF222A31)
internal val Cyan = Color(0xFF5EE3F9)
internal val Amber = Color(0xFFF2CB86)
internal val TextPrimary = Color(0xFFF4F6F8)
internal val TextSecondary = Color(0xFFA3ABB3)
internal val TextDim = Color(0xFF6F7780)

// Per-state glow colors. Idle is cyan-white, like the mockup's floor light.
internal val IdleGlow = Color(0xFFA8F1FF)
internal val Blue = Color(0xFF85B7EB)
internal val Violet = Color(0xFFAFA9EC)
internal val Coral = Color(0xFFF0997B)
internal val Red = Color(0xFFE5676A)

internal val SahuState.glowColor: Color
    get() = when (this) {
        SahuState.Idle -> IdleGlow
        SahuState.Listening -> Blue
        SahuState.Thinking -> Violet
        is SahuState.Speaking -> Coral
        is SahuState.Error -> Red
    }
