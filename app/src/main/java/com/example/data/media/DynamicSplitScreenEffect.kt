package com.example.data.media

import android.content.Context
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import java.io.IOException

/**
 * Defines a single balanced multi-view podcast/interview framing layout.
 */
enum class SplitPanelLayout(
    val displayLabel: String,
    val shaderMode: Float,
    val focusU: Float
) {
    TWO_PANEL_CENTER("2-Panel • Center + Wide", 0f, 0.50f),
    THREE_PANEL_STACK("3-Panel • Full Stack", 1f, 0.50f),
    TWO_PANEL_LEFT("2-Panel • Left + Wide", 0f, 0.24f),
    TWO_PANEL_RIGHT("2-Panel • Right + Wide", 0f, 0.76f)
}

/**
 * Shared timing schedule so preview badges and rendered MP4 exports switch layouts
 * in exact sync: 5 layout switches every minute (every 12 seconds).
 */
object SplitLayoutSchedule {
    const val SWITCH_INTERVAL_MS = 12_000L

    private val cycle = listOf(
        SplitPanelLayout.TWO_PANEL_CENTER,
        SplitPanelLayout.THREE_PANEL_STACK,
        SplitPanelLayout.TWO_PANEL_LEFT,
        SplitPanelLayout.THREE_PANEL_STACK,
        SplitPanelLayout.TWO_PANEL_RIGHT
    )

    fun layoutAtOffsetMs(offsetMs: Long): SplitPanelLayout {
        val safeOffset = offsetMs.coerceAtLeast(0L)
        val slot = ((safeOffset / SWITCH_INTERVAL_MS) % cycle.size).toInt()
        return cycle[slot]
    }
}

/**
 * Media3 OpenGL effect that automatically mixes balanced 2-panel (zoomed speaker + full wide)
 * and 3-panel stacked layouts across vertical/square clips, switching 5 times per minute.
 */
@OptIn(UnstableApi::class)
class DynamicSplitScreenEffect(
    private val targetWidth: Int,
    private val targetHeight: Int,
    private val targetAspectRatio: Float
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return DynamicSplitScreenShaderProgram(
            useHdr = useHdr,
            requestedWidth = targetWidth,
            requestedHeight = targetHeight,
            requestedAspect = targetAspectRatio
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

@OptIn(UnstableApi::class)
private class DynamicSplitScreenShaderProgram(
    useHdr: Boolean,
    private val requestedWidth: Int,
    private val requestedHeight: Int,
    private val requestedAspect: Float
) : BaseGlShaderProgram(useHdr, /* inputTexturePoolCapacity= */ 1) {

    private val glProgram: GlProgram
    private var inputAspect: Float = 16f / 9f
    private var outputAspect: Float = requestedAspect.coerceAtLeast(0.2f)
    private var firstPresentationTimeUs: Long = Long.MIN_VALUE

    init {
        try {
            glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            glProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
        } catch (e: IOException) {
            throw VideoFrameProcessingException(e)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        val safeInW = inputWidth.coerceAtLeast(2)
        val safeInH = inputHeight.coerceAtLeast(2)
        inputAspect = safeInW.toFloat() / safeInH.toFloat()

        val outSize = if (requestedWidth > 0 && requestedHeight > 0) {
            Size(requestedWidth.makeEven(), requestedHeight.makeEven())
        } else {
            val baseH = safeInH.coerceIn(720, 1440).makeEven()
            val calcW = (baseH * requestedAspect).toInt().coerceAtLeast(360).makeEven()
            Size(calcW, baseH)
        }
        outputAspect = outSize.width.toFloat() / outSize.height.toFloat()
        return outSize
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        if (firstPresentationTimeUs == Long.MIN_VALUE || presentationTimeUs < firstPresentationTimeUs) {
            firstPresentationTimeUs = presentationTimeUs
        }
        val elapsedMs = ((presentationTimeUs - firstPresentationTimeUs) / 1000L).coerceAtLeast(0L)
        val layout = SplitLayoutSchedule.layoutAtOffsetMs(elapsedMs)

        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setFloatUniform("uMode", layout.shaderMode)
            glProgram.setFloatUniform("uFocusU", layout.focusU)
            glProgram.setFloatUniform("uSourceAspect", inputAspect)
            glProgram.setFloatUniform("uTargetAspect", outputAspect)
            glProgram.setFloatUniform("uDivider", 0.0045f)
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    private fun Int.makeEven(): Int = if (this % 2 == 0) this else this + 1

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = aFramePosition;
                vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform float uMode;
            uniform float uFocusU;
            uniform float uSourceAspect;
            uniform float uTargetAspect;
            uniform float uDivider;
            varying vec2 vTexSamplingCoord;

            vec4 sampleCover(vec2 panelUv, float panelAspect, float srcAspect, float focusU, float focusV, float zoom) {
                float rel = panelAspect / max(srcAspect, 0.01);
                vec2 span = vec2(1.0, 1.0);
                if (rel < 1.0) {
                    span.x = rel;
                } else {
                    span.y = 1.0 / rel;
                }
                span /= max(zoom, 1.0);
                float cx = clamp(focusU, span.x * 0.5, 1.0 - span.x * 0.5);
                float cy = clamp(focusV, span.y * 0.5, 1.0 - span.y * 0.5);
                vec2 uv = vec2(cx + (panelUv.x - 0.5) * span.x, cy + (panelUv.y - 0.5) * span.y);
                return texture2D(uTexSampler, clamp(uv, 0.0, 1.0));
            }

            vec4 sampleFit(vec2 panelUv, float panelAspect, float srcAspect) {
                float rel = panelAspect / max(srcAspect, 0.01);
                vec2 uv = panelUv;
                if (rel < 1.0) {
                    float scaleY = 1.0 / rel;
                    uv.y = (panelUv.y - 0.5) * scaleY + 0.5;
                } else {
                    float scaleX = rel;
                    uv.x = (panelUv.x - 0.5) * scaleX + 0.5;
                }
                if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
                    return vec4(0.03, 0.03, 0.04, 1.0);
                }
                return texture2D(uTexSampler, uv);
            }

            void main() {
                float x = vTexSamplingCoord.x;
                float y = vTexSamplingCoord.y;
                float halfDiv = uDivider * 0.5;

                if (uMode < 0.5) {
                    // 2-Panel Split: Top zoomed speaker (62%) + Bottom full wide shot (38%)
                    float splitY = 0.38;
                    if (abs(y - splitY) < halfDiv) {
                        gl_FragColor = vec4(0.03, 0.03, 0.04, 1.0);
                        return;
                    }
                    if (y >= splitY) {
                        vec2 pUv = vec2(x, (y - splitY) / (1.0 - splitY));
                        float pAspect = uTargetAspect / (1.0 - splitY);
                        float isLandscapeSrc = step(0.95, uSourceAspect);
                        float fU = mix(0.50, uFocusU, isLandscapeSrc);
                        float fV = mix(0.62, 0.56, isLandscapeSrc);
                        float z = mix(1.45, 1.25, isLandscapeSrc);
                        gl_FragColor = sampleCover(pUv, pAspect, uSourceAspect, fU, fV, z);
                    } else {
                        vec2 pUv = vec2(x, y / splitY);
                        float pAspect = uTargetAspect / splitY;
                        gl_FragColor = sampleFit(pUv, pAspect, uSourceAspect);
                    }
                } else {
                    // 3-Panel Vertical Stack: Center (top) / Left (middle) / Right (bottom)
                    if (abs(y - 0.333333) < halfDiv || abs(y - 0.666667) < halfDiv) {
                        gl_FragColor = vec4(0.03, 0.03, 0.04, 1.0);
                        return;
                    }
                    float pAspect = uTargetAspect * 3.0;
                    float isLandscapeSrc = step(0.95, uSourceAspect);
                    float wideZoom = clamp(1.95 * (1.75 / max(pAspect, 1.25)), 1.25, 2.05);

                    if (y >= 0.666667) {
                        vec2 pUv = vec2(x, (y - 0.666667) * 3.0);
                        float fU = mix(0.50, 0.50, isLandscapeSrc);
                        float fV = mix(0.72, 0.60, isLandscapeSrc);
                        float z = mix(1.45, wideZoom, isLandscapeSrc);
                        gl_FragColor = sampleCover(pUv, pAspect, uSourceAspect, fU, fV, z);
                    } else if (y >= 0.333333) {
                        vec2 pUv = vec2(x, (y - 0.333333) * 3.0);
                        float fU = mix(0.50, 0.20, isLandscapeSrc);
                        float fV = mix(0.50, 0.56, isLandscapeSrc);
                        float z = mix(1.30, wideZoom, isLandscapeSrc);
                        gl_FragColor = sampleCover(pUv, pAspect, uSourceAspect, fU, fV, z);
                    } else {
                        vec2 pUv = vec2(x, y * 3.0);
                        float fU = mix(0.50, 0.80, isLandscapeSrc);
                        float fV = mix(0.28, 0.56, isLandscapeSrc);
                        float z = mix(1.30, wideZoom, isLandscapeSrc);
                        gl_FragColor = sampleCover(pUv, pAspect, uSourceAspect, fU, fV, z);
                    }
                }
            }
        """
    }
}
