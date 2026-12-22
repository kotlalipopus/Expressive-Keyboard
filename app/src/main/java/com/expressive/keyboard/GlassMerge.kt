package com.expressive.keyboard

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.IntSize
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp

internal val LocalGlassMerge = staticCompositionLocalOf<GlassMerge?> { null }

/** Geometry is local to one keyboard. Previews and outgoing panels cannot leave stale neighbours. */
internal class GlassMerge(private val layer: CoordsHolder) {
    internal class KeyEntry(
        val holder: CoordsHolder,
        val style: KeyStyle,
        val type: KeyType,
        val cornerDp: Float,
        val anim: Animatable<Float, AnimationVector1D>,
        var rect: Rect = Rect.Zero,
        var valid: Boolean = false,
        val neighbours: ArrayList<KeyEntry> = ArrayList(8),
        val neighbourGaps: FloatArray = FloatArray(8),
        var reachPx: Float = 0f
    )

    private val keys = LinkedHashMap<CoordsHolder, KeyEntry>()
    val activeHolders = mutableStateListOf<CoordsHolder>()

    private var geometryDirty = true
    private var cachedRoot: LayoutCoordinates? = null
    private var cachedRootSize: IntSize = IntSize.Zero
    private var cachedDensity: Float = -1f
    private var allPlaced: Boolean = false

    fun register(
        holder: CoordsHolder,
        style: KeyStyle,
        type: KeyType,
        cornerDp: Float,
        anim: Animatable<Float, AnimationVector1D>
    ) {
        keys[holder] = KeyEntry(holder, style, type, cornerDp, anim)
        geometryDirty = true
    }

    fun unregister(holder: CoordsHolder) {
        keys.remove(holder)
        activeHolders.remove(holder)
        geometryDirty = true
    }

    fun invalidateGeometry() {
        geometryDirty = true
    }

    fun markActive(holder: CoordsHolder) {
        if (holder !in keys) return
        if (holder in activeHolders) return
        if (activeHolders.size < 3) activeHolders.add(holder)
    }

    fun markInactive(holder: CoordsHolder) {
        activeHolders.remove(holder)
    }

    internal fun entryFor(holder: CoordsHolder): KeyEntry? = keys[holder]

    internal fun ensureGeometry(density: Float): Boolean {
        val root = layer.coords ?: return false
        if (!root.isAttached) return false
        val rootSize = root.size
        if (!geometryDirty && allPlaced && cachedRoot === root && cachedRootSize == rootSize && cachedDensity == density) {
            return true
        }
        val list = ArrayList<KeyEntry>(keys.size)
        var missing = false
        for (entry in keys.values) {
            val coords = entry.holder.coords
            if (coords == null || !coords.isAttached) {
                entry.valid = false
                missing = true
                continue
            }
            val origin = root.safePositionOf(coords)
            if (origin == null) {
                entry.valid = false
                missing = true
                continue
            }
            val rect = skinKeyRect(Size(coords.size.width.toFloat(), coords.size.height.toFloat()), entry.style, density)
            if (rect.width <= 1f || rect.height <= 1f) {
                entry.valid = false
                continue
            }
            entry.rect = rect.translate(origin)
            entry.reachPx = min(16f * density, entry.rect.minDimension * 0.52f)
            entry.valid = true
            list.add(entry)
        }
        val tmp = ArrayList<Pair<KeyEntry, Float>>(12)
        for (self in list) {
            self.neighbours.clear()
            tmp.clear()
            val r = self.rect
            val reach = self.reachPx
            for (other in list) {
                if (other === self) continue
                if (adjacent(r, other.rect, reach)) {
                    tmp.add(other to gapBetween(r, other.rect))
                }
            }
            if (tmp.size > 1) tmp.sortBy { it.second }
            val count = min(tmp.size, 8)
            for (i in 0 until count) {
                self.neighbours.add(tmp[i].first)
                self.neighbourGaps[i] = tmp[i].second
            }
        }
        cachedRoot = root
        cachedRootSize = rootSize
        cachedDensity = density
        allPlaced = !missing && list.isNotEmpty()
        geometryDirty = false
        return true
    }

    companion object {
        internal fun gapBetween(a: Rect, b: Rect): Float {
            val dx = max(0f, max(b.left - a.right, a.left - b.right))
            val dy = max(0f, max(b.top - a.bottom, a.top - b.bottom))
            return max(dx, dy)
        }

        internal fun adjacent(a: Rect, b: Rect, reach: Float): Boolean {
            val xOverlap = min(a.right, b.right) - max(a.left, b.left)
            val yOverlap = min(a.bottom, b.bottom) - max(a.top, b.top)
            // Avoid corner-only bridges and bridges spanning a large split in the layout.
            return (xOverlap >= min(a.width, b.width) * 0.24f || yOverlap >= min(a.height, b.height) * 0.24f) &&
                gapBetween(a, b) in 0f..reach
        }
    }
}

internal data class GlassMergeShape(val rect: Rect, val style: KeyStyle, val type: KeyType, val cornerDp: Float, val press: Float)

private const val MERGE_SRC = """
uniform float4 key;
uniform float4 near[8];
uniform float nearR[8];
uniform float count;
uniform float radius;
uniform float blend[8];
uniform float3 tint;
uniform float opacity;
uniform float band;
uniform float night;
uniform float press;

float box(float2 p, float4 r, float rad) {
    float2 c = (r.xy + r.zw) * 0.5;
    float2 b = (r.zw - r.xy) * 0.5;
    float2 q = abs(p - c) - b + rad;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - rad;
}

float smin(float a, float b, float s) {
    float h = max(s - abs(a - b), 0.0) / s;
    return min(a, b) - h * h * s * 0.25;
}

float field(float2 p) {
    float own = box(p, key, radius);
    float d = own;
    for (int i = 0; i < 8; i++) {
        if (float(i) < count) d = min(d, smin(own, box(p, near[i], nearR[i]), blend[i]));
    }
    return d;
}

float solid(float2 p) {
    float d = box(p, key, radius);
    for (int i = 0; i < 8; i++) {
        if (float(i) < count) d = min(d, box(p, near[i], nearR[i]));
    }
    return d;
}

half4 main(float2 p) {
    float d = field(p);
    float s = solid(p);
    if (s - d < 0.12) return half4(0.0);
    // 0 внутри самих клавиш, 1 в перемычке между ними
    float between = smoothstep(-1.5, 0.7, s);
    // 1 внутри слипшейся формы, 0 снаружи
    float inside = 1.0 - smoothstep(-0.55, 0.55, d);
    float mask = between * inside;

    // мягкая тень под формой: на светлом фоне без неё перемычку почти не видно
    float shadow = smoothstep(0.0, 1.4, d) * (1.0 - smoothstep(1.4, 3.2, d));
    if (mask <= 0.002) {
        float sh = shadow * 0.10 * (1.0 - night) * press * opacity;
        if (sh > 0.002) return half4(0.0, 0.0, 0.0, sh);
        return half4(0.0);
    }

    // наружная нормаль к границе формы — по ней считаем блик
    float2 n = float2(field(p + float2(0.75, 0.0)) - d, field(p + float2(0.0, 0.75)) - d);
    n = n / max(length(n), 0.0001);

    // яркая кромка чуть внутри свободного края: у самой границы она гаснет, чтобы не было резкой линии
    float r = -d;
    float rim = smoothstep(0.0, 0.5, r) * (1.0 - smoothstep(band * 0.5, band, r));
    rim *= rim;
    float2 light = normalize(float2(-0.55, -0.83));
    float spec = pow(clamp(dot(n, light), 0.0, 1.0), 7.0);
    // верхняя кромка ловит больше света, нижняя остаётся темнее
    float sheen = clamp(-n.y, 0.0, 1.0);
    // у самых краёв клавиш — мягкое «сваривание», чтобы не было видно стыка
    float weld = (1.0 - smoothstep(0.0, 1.8, s)) * between;
    // сверху стекло светлее, книзу темнеет
    float grad = 1.0 - 0.35 * clamp((p.y - key.y) / max(key.w - key.y, 1.0), 0.0, 1.0);

    float fill = mix(0.76, 0.68, night) * grad;
    float a = fill * mask;
    a += mask * rim * (0.10 + 0.15 * sheen + 0.18 * spec);
    a += weld * inside * 0.08;
    // перемычка натекает вместе с нажатием, а не появляется сразу
    a *= smoothstep(0.24, 0.75, press) * opacity;
    a = clamp(a, 0.0, 0.86);

    // на светлом фоне заливка прохладнее и темнее, на тёмном — почти белая
    float3 col = mix(tint, float3(1.0), clamp(rim * 0.55 + spec * 0.13, 0.0, 1.0));
    return half4(col * a, a);
}
"""


@RequiresApi(33)
internal class GlassBridgeRenderer {
    private val shaders = List(3) { runCatching { RuntimeShader(MERGE_SRC) }.getOrNull() }
    private val nearValues = FloatArray(8 * 4)
    private val nearRadii = FloatArray(8)
    private val blend = FloatArray(8)

    fun draw(scope: DrawScope, shapes: List<GlassMergeShape>, background: Color) = with(scope) {
        val dark = background.luminance() < 0.45f
        var slot = 0
        for (self in shapes) {
            if (self.press <= 0.24f) continue
            val shader = shaders.getOrNull(slot++) ?: break
            val r = self.rect
            val reach = min(16.dp.toPx(), r.minDimension * 0.52f)
            val neighbours = shapes.asSequence().filter {
                it !== self && GlassMerge.adjacent(r, it.rect, reach)
            }.sortedBy { GlassMerge.gapBetween(r, it.rect) }.take(8).toList()
            if (neighbours.isEmpty()) continue
            val press = self.press
            neighbours.forEachIndexed { i, shape ->
                val nr = shape.rect
                nearValues[i * 4] = nr.left
                nearValues[i * 4 + 1] = nr.top
                nearValues[i * 4 + 2] = nr.right
                nearValues[i * 4 + 3] = nr.bottom
                nearRadii[i] = radius(shape, density)
                val gap = GlassMerge.gapBetween(r, nr)
                val shoulder = min(14.dp.toPx(), min(r.minDimension, nr.minDimension) * 0.43f)
                blend[i] = ((2f * gap + shoulder) * press).coerceAtLeast(0.5f)
            }
            val g = self.style.glass
            val baseFill = self.style.fill?.primary ?: g?.tint ?: Color.White.copy(alpha = if (dark) 0.26f else 0.72f)
            val fill = self.style.pressedFill?.primary?.let { androidx.compose.ui.graphics.lerp(baseFill, it, 0.45f * press) } ?: baseFill
            // Match the composited key rather than painting a disconnected white stripe in dark mode.
            val tint = androidx.compose.ui.graphics.lerp(background, fill.copy(alpha = 1f), fill.alpha * 0.86f)
            shader.setFloatUniform("key", r.left, r.top, r.right, r.bottom)
            shader.setFloatUniform("near", nearValues)
            shader.setFloatUniform("nearR", nearRadii)
            shader.setFloatUniform("blend", blend)
            shader.setFloatUniform("count", neighbours.size.toFloat())
            shader.setFloatUniform("radius", radius(self, density))
            shader.setFloatUniform("band", 1.85.dp.toPx())
            shader.setFloatUniform("night", if (dark) 1f else 0f)
            shader.setFloatUniform("press", press)
            shader.setFloatUniform("tint", tint.red, tint.green, tint.blue)
            shader.setFloatUniform("opacity", g?.opacity ?: 1f)
            val bounds = r.inflate(reach + 5.dp.toPx())
            drawRect(ShaderBrush(shader), bounds.topLeft, bounds.size)
        }
    }

    fun drawCached(scope: DrawScope, merge: GlassMerge, background: Color) = with(scope) {
        if (!merge.ensureGeometry(density)) return
        val dark = background.luminance() < 0.45f
        val bandPx = 1.85.dp.toPx()
        val shoulderCap = 14.dp.toPx()
        val inflateExtra = 5.dp.toPx()
        var slot = 0
        for (h in merge.activeHolders) {
            val self = merge.entryFor(h) ?: continue
            if (!self.valid) continue
            val press = self.anim.value.coerceAtMost(1f)
            if (press <= 0.24f) continue
            val count = self.neighbours.size
            if (count == 0) continue
            val shader = shaders.getOrNull(slot++) ?: break
            val r = self.rect
            for (i in 0 until count) {
                val n = self.neighbours[i]
                val nr = n.rect
                nearValues[i * 4] = nr.left
                nearValues[i * 4 + 1] = nr.top
                nearValues[i * 4 + 2] = nr.right
                nearValues[i * 4 + 3] = nr.bottom
                nearRadii[i] = radius(n.rect, n.style, n.type, n.cornerDp, n.anim.value, density)
                val gap = self.neighbourGaps[i]
                val shoulder = min(shoulderCap, min(r.minDimension, nr.minDimension) * 0.43f)
                blend[i] = ((2f * gap + shoulder) * press).coerceAtLeast(0.5f)
            }
            val g = self.style.glass
            val baseFill = self.style.fill?.primary ?: g?.tint ?: Color.White.copy(alpha = if (dark) 0.26f else 0.72f)
            val fill = self.style.pressedFill?.primary?.let { androidx.compose.ui.graphics.lerp(baseFill, it, 0.45f * press) } ?: baseFill
            val tint = androidx.compose.ui.graphics.lerp(background, fill.copy(alpha = 1f), fill.alpha * 0.86f)
            shader.setFloatUniform("key", r.left, r.top, r.right, r.bottom)
            shader.setFloatUniform("near", nearValues)
            shader.setFloatUniform("nearR", nearRadii)
            shader.setFloatUniform("blend", blend)
            shader.setFloatUniform("count", count.toFloat())
            shader.setFloatUniform("radius", radius(self.rect, self.style, self.type, self.cornerDp, press, density))
            shader.setFloatUniform("band", bandPx)
            shader.setFloatUniform("night", if (dark) 1f else 0f)
            shader.setFloatUniform("press", press)
            shader.setFloatUniform("tint", tint.red, tint.green, tint.blue)
            shader.setFloatUniform("opacity", g?.opacity ?: 1f)
            val bounds = r.inflate(self.reachPx + inflateExtra)
            drawRect(ShaderBrush(shader), bounds.topLeft, bounds.size)
        }
    }

    private fun radius(rect: Rect, style: KeyStyle, type: KeyType, cornerDp: Float, rawPress: Float, density: Float): Float {
        val side = rect.minDimension
        if (style.shape == SkinShape.PILL) return side / 2f
        val outerSide = side + 2f * (style.inset ?: 0f) * density
        val (idle, peak) = shapeFractions(type)
        val rest = if (type == KeyType.CHARACTER) min(idle * outerSide, cornerDp * density) else idle * outerSide
        val press = (rawPress.coerceIn(0f, 1f) * 8).roundToInt() / 8f
        return skinKeyRadius(style, side, rest, peak * outerSide, press, density)
    }

    private fun radius(s: GlassMergeShape, density: Float): Float =
        radius(s.rect, s.style, s.type, s.cornerDp, s.press, density)
}

@Composable
internal fun BoxScope.GlassMergeLayer(merge: GlassMerge, background: Color) {
    if (Build.VERSION.SDK_INT < 33) return
    val renderer = remember { lazy(LazyThreadSafetyMode.NONE) { GlassBridgeRenderer() } }
    Canvas(Modifier.matchParentSize()) {
        if (merge.activeHolders.isNotEmpty()) renderer.value.drawCached(this, merge, background)
    }
}
