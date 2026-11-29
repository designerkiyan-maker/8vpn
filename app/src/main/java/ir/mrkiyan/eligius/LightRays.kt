package ir.mrkiyan.eligius

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize

/**
 * P9.2.1 (owner request): the LightRays god-rays effect from
 * Sample/light-rays.html (React Bits, MIT) ported to AGSL and rendered as
 * the home-screen background while the tunnel is UP — fade-in on connect,
 * fade-out on disconnect.
 *
 * Requires Android 13 (API 33, RuntimeShader). On older devices nothing is
 * drawn (graceful). The shader is tuned for the DARK theme background
 * (#0D0A1A ≈ the sample's #120f17) and is only mounted in dark mode.
 */
object LightRays {

    const val PURPLE_R = 0.6588f   // #a855f7
    const val PURPLE_G = 0.3333f
    const val PURPLE_B = 0.9686f
    const val SPEED = 2f           // CONFIG.raysSpeed

    /** GLSL ES → AGSL port of the LightRays fragment shader (vec→floatN,
     *  gl_FragCoord → main(fragCoord) top-left, no vertex stage). */
    const val SHADER = """
uniform float2 uResolution;
uniform float uScale;
uniform float uTime;
uniform float2 uSource;
uniform float2 uAim;
uniform float uReach;
uniform float3 uColor;
uniform float uSpread;
uniform float uLength;
uniform float uFade;
uniform float uSaturation;
uniform float uPulsating;
uniform float uNoise;
uniform float uDistortion;
uniform float uDensity;
uniform float uSharpness;
uniform float uGlow;
uniform float uHaze;
uniform float uAtmosphere;
uniform float uIntensity;
uniform float4 uShadow;
uniform float4 uPulses[4];
uniform float2 uIntro;
uniform float uLight;
uniform float uOpacity;

float hash(float2 p) {
  p = fract(p * float2(123.34, 456.21));
  p += dot(p, p + 45.32);
  return fract(p.x * p.y);
}

float valueNoise(float2 p) {
  float2 i = floor(p);
  float2 f = p - i;
  float2 w = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
  return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), w.x), mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), w.y), w.y);
}

float shape(float strength, float width) {
  float edge = max(mix(0.5, 0.08, uSharpness), width);
  return mix(strength, smoothstep(0.62 - edge, 0.62 + edge, strength), uSharpness);
}

half4 main(float2 fragCoord) {
  float2 coord = fragCoord / uScale;
  float2 delta = coord - uSource;
  float dist = length(delta);
  float2 dir = delta / max(dist, 1e-4);
  float cosAngle = dot(dir, uAim);
  float angle = cosAngle + uDistortion * sin(uTime * 2.0 + dist * 0.02) * 0.2;
  float slope = fwidth(angle);
  float depth = dist / uReach;

  float source = exp(-depth * depth * 9.0) * 0.9 + exp(-depth * 3.2) * 0.25;
  float glowLight = uGlow * source * smoothstep(-0.2, 0.6, cosAngle);
  float spread = pow(max(angle, 0.0), 1.0 / uSpread);
  float lengthFalloff = clamp(1.0 - dist / (uReach * uLength), 0.0, 1.0);
  float fadeFalloff = clamp(1.0 - dist / (uReach * uFade), 0.5, 1.0);
  float envelope = spread * lengthFalloff * fadeFalloff;
  float reveal = uIntensity * uIntro.y * (1.0 - smoothstep(uIntro.x - 0.35, uIntro.x, depth));
  if ((envelope * 1.6 + glowLight) * reveal < 0.0015) {
    return half4(0.0);
  }

  float phaseA = angle * 36.2214 * uDensity + uTime * 1.5;
  float phaseB = -angle * 21.11349 * uDensity + uTime * 1.5;
  float phaseC = angle * 22.3991 * uDensity + uTime * 1.1;
  float phaseD = -angle * 18.0234 * uDensity + uTime * 1.1;
  float strengthA = clamp(0.75 + 0.15 * sin(phaseA) + 0.2 * cos(phaseB), 0.0, 1.0);
  float strengthB = 0.75 + 0.15 * sin(phaseC) + 0.2 * cos(phaseD);
  strengthB = clamp(strengthB, 0.0, 1.0);
  float widthA = abs(0.15 * 36.2214 * cos(phaseA) + 0.2 * 21.11349 * sin(phaseB)) * uDensity * slope;
  float widthB = abs(0.15 * 22.3991 * cos(phaseC) + 0.2 * 18.0234 * sin(phaseD)) * uDensity * slope;
  float pulseA = uPulsating > 0.5 ? 0.8 + 0.2 * sin(uTime * 4.5) : 1.0;
  float pulseB = uPulsating > 0.5 ? 0.8 + 0.2 * sin(uTime * 3.3) : 1.0;
  float rayLight = envelope * (0.5 * shape(strengthA, widthA) * pulseA + 0.4 * shape(strengthB, widthB) * pulseB);

  if (uHaze > 0.0) {
    float around = atan(uAim.x * dir.y - uAim.y * dir.x, cosAngle);
    float2 drift = float2(around * 2.2 + uTime * 0.035, depth * 2.6 - uTime * 0.11);
    float fog = 0.65 * valueNoise(drift * float2(3.0, 1.0)) + 0.35 * valueNoise(drift * float2(7.0, 2.3) + 4.1);
    rayLight *= mix(1.0, 0.25 + 1.2 * fog, uHaze);
  }

  if (uShadow.z > 0.0) {
    float2 toCursor = uShadow.xy - uSource;
    float cursorDistance = length(toCursor);
    float along = dot(delta, toCursor) / max(cursorDistance * cursorDistance, 1e-4);
    float side = abs(delta.x * toCursor.y - delta.y * toCursor.x) / max(cursorDistance, 1e-4);
    float trail = max(along - 1.0, 0.0);
    float width = uShadow.w * along + 0.22 * trail * cursorDistance;
    float behind = smoothstep(0.97, 1.25, along) * exp(-trail * 1.1);
    float shadeMask = (1.0 - smoothstep(width * 0.3, width * 1.6, side)) * behind;
    rayLight *= 1.0 - uShadow.z * 0.62 * shadeMask;
  }

  float boost = 0.0;
  for (int i = 0; i < 4; i++) {
    float4 wave = uPulses[i];
    if (wave.z <= 0.0) continue;
    float x = (depth - wave.x) / wave.y;
    boost += wave.z * exp(-x * x);
  }
  float light = (rayLight * (1.0 + boost) + glowLight) * reveal;

  if (uNoise > 0.0) {
    float n = fract(sin(dot(coord * 0.02 + uTime * 0.1, float2(12.9898, 78.233))) * 43758.5453123);
    light *= 1.0 - uNoise + uNoise * n;
  }

  float nearTint = clamp(1.2 - dist / (uResolution.y / uScale), 0.0, 1.0);
  float3 tint = mix(float3(0.9), float3(0.1, 0.3, 0.5) + nearTint * float3(0.8, 0.6, 0.5), uAtmosphere);
  float gray = dot(tint, float3(0.299, 0.587, 0.114));
  float3 hue = max(mix(float3(gray), tint, uSaturation), 0.0) * uColor;

  float grain = (fract(52.9829189 * fract(dot(fragCoord, float2(0.06711056, 0.00583715)))) - 0.5) / 255.0;
  float level = light < 0.75 ? light : 0.75 + 0.25 * (1.0 - exp(-(light - 0.75) / 0.25));
  float top = max(hue.r, max(hue.g, hue.b));
  hue = mix(hue, float3(top), smoothstep(0.8, 1.0, level) * 0.45);
  float3 shown = clamp(hue * level, 0.0, 1.0) * level;
  return half4(clamp(shown + grain, 0.0, level) * uOpacity, level * uOpacity);
}
"""

    /** Builds the RuntimeShader on API 33+; null on older devices or if the
     *  AGSL fails to compile on this GPU (the UI just stays without rays). */
    fun makeShader(): RuntimeShader? {
        if (Build.VERSION.SDK_INT < 33) return null
        return runCatching { RuntimeShader(SHADER) }.getOrNull()
    }
}

/**
 * The animated LightRays background. `active` drives the frame loop (uTime);
 * `alpha` is the fade in/out (animated by the caller: 1 when the tunnel is
 * connected, 0 after disconnect).
 */
@Composable
fun LightRaysBackground(modifier: Modifier = Modifier, alpha: Float, active: Boolean) {
    val ctx = LocalContext.current
    val shader = remember(ctx) {
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching { RuntimeShader(LightRays.SHADER) }.getOrNull()
        } else null
    }
    if (shader == null) return

    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    var time by remember { mutableFloatStateOf(0f) }

    // Frame loop: ticks only while visible (alpha > 0) to spare battery.
    LaunchedEffect(active) {
        var last = 0L
        while (active) {
            withFrameNanos { now ->
                if (last != 0L) time += ((now - last) / 1_000_000_000f).coerceAtMost(0.05f) * LightRays.SPEED
                last = now
            }
        }
    }

    val brush = remember(shader) { ShaderBrush(shader) }
    Box(modifier.graphicsLayer { this.alpha = alpha }) {
        Canvas(
            Modifier
                .fillMaxSize()
                .onSizeChanged { sizePx = it }
        ) {
            val s = size
            if (s.width < 2 || s.height < 2) return@Canvas
            shader.setFloatUniform("uResolution", s.width.toFloat(), s.height.toFloat())
            shader.setFloatUniform("uScale", 1f)
            shader.setFloatUniform("uTime", time)
            shader.setFloatUniform("uSource", s.width * 0.5f, s.height * 1.2f)
            shader.setFloatUniform("uAim", 0f, -1f)
            shader.setFloatUniform("uReach", maxOf(s.width, s.height).toFloat())
            shader.setFloatUniform("uColor", LightRays.PURPLE_R, LightRays.PURPLE_G, LightRays.PURPLE_B)
            shader.setFloatUniform("uSpread", 0.76f)
            shader.setFloatUniform("uLength", 4f)
            shader.setFloatUniform("uFade", 1f)
            shader.setFloatUniform("uSaturation", 0.95f)
            shader.setFloatUniform("uPulsating", 0f)
            shader.setFloatUniform("uNoise", 0f)
            shader.setFloatUniform("uDistortion", 0f)
            shader.setFloatUniform("uDensity", 1f)
            shader.setFloatUniform("uSharpness", 0.35f)
            shader.setFloatUniform("uGlow", 0.85f)
            shader.setFloatUniform("uHaze", 0.25f)
            shader.setFloatUniform("uAtmosphere", 1f)
            shader.setFloatUniform("uIntensity", 1f)
            shader.setFloatUniform("uShadow", 0f, 0f, 0f, 16f)
            shader.setFloatUniform(
                "uPulses",
                floatArrayOf(
                    0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
                    0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f
                )
            )
            shader.setFloatUniform("uIntro", 2.6f, 1f)
            shader.setFloatUniform("uLight", 0f)
            shader.setFloatUniform("uOpacity", 1f)
            drawRect(brush = brush, size = Size(s.width.toFloat(), s.height.toFloat()))

        }
    }
}
