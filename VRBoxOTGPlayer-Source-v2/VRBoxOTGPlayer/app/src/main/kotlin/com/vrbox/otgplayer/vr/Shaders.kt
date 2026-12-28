package com.vrbox.otgplayer.vr

internal object Shaders {

    /** Bola video. uEyeRect memilih bagian gambar untuk mata ini (2D, Over-Under, Side-by-Side). */
    const val SPHERE_VERTEX = """
        uniform mat4 uMvp;
        uniform mat4 uTexMatrix;
        uniform vec4 uEyeRect;
        attribute vec3 aPosition;
        attribute vec2 aUv;
        varying vec2 vUv;
        void main() {
            gl_Position = uMvp * vec4(aPosition, 1.0);
            vec2 image = aUv * uEyeRect.xy + uEyeRect.zw;
            vUv = (uTexMatrix * vec4(image.x, 1.0 - image.y, 0.0, 1.0)).xy;
        }
    """

    // highp penting untuk video 4K: mediump hanya punya ketelitian sekitar 1/1024 tekstur.
    const val SPHERE_FRAGMENT = """#extension GL_OES_EGL_image_external : require
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif
        uniform samplerExternalOES uTexture;
        varying vec2 vUv;
        void main() {
            gl_FragColor = vec4(texture2D(uTexture, vUv).rgb, 1.0);
        }
    """

    const val LENS_VERTEX = """
        uniform float uAtlasOffset;
        attribute vec2 aPosition;
        attribute vec2 aUv;
        varying vec2 vEyeUv;
        varying vec2 vAtlasUv;
        void main() {
            gl_Position = vec4(aPosition, 0.0, 1.0);
            vEyeUv = aUv;
            vAtlasUv = vec2(aUv.x * 0.5 + uAtlasOffset, aUv.y);
        }
    """

    /** Tepi gambar tiap mata memudar ke hitam dengan sudut membulat, seperti bingkai YouTube VR. */
    const val LENS_FRAGMENT = """
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif
        uniform sampler2D uTexture;
        varying vec2 vEyeUv;
        varying vec2 vAtlasUv;
        const float CORNER = 0.05;
        const float SOFT = 0.022;
        void main() {
            vec2 edge = min(vEyeUv, 1.0 - vEyeUv);
            float inside = CORNER - length(max(vec2(CORNER) - edge, 0.0));
            float light = smoothstep(0.0, SOFT, inside);
            gl_FragColor = vec4(texture2D(uTexture, vAtlasUv).rgb * light, 1.0);
        }
    """
}
