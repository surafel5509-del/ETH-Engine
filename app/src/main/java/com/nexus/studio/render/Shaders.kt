package com.nexus.studio.render

/** GLSL ES 3.0 sources. Kept in one file so shader edits are auditable. */
object Shaders {

    const val OBJECT_VERTEX = """
#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUV;
uniform mat4 uModel;
uniform mat3 uNormalMatrix;
uniform mat4 uViewProj;
uniform mat4 uLightSpace;
out vec3 vWorld;
out vec3 vNormal;
out vec2 vUV;
out vec4 vShadowCoord;
void main() {
    vec4 world = uModel * vec4(aPos, 1.0);
    vWorld = world.xyz;
    vNormal = uNormalMatrix * aNormal;
    vUV = aUV;
    vShadowCoord = uLightSpace * world;
    gl_Position = uViewProj * world;
}
"""

    const val OBJECT_FRAGMENT = """
#version 300 es
precision highp float;
#define MAX_LIGHTS 8

uniform vec3 uBaseColor;
uniform float uMetallic;
uniform float uRoughness;
uniform float uSpecular;
uniform vec3 uEmission;
uniform float uEmissionStrength;
uniform float uAlpha;
uniform float uSelected;       // 0/1 selection highlight
uniform vec3 uAmbient;
uniform int uLightCount;
uniform vec4 uLightPosDir[MAX_LIGHTS];  // xyz pos/dir, w type (0 dir, 1 point, 2 spot)
uniform vec4 uLightColor[MAX_LIGHTS];   // rgb + intensity in w
uniform vec4 uSpotParams[MAX_LIGHTS];   // cosInner, cosOuter, range, castShadow
uniform vec3 uSpotDir[MAX_LIGHTS];      // normalized spot forward (only for type 2)
uniform vec3 uViewPos;
uniform int uShadingMode;      // 0 solid, 1 material preview, 2 rendered, 3 wireframe base
uniform sampler2D uShadowMap;
uniform int uUseShadow;        // 0/1 — index of shadow light in the array (-1 = none)
in vec3 vWorld;
in vec3 vNormal;
in vec2 vUV;
in vec4 vShadowCoord;
out vec4 fragColor;

const float PI = 3.14159265359;

float distributionGGX(vec3 N, vec3 H, float roughness) {
    float a = roughness * roughness;
    float a2 = a * a;
    float NdotH = max(dot(N, H), 0.0);
    float d = (NdotH * a2 - NdotH) * NdotH + 1.0;
    return a2 / (PI * d * d + 1e-6);
}
float geometrySmith(vec3 N, vec3 V, vec3 L, float roughness) {
    float k = (roughness + 1.0) * (roughness + 1.0) / 8.0;
    float NdotV = max(dot(N, V), 0.0);
    float NdotL = max(dot(N, L), 0.0);
    float gV = NdotV / (NdotV * (1.0 - k) + k);
    float gL = NdotL / (NdotL * (1.0 - k) + k);
    return gV * gL;
}
vec3 fresnelSchlick(float cosTheta, vec3 F0) {
    return F0 + (1.0 - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
}

float sampleShadow(vec4 sc) {
    vec3 proj = sc.xyz / sc.w;
    proj = proj * 0.5 + 0.5;
    if (proj.z > 1.0 || proj.x < 0.0 || proj.x > 1.0 || proj.y < 0.0 || proj.y > 1.0) return 1.0;
    float bias = 0.0025;
    float shadow = 0.0;
    vec2 texel = vec2(1.0 / 1024.0);
    for (int x = -1; x <= 1; ++x) {
        for (int y = -1; y <= 1; ++y) {
            float d = texture(uShadowMap, proj.xy + vec2(float(x), float(y)) * texel).r;
            shadow += (proj.z - bias > d) ? 0.35 : 1.0;
        }
    }
    return shadow / 9.0;
}

void main() {
    vec3 N = normalize(vNormal);
    if (!gl_FrontFacing) N = -N;   // double-sided preview
    vec3 V = normalize(uViewPos - vWorld);

    vec3 base = (uShadingMode == 0) ? vec3(0.52, 0.55, 0.62) : uBaseColor;
    float metallic = (uShadingMode == 0) ? 0.0 : clamp(uMetallic, 0.0, 1.0);
    float roughness = (uShadingMode == 0) ? 0.62 : clamp(uRoughness, 0.04, 1.0);
    vec3 F0 = mix(vec3(0.08), base, metallic);

    float hemi = 0.5 + 0.5 * N.y;
    vec3 color = base * mix(uAmbient, uAmbient * 1.9, hemi);

    if (uShadingMode == 0) {
        // Solid: fast matte clay shading for layout work
        float diff = max(dot(N, normalize(vec3(0.5, 0.8, 0.6))), 0.0);
        color = base * (0.35 + 0.65 * diff) * 1.6;
    } else {
        for (int i = 0; i < MAX_LIGHTS; i++) {
            if (i >= uLightCount) break;
            vec4 L = uLightPosDir[i];
            vec4 LC = uLightColor[i];
            vec4 SP = uSpotParams[i];
            int type = int(L.w + 0.5);
            vec3 lightColor = LC.rgb * LC.w;
            vec3 Ld;
            float attenuation = 1.0;
            if (type == 0) {
                Ld = normalize(-L.xyz);
            } else {
                vec3 toLight = L.xyz - vWorld;
                float dist = length(toLight);
                Ld = toLight / max(dist, 1e-4);
                float range = max(SP.z, 0.1);
                attenuation = clamp(1.0 - dist / range, 0.0, 1.0);
                attenuation *= attenuation;
                if (type == 2) {
                    float cosAngle = dot(-Ld, normalize(uSpotDir[i]));
                    attenuation *= smoothstep(SP.y, SP.x, cosAngle);
                }
            }
            float NdotL = max(dot(N, Ld), 0.0);
            if (NdotL <= 0.0) continue;

            vec3 H = normalize(V + Ld);
            float NDF = distributionGGX(N, H, roughness);
            float G = geometrySmith(N, V, Ld, roughness);
            vec3 F = fresnelSchlick(max(dot(H, V), 0.0), F0);
            vec3 specular = (NDF * G * F) / max(4.0 * max(dot(N, V), 0.0) * NdotL, 1e-3);
            vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);
            vec3 diffuse = kD * base / PI;
            float shadow = 1.0;
            if (uUseShadow == i) shadow = sampleShadow(vShadowCoord);
            color += (diffuse + specular * uSpecular * 2.0) * lightColor * NdotL * attenuation * shadow;
        }
    }

    color += uEmission * uEmissionStrength;
    // selection highlight: subtle accent rim + tint
    color = mix(color, color * vec3(0.55, 1.15, 0.75) + vec3(0.02, 0.10, 0.05), uSelected * 0.55);

    // Reinhard tonemap + gamma for preview looks
    if (uShadingMode >= 1) {
        color = color / (color + vec3(1.0));
        color = pow(color, vec3(1.0 / 2.2));
    }
    fragColor = vec4(color, uAlpha);
}
"""

    const val SHADOW_VERTEX = """
#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uModel;
uniform mat4 uLightSpace;
void main() {
    gl_Position = uLightSpace * uModel * vec4(aPos, 1.0);
}
"""

    const val SHADOW_FRAGMENT = """
#version 300 es
precision mediump float;
void main() { }
"""

    const val UNLIT_VERTEX = """
#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uMvp;
void main() { gl_Position = uMvp * vec4(aPos, 1.0); }
"""

    const val UNLIT_FRAGMENT = """
#version 300 es
precision mediump float;
uniform vec4 uColor;
out vec4 fragColor;
void main() { fragColor = uColor; }
"""

    const val PARTICLE_VERTEX = """
#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aColor;
layout(location = 2) in float aSize;
uniform mat4 uViewProj;
uniform float uViewportHeight;
uniform float uPixelRatio;
out vec3 vColor;
void main() {
    vColor = aColor;
    gl_Position = uViewProj * vec4(aPos, 1.0);
    gl_PointSize = clamp(aSize * uViewportHeight * uPixelRatio / max(gl_Position.w, 0.1), 1.0, 96.0);
}
"""

    const val PARTICLE_FRAGMENT = """
#version 300 es
precision mediump float;
in vec3 vColor;
out vec4 fragColor;
void main() {
    vec2 d = gl_PointCoord - vec2(0.5);
    float r = dot(d, d);
    if (r > 0.25) discard;
    float falloff = smoothstep(0.25, 0.0, r);
    fragColor = vec4(vColor, falloff * 0.85);
}
"""
}
