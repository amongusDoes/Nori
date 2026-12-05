package frqme.isa.nori.wallpaper

import kotlinx.coroutines.delay
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import android.os.SystemClock
import android.graphics.RuntimeShader
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ShaderBrush

/**
 * AGSL film grain. The shader is a real GPU RuntimeShader (API 33+), and its
 * `time` uniform is stepped once per frame so the grain is alive at 120 Hz
 * rather than being a static bitmap overlay.
 */
private const val GRAIN_AGSL = """
    uniform float2 resolution;
    uniform float time;
    uniform float intensity;

    float hash(float2 p) {
        float3 p3 = fract(float3(p.xyx) * 0.1031);
        p3 += dot(p3, p3.yzx + 33.33);
        return fract((p3.x + p3.y) * p3.z);
    }

    half4 main(float2 fragCoord) {
        float2 cell = floor(fragCoord * 0.85);
        float seed = floor(time * 18.0);
        float n = hash(cell + seed * 37.0);
        n = 0.5 + (n - 0.5) * intensity;
        return half4(n, n, n, 1.0);
    }
"""

@Composable
fun NoiseGrainOverlay(
    intensity: Float,
    modifier: Modifier = Modifier,
) {
    val shader = remember { RuntimeShader(GRAIN_AGSL) }
    val timeSeconds = remember { mutableFloatStateOf(0f) }

    val lifecycleOwner = LocalLifecycleOwner.current
    if (intensity > 0f) {
        LaunchedEffect(lifecycleOwner) {
            // The shader only changes 18 times a second, and nothing should
            // render while the launcher is behind another app.
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                val start = SystemClock.uptimeMillis()
                while (true) {
                    delay(55L)
                    timeSeconds.floatValue = (SystemClock.uptimeMillis() - start) / 1000f
                }
            }
        }
    }

    // Reading here makes Compose refresh the draw block every frame.
    val time = timeSeconds.floatValue

    Canvas(modifier) {
        shader.setFloatUniform("resolution", size.width, size.height)
        shader.setFloatUniform("time", time)
        shader.setFloatUniform("intensity", intensity)
        drawRect(brush = ShaderBrush(shader), blendMode = BlendMode.Overlay)
    }
}
