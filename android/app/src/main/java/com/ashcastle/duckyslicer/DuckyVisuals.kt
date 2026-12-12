package com.ashcastle.duckyslicer

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Shapes
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import android.graphics.RenderEffect as AndroidEffect

internal object DuckyPalette {
    val accent = Color(0xFF0067DD)
    val onAccent = Color.White
    val canvas = Color(0xFFF1F5FA)
    val surface = Color(0xFFF9FAFD)
    val raised = Color(0xFFE6ECF4)
    val text = Color(0xFF131A25)
    val textMuted = Color(0xFF505D70)
    val glassControl = Color(0x88FFFFFF)
    val glassPanel = Color(0xDAFAFBFE)
    val glassSheet = Color(0xFAF5F7FB)
    val hairline = Color(0x22748190)
    val track = Color(0xFFD0D8E3)
    val error = Color(0xFFBC2A29)
    val warning = Color(0xFF915000)
    val success = Color(0xFF097745)
    val bed = Color(0xFFD6E4F2)
    val grid = Color(0xFFB2C6DA)
    val rim = Color(0xFF92AEC7)
}

internal object DuckyRadius {
    val control = 28.dp
    val panel = 32.dp
}

internal val DuckyShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(DuckyRadius.panel),
)

// The same light field is sampled in window coordinates by the glass controls.
private fun workspaceLights(size: Size, origin: Offset = Offset.Zero): List<Brush> {
    val radius = size.minDimension.coerceAtLeast(1f)
    fun light(x: Float, y: Float, spread: Float, color: Color) = Brush.radialGradient(
        listOf(color, color.copy(alpha = 0f)),
        Offset(x * size.width, y * size.height) - origin,
        radius * spread,
    )
    return listOf(
        light(0.12f, 0.23f, 0.92f, Color.White),
        light(0.98f, 0.05f, 0.98f, Color(0xAFC6E3FF)),
        light(-0.02f, 0.97f, 0.82f, Color(0xC992BFFF)),
        light(0.79f, 1.07f, 0.68f, Color(0xDB8CE5FF)),
        light(1.04f, 0.74f, 0.56f, Color(0x9EC1D7FF)),
    )
}

internal fun Modifier.workspaceLight(): Modifier = drawWithCache {
    val lights = workspaceLights(size)
    onDrawBehind {
        drawRect(DuckyPalette.canvas)
        lights.forEach { drawRect(it) }
    }
}

internal class GlassScene(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
}

internal val LocalGlassScene = compositionLocalOf<GlassScene?> { null }

internal fun Modifier.sceneSource(scene: GlassScene?): Modifier {
    if (scene == null) return this
    return onGloballyPositioned { scene.origin = it.positionInRoot() }
        .drawWithContent {
            scene.layer.record { this@drawWithContent.drawContent() }
            drawLayer(scene.layer)
        }
}

// Refract the backdrop at the rounded boundary. Text and symbols are drawn afterwards.
@RequiresApi(33)
private fun lensEffect(size: Size, radius: Float, blur: Float): RenderEffect {
    val shader = RuntimeShader(
        """
        uniform shader backdrop;
        uniform float2 halfSize;
        uniform float radius;
        half4 main(float2 p) {
            float2 q = p - halfSize;
            float2 edge = max(abs(q) - (halfSize - radius), float2(0.0));
            float distance = length(edge);
            float2 normal = sign(q) * edge / max(distance, 0.001);
            float rim = smoothstep(0.56, 1.0, distance / radius);
            float2 samplePoint = p - normal * rim * radius * 0.38;
            half4 base = backdrop.eval(samplePoint);
            float reflection = dot(normal, float2(-0.52, -0.85));
            float shine = rim * (0.09 + 0.19 * reflection);
            return half4(base.rgb + half3(shine * 0.36), base.a);
        }
        """.trimIndent(),
    )
    shader.setFloatUniform("halfSize", size.width / 2, size.height / 2)
    shader.setFloatUniform("radius", radius)
    return AndroidEffect.createChainEffect(
        AndroidEffect.createRuntimeShaderEffect(shader, "backdrop"),
        AndroidEffect.createBlurEffect(blur, blur, android.graphics.Shader.TileMode.CLAMP),
    ).asComposeRenderEffect()
}

private val glassEdge = Brush.linearGradient(
    0f to Color.White,
    0.32f to Color(0xAAFFFFFF),
    0.67f to Color(0x38FFFFFF),
    1f to Color(0xFAFFFFFF),
)

private fun Modifier.glassFrame(radius: Dp): Modifier {
    val shape = RoundedCornerShape(radius)
    return dropShadow(shape, Shadow(14.dp, color = Color(0x18355786), offset = DpOffset(0.dp, 5.dp)))
        .dropShadow(shape, Shadow(2.dp, color = Color(0x16355683), offset = DpOffset(0.dp, 1.dp)))
        .border(1.dp, glassEdge, shape)
        .clip(shape)
}

@Composable
internal fun Modifier.glassPanel(navigation: Boolean = false): Modifier {
    val radius = if (navigation) 48.dp else DuckyRadius.panel
    val scene = LocalGlassScene.current
    val tint = if (navigation) DuckyPalette.glassControl else DuckyPalette.glassPanel
    if (Build.VERSION.SDK_INT < 31 || (scene == null && !navigation)) return glassSurface(radius, tint)
    var origin by remember { mutableStateOf(Offset.Zero) }
    var screen by remember { mutableStateOf(Size.Zero) }
    return this
        .onGloballyPositioned {
            origin = it.positionInRoot()
            val root = it.findRootCoordinates().size
            screen = Size(root.width.toFloat(), root.height.toFloat())
        }
        .glassFrame(radius)
        .drawWithCache {
            val lights = workspaceLights(if (screen == Size.Zero) size else screen, origin)
            val blur = if (navigation) 4.dp.toPx() else 16.dp.toPx()
            val frost = obtainGraphicsLayer()
            frost.renderEffect = if (Build.VERSION.SDK_INT >= 33 && size.minDimension > 0f) {
                lensEffect(size, minOf(radius.toPx(), size.minDimension / 2), blur)
            } else BlurEffect(blur, blur, TileMode.Clamp)
            onDrawBehind {
                frost.record {
                    drawRect(DuckyPalette.canvas)
                    lights.forEach { drawRect(it) }
                    if (scene != null) {
                        val offset = scene.origin - origin
                        translate(offset.x, offset.y) { drawLayer(scene.layer) }
                    }
                }
                drawLayer(frost)
                drawRect(tint.copy(alpha = if (navigation) 0.38f else 0.71f))
            }
        }
}

internal fun Modifier.glassSurface(
    radius: Dp = DuckyRadius.panel,
    tint: Color = DuckyPalette.glassPanel,
): Modifier = glassFrame(radius).drawWithCache {
    val reflection = Brush.verticalGradient(listOf(Color(0x72FFFFFF), Color(0x04FFFFFF), Color(0x36FFFFFF)))
    onDrawBehind {
        drawRect(tint)
        drawRect(reflection)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GlassSheetHandle() {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BottomSheetDefaults.DragHandle(color = DuckyPalette.text.copy(alpha = 0.2f))
    }
}

// The tinted material is reserved for the primary action on the canvas.
internal fun Modifier.primaryGlass(enabled: Boolean): Modifier {
    if (!enabled) return this
    return dropShadow(CircleShape, Shadow(9.dp, color = Color(0x331060D0), offset = DpOffset(0.dp, 4.dp)))
        .clip(CircleShape)
        .drawWithCache {
            val fill = Brush.verticalGradient(
                0f to Color(0xFF1685FF),
                0.48f to Color(0xFF006BEC),
                0.9f to Color(0xFF0063DD),
                1f to Color(0xFF177DF3),
            )
            onDrawBehind { drawRect(fill) }
        }
}

// The empty plate's import affordance is drawn in a 120-unit square.
internal fun DrawScope.drawImportCube() {
    val unit = size.minDimension / 120f
    scale(unit, pivot = Offset.Zero) {
        val left = Path().apply {
            moveTo(12f, 34f)
            quadraticTo(12f, 30f, 18f, 33f)
            lineTo(60f, 54f)
            lineTo(60f, 107f)
            quadraticTo(56f, 107f, 52f, 105f)
            lineTo(18f, 87f)
            quadraticTo(12f, 84f, 12f, 77f)
            close()
        }
        val top = Path().apply {
            moveTo(16f, 28f)
            lineTo(52f, 10f)
            quadraticTo(60f, 6f, 68f, 10f)
            lineTo(104f, 28f)
            quadraticTo(112f, 32f, 104f, 36f)
            lineTo(68f, 54f)
            quadraticTo(60f, 58f, 52f, 54f)
            lineTo(16f, 36f)
            quadraticTo(8f, 32f, 16f, 28f)
            close()
        }
        val rim = Brush.linearGradient(
            listOf(Color.White, Color(0x70FFFFFF), Color(0x78E8FFFF)),
            Offset(12f, 24f), Offset(96f, 105f),
        )
        scale(1.05f, 0.31f, pivot = Offset(60f, 106f)) {
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0x70629AE4), Color(0x001F75E9)), Offset(60f, 106f), 57f,
                ),
                57f, Offset(60f, 106f),
            )
        }
        fun face(colors: List<Color>) {
            drawPath(left, Brush.linearGradient(colors, Offset(10f, 44f), Offset(56f, 101f)))
            drawPath(left, rim, style = Stroke(1.2f, join = StrokeJoin.Round))
        }
        face(listOf(Color(0xFF9CE9FF), Color(0xED58B1FF), Color(0xEB1473FD)))
        scale(-1f, 1f, pivot = Offset(60f, 60f)) {
            face(listOf(Color(0xFF3988FF), Color(0xF52364EF), Color(0xF5154FDD)))
        }
        drawPath(top, Brush.linearGradient(
            listOf(Color(0xFFC9F6FF), Color(0xFF67CCFF), Color(0xFF50A1FF)),
            Offset(31f, 11f), Offset(72f, 60f),
        ))
        drawPath(top, rim, style = Stroke(1.4f))
        drawLine(Color.White, Offset(47f, 32f), Offset(73f, 32f), 4.6f, StrokeCap.Round)
        drawLine(Color.White, Offset(60f, 23f), Offset(60f, 41f), 5.2f, StrokeCap.Round)
    }
}

// Retain Material's keyboard, accessibility and snapping behavior, including discrete steps.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DuckySlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val interactions = remember { MutableInteractionSource() }
    val dragging by interactions.collectIsDraggedAsState()
    val scale by animateFloatAsState(if (dragging) 1.12f else 1f, label = "Slider thumb")
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        valueRange = valueRange,
        steps = steps,
        interactionSource = interactions,
        onValueChangeFinished = onValueChangeFinished,
        thumb = {
            Box(
                Modifier.size(34.dp, 25.dp)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .dropShadow(CircleShape, Shadow(4.dp, color = Color(0x43263F5C), offset = DpOffset(0.dp, 1.dp)))
                    .background(Color.White, CircleShape),
            )
        },
        track = { state ->
            val span = valueRange.endInclusive - valueRange.start
            val fraction = if (span > 0) ((state.value - valueRange.start) / span).coerceIn(0f, 1f) else 0f
            Box(Modifier.fillMaxWidth().height(5.dp).background(DuckyPalette.track, CircleShape)) {
                Box(
                    Modifier.fillMaxWidth(fraction).height(5.dp)
                        .background(if (enabled) DuckyPalette.accent else DuckyPalette.textMuted, CircleShape),
                )
            }
        },
    )
}

// Use a shared stroke, cap and 24-unit grid across the floating controls.
internal object WorkspaceIcons {
    private fun symbol(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                pathData = PathParser().parsePathString(path).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }.build()

    val menu = symbol("Menu", "M3.5 6.5H20.5 M3.5 12H20.5 M3.5 17.5H15")
    val camera = symbol("View", "M3 8V6Q3 3 6 3H8 M16 3H18Q21 3 21 6V8 M21 16V18Q21 21 18 21H16 " +
        "M8 21H6Q3 21 3 18V16 M9 12A3 3 0 1 0 15 12A3 3 0 1 0 9 12Z")
    val layers = symbol("Layers", "M2 8L12 2.5L22 8L12 13.5Z M2.5 12.5L12 17.8L21.5 12.5 M2.5 17L12 22L21.5 17")
    val preview = symbol("Preview", "M1.5 12C6 3 18 3 22.5 12C18 21 6 21 1.5 12Z " +
        "M8.8 12A3.2 3.2 0 1 1 15.2 12A3.2 3.2 0 1 1 8.8 12Z")
    val printer = symbol("Printer", "M6 7.5V4Q6 2.5 7.5 2.5H16.5Q18 2.5 18 4V7.5 " +
        "M6 17H4.5Q2 17 2 14.5V10Q2 7.5 4.5 7.5H19.5Q22 7.5 22 10V14.5Q22 17 19.5 17H18 " +
        "M6 14H18V20Q18 21.5 16.5 21.5H7.5Q6 21.5 6 20Z M17.5 10.8H18.2")
    val folder = symbol("Folder", "M2 6.5Q2 4 4.5 4H8.2Q9.3 4 10 4.8L12 7H19.5Q22 7 22 9.5V17.5" +
        "Q22 20 19.5 20H4.5Q2 20 2 17.5Z M2 9.6H22")
    val settings = symbol("Settings", "M10 2.4Q12 2 14 2.4L14.6 4.7L17.2 6.2L19.6 5.7L21.6 9L19.9 10.8" +
        "V13.2L21.6 15L19.6 18.3L17.2 17.8L14.6 19.3L14 21.6Q12 22 10 21.6L9.4 19.3L6.8 17.8" +
        "L4.4 18.3L2.4 15L4.1 13.2V10.8L2.4 9L4.4 5.7L6.8 6.2L9.4 4.7Z " +
        "M8.5 12A3.5 3.5 0 1 1 15.5 12A3.5 3.5 0 1 1 8.5 12Z")
    val shape = symbol("Shape", "M3 7L12 2L21 7V17L12 22L3 17Z M3 7L12 12L21 7 M12 12V22")
    val adjust = symbol("Adjust", "M3 6H6 M9 6H21 M3 12H15 M18 12H21 M3 18H8 M11 18H21 " +
        "M7.5 4V8 M16.5 10V14 M9.5 16V20")
}
