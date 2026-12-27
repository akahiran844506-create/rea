package com.xfire.game.engine.gles

import android.opengl.GLES30

class ShaderProgram(
    vertexSource: String,
    fragmentSource: String,
) {
    val programId: Int

    init {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertexSource)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
        val id = GLES30.glCreateProgram()
        GLES30.glAttachShader(id, vs)
        GLES30.glAttachShader(id, fs)
        GLES30.glLinkProgram(id)
        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(id)
            GLES30.glDeleteProgram(id)
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
            throw IllegalStateException("Shader link failed: $log")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        programId = id
    }

    fun use() {
        GLES30.glUseProgram(programId)
    }

    fun uniform(name: String): Int = GLES30.glGetUniformLocation(programId, name)

    fun dispose() {
        GLES30.glDeleteProgram(programId)
    }

    companion object {
        private fun compileShader(type: Int, source: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)
            val status = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES30.glGetShaderInfoLog(shader)
                GLES30.glDeleteShader(shader)
                throw IllegalStateException("Shader compile failed: $log")
            }
            return shader
        }
    }
}

object ShaderLibrary {
    const val SHADOW_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPosition;
uniform mat4 uLightMvp;
void main() {
    gl_Position = uLightMvp * vec4(aPosition, 1.0);
}
"""

    const val SHADOW_FRAGMENT_SHADER = """#version 300 es
precision highp float;
void main() {
}
"""

    const val LIT_WORLD_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec3 aColor;

uniform mat4 uMvp;
uniform mat4 uModel;
uniform mat4 uLightMvp;
uniform vec3 uColorTint;

out vec3 vWorldPos;
out vec3 vNormal;
out vec3 vColor;
out vec4 vShadowCoord;

void main() {
    vec4 worldPos = uModel * vec4(aPosition, 1.0);
    vWorldPos = worldPos.xyz;
    vNormal = normalize(mat3(uModel) * aNormal);
    vColor = aColor * uColorTint;
    vShadowCoord = uLightMvp * worldPos;
    gl_Position = uMvp * vec4(aPosition, 1.0);
}
"""

    const val LIT_WORLD_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vNormal;
in vec3 vColor;
in vec4 vShadowCoord;

uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform vec3 uSkyAmbient;
uniform vec3 uGroundAmbient;
uniform vec3 uFogColor;
uniform vec3 uCameraPos;
uniform float uFogStart;
uniform float uFogEnd;
uniform float uShadowsEnabled;
uniform float uShadowTexelSize;
uniform sampler2D uShadowMap;

out vec4 fragColor;

float computeShadow(vec4 shadowCoord, vec3 normal) {
    if (uShadowsEnabled < 0.5) return 1.0;
    vec3 proj = shadowCoord.xyz / max(shadowCoord.w, 0.0001);
    proj = proj * 0.5 + 0.5;
    if (proj.x < 0.0 || proj.x > 1.0 || proj.y < 0.0 || proj.y > 1.0 || proj.z > 1.0) {
        return 1.0;
    }
    float bias = max(0.0032 * (1.0 - dot(normal, uSunDir)), 0.0009);
    float shadow = 0.0;
    for (int ox = -1; ox <= 0; ox++) {
        for (int oy = -1; oy <= 0; oy++) {
            vec2 uv = proj.xy + vec2(float(ox) + 0.5, float(oy) + 0.5) * uShadowTexelSize;
            float depth = texture(uShadowMap, uv).r;
            shadow += (proj.z - bias > depth) ? 0.36 : 1.0;
        }
    }
    return shadow * 0.25;
}

void main() {
    vec3 n = normalize(vNormal);
    float ndotl = max(dot(n, normalize(uSunDir)), 0.0);
    float hemi = n.y * 0.5 + 0.5;
    vec3 ambient = mix(uGroundAmbient, uSkyAmbient, hemi);
    float shadow = computeShadow(vShadowCoord, n);

    float microNoise = sin(vWorldPos.x * 1.9) * cos(vWorldPos.z * 2.1) * 0.04;
    vec3 base = clamp(vColor + vec3(microNoise), 0.0, 1.0);

    vec3 viewDir = normalize(uCameraPos - vWorldPos);
    vec3 halfDir = normalize(normalize(uSunDir) + viewDir);
    float spec = pow(max(dot(n, halfDir), 0.0), 24.0) * 0.14 * shadow;

    vec3 lit = base * (ambient + uSunColor * ndotl * shadow) + uSunColor * spec;
    float dist = length(uCameraPos - vWorldPos);
    float fogFactor = clamp((dist - uFogStart) / max(uFogEnd - uFogStart, 1.0), 0.0, 1.0);
    vec3 finalRgb = mix(lit, uFogColor, fogFactor * fogFactor);
    fragColor = vec4(finalRgb, 1.0);
}
"""

    const val WATER_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPosition;
uniform mat4 uMvp;
uniform float uTime;
out vec3 vWorldPos;

void main() {
    vec3 pos = aPosition;
    pos.y += sin(pos.x * 0.18 + uTime * 1.9) * 0.09 + cos(pos.z * 0.15 + uTime * 1.4) * 0.07;
    vWorldPos = pos;
    gl_Position = uMvp * vec4(pos, 1.0);
}
"""

    const val WATER_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec3 vWorldPos;

uniform float uTime;
uniform vec3 uCameraPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform vec3 uFogColor;
uniform float uFogStart;
uniform float uFogEnd;
uniform vec3 uDeepColor;
uniform vec3 uShallowColor;

out vec4 fragColor;

void main() {
    float waveA = sin(vWorldPos.x * 0.45 + uTime * 2.2) * cos(vWorldPos.z * 0.38 - uTime * 1.6);
    float waveB = cos(vWorldPos.x * 0.85 - uTime * 1.8) * sin(vWorldPos.z * 0.92 + uTime * 2.4);
    vec3 normal = normalize(vec3((waveA + waveB) * 0.16, 1.0, (waveA - waveB) * 0.16));

    vec3 viewDir = normalize(uCameraPos - vWorldPos);
    float fresnel = pow(1.0 - max(dot(viewDir, normal), 0.0), 3.0);
    vec3 baseWater = mix(uDeepColor, uShallowColor, clamp(0.35 + waveA * 0.25, 0.0, 1.0));
    vec3 skyReflect = mix(baseWater, uFogColor * 1.15, clamp(fresnel * 0.72, 0.0, 0.85));

    vec3 halfDir = normalize(normalize(uSunDir) + viewDir);
    float spec = pow(max(dot(normal, halfDir), 0.0), 64.0) * 0.85;
    vec3 lit = skyReflect + uSunColor * spec;

    float dist = length(uCameraPos - vWorldPos);
    float fogFactor = clamp((dist - uFogStart) / max(uFogEnd - uFogStart, 1.0), 0.0, 1.0);
    vec3 finalRgb = mix(lit, uFogColor, fogFactor * fogFactor);
    fragColor = vec4(finalRgb, 0.84);
}
"""

    const val ZONE_WALL_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPosition;
uniform mat4 uMvp;
uniform mat4 uModel;
out vec3 vWorldPos;
void main() {
    vec4 wp = uModel * vec4(aPosition, 1.0);
    vWorldPos = wp.xyz;
    gl_Position = uMvp * vec4(aPosition, 1.0);
}
"""

    const val ZONE_WALL_FRAGMENT_SHADER = """#version 300 es
precision highp float;
in vec3 vWorldPos;
uniform float uTime;
uniform vec3 uZoneColor;
out vec4 fragColor;

void main() {
    float scan = 0.55 + 0.45 * sin(vWorldPos.y * 1.6 - uTime * 3.5);
    float grid = abs(sin(vWorldPos.x * 0.55)) * abs(sin(vWorldPos.z * 0.55));
    float alpha = clamp(0.24 + scan * 0.16 + grid * 0.18, 0.18, 0.58);
    fragColor = vec4(uZoneColor * (0.9 + scan * 0.45), alpha);
}
"""

    const val UNLIT_COLOR_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aColor;
uniform mat4 uMvp;
out vec3 vColor;
void main() {
    vColor = aColor;
    gl_Position = uMvp * vec4(aPosition, 1.0);
}
"""

    const val UNLIT_COLOR_FRAGMENT_SHADER = """#version 300 es
precision highp float;
in vec3 vColor;
uniform float uAlpha;
out vec4 fragColor;
void main() {
    fragColor = vec4(vColor, uAlpha);
}
"""
}
