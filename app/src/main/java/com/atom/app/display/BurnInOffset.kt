package com.atom.app.display

private val X_OFFSETS_DP = listOf(0, 3, 5, 3, 0, -3, -5, -3)
private val Y_OFFSETS_DP = listOf(0, 2, 0, -2)

/** A small, slow positional shift so the display's content doesn't sit at exactly the same spot
 * for hours at a time - same minute-based cycle as `design/atom-display-prototype.html`'s own OLED
 * burn-in protection, reimplemented for Compose. In dp, like the prototype's CSS px: exact physical
 * pixel precision doesn't matter for this, only that the shift is small and keeps moving. */
data class BurnInOffset(val xDp: Int, val yDp: Int)

fun burnInOffsetFor(minuteOfHour: Int): BurnInOffset =
    BurnInOffset(
        xDp = X_OFFSETS_DP[minuteOfHour % X_OFFSETS_DP.size],
        yDp = Y_OFFSETS_DP[minuteOfHour % Y_OFFSETS_DP.size],
    )
