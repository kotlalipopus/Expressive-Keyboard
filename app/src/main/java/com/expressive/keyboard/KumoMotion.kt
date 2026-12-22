package com.expressive.keyboard

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI

// All life-loop frequency multipliers are multiples of 1/20. End the loop
// only after they have all completed a whole number of periods.
internal const val KUMO_LIFE_CYCLE_MILLIS = 4_600 * 20
internal val KUMO_LIFE_END_PHASE = (2 * PI * 20).toFloat()

internal data class KumoBuddyBounds(
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float
) {
    val bottomEnd: Offset get() = Offset(maxX, maxY)

    fun clamp(position: Offset): Offset = Offset(
        position.x.coerceIn(minX, maxX),
        position.y.coerceIn(minY, maxY)
    )
}

internal fun kumoBuddyBounds(
    width: Float,
    height: Float,
    buddySize: Float,
    edge: Float,
    topInset: Float,
    bottomInset: Float
): KumoBuddyBounds {
    val fitX = (width - buddySize).coerceAtLeast(0f)
    val fitY = (height - buddySize).coerceAtLeast(0f)
    val side = edge.coerceIn(0f, fitX / 2f)
    val top = topInset.coerceIn(0f, fitY)
    return KumoBuddyBounds(side, fitX - side, top, (fitY - bottomInset).coerceIn(top, fitY))
}

internal fun kumoHeroCenterY(windowHeight: Float, diameter: Float, topSafe: Float, desired: Float): Float {
    val radius = (diameter / 2f).coerceIn(0f, windowHeight / 2f)
    val bottom = windowHeight - radius
    return desired.coerceIn((topSafe + radius).coerceAtMost(bottom), bottom)
}

// A pointer behind the hero's graphicsLayer is reported in scaled local coordinates.
internal fun kumoScreenDrag(localDelta: Offset, layerScale: Float): Offset = localDelta * layerScale

internal fun kumoDragAfterSlop(displacement: Offset, touchSlop: Float): Offset? {
    val distance = displacement.getDistance()
    if (distance <= touchSlop) return null
    return displacement * ((distance - touchSlop) / distance)
}
