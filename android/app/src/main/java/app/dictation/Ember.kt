package app.dictation

/**
 * The bubble as a molten ball: dark while idle, glowing and changing shape with the voice, two drops while processing.
 * An AGSL shader. Lengths are in dp from the middle of the view, with y upwards.
 */
const val EMBER = """
uniform float2 uSize;
uniform float2 uVel;
uniform float uDp;
uniform float uDrift;
uniform float uFlow;
uniform float uLevel;
uniform float uRec;
uniform float uProc;
uniform float uDone;
uniform float uSquash;
uniform float uScale;
uniform float uWarn;
uniform float3 uDrop[2];

const float R = 28.0;

float hash(float2 p) {
    p = mod(p, 289.0);
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), f.x),
               mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), f.x), f.y);
}

float fbm(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * noise(p);
        p = float2(1.6 * p.x - 1.2 * p.y, 1.2 * p.x + 1.6 * p.y);
        a *= 0.5;
    }
    return v;
}

float4 over(float4 a, float4 b) { return a + b * (1.0 - a.a); }

// The two drops at split s, 0 to 1. x: distance to the edge. yz: place inside the drop. w: 1 where they touch.
float4 drops(float2 q, float s) {
    float r0 = mix(R, uDrop[0].z * R, s);
    float r1 = mix(R, uDrop[1].z * R, s);
    float2 v0 = q - uDrop[0].xy * R * s;
    float2 v1 = q - uDrop[1].xy * R * s;
    float e0 = length(v0) - r0;
    float e1 = length(v1) - r1;
    float k = max(0.01, 9.0 * s);
    float h = clamp(0.5 + 0.5 * (e1 - e0) / k, 0.0, 1.0);
    float d = mix(e1, e0, h) - k * h * (1.0 - h);
    float w0 = exp(-max(e0 + r0 * 0.5, 0.0) / 4.0);
    float w1 = exp(-max(e1 + r1 * 0.5, 0.0) / 4.0);
    float sum = max(w0 + w1, 0.0001);
    float2 inside = (w0 * v0 / r0 + w1 * v1 / r1) / sum;
    return float4(d, inside, (1.0 - smoothstep(0.62, 0.90, max(w0, w1) / sum)) * s);
}

float4 ember(float2 q) {
    float len = length(q);
    float2 n = q / max(len, 0.001);
    float edge = noise(n * 1.15 + float2(uFlow * 1.1, -uFlow * 0.8)) * 0.75
               + noise(n * 2.1 - float2(uFlow * 0.7, uFlow * 1.2)) * 0.25 - 0.5;
    float r = R * (1.0 + 0.13 * uLevel * uRec) + edge * R * (0.05 + 0.55 * uLevel * uRec + 0.06 * uProc);
    float d = len - r;
    float2 p = q / R;
    float2 lit = p;
    float touch = 0.0;
    if (uProc > 0.001) {
        float4 t = drops(q, uProc);
        d = mix(d, t.x, smoothstep(0.0, 0.25, uProc));
        lit = mix(p, t.yz, uProc);
        touch = t.w;
    }
    float2 w = float2(fbm(p * 1.5 + uDrift * 0.5), fbm(p * 1.5 + float2(5.2, 1.3) - uDrift * 0.4));
    float f = fbm(p * 1.7 + w * 2.1 + float2(0.0, -uFlow));
    float heat = clamp(f * 1.75 - 0.42 + uLevel * 0.45 * uRec + uProc * (0.20 + 0.30 * touch), 0.0, 1.0);
    float3 hot = mix(float3(0.42, 0.05, 0.04), float3(0.93, 0.25, 0.09), smoothstep(0.0, 0.55, heat));
    hot = mix(hot, float3(1.0, 0.72, 0.34), smoothstep(0.55, 1.0, heat));
    hot = mix(hot, float3(0.86, 0.05, 0.16) + heat * 0.25, uWarn * 0.7);
    float3 cool = mix(float3(0.13, 0.10, 0.11), float3(0.62, 0.17, 0.08), smoothstep(0.45, 1.0, heat) * 0.9);
    float3 c = mix(cool, hot, clamp(uRec + uProc + uDone, 0.0, 1.0));
    c *= 0.82 + 0.3 * (1.0 - smoothstep(-0.9, 1.3, length(lit - float2(-0.35, 0.45))));
    c += 0.16 * (1.0 - smoothstep(0.0, 0.5, length(lit - float2(-0.34, 0.46))));
    float4 o = float4(clamp(c, 0.0, 1.0), 1.0) * (1.0 - smoothstep(-0.7, 0.7, d));
    // The glow ends before the window does.
    float g = exp(-max(d, 0.0) / 7.0) * 0.5 * (uRec * (0.45 + uLevel) + uProc * 0.57 + uDone * 0.35)
            * (1.0 - smoothstep(44.0, 58.0, len));
    return over(o, float4(float3(1.0, 0.36, 0.12) * g, g * 0.6));
}

half4 main(float2 at) {
    float2 q = (at - uSize * 0.5) / (uDp * max(uScale, 0.001));
    q.y = -q.y;
    // Stretched along the way it moves, and flattened against the side it hits.
    float s = length(uVel);
    float2 n = s > 0.001 ? uVel / s : float2(1.0, 0.0);
    float al = dot(q, n);
    float2 pe = q - n * al;
    q = n * al / (1.0 + s) + pe * (1.0 + s * 0.55);
    q /= float2(1.0 - uSquash * 0.32, 1.0 + uSquash * 0.2);
    float2 below = q + float2(0.0, 3.0);
    float sd = uProc > 0.001 ? drops(below, uProc).x : length(below) - R;
    float shade = (1.0 - smoothstep(-6.0, 5.5, sd)) * 0.32;
    float4 o = over(ember(q), float4(0.0, 0.0, 0.0, shade));
    return half4(clamp(o, 0.0, 1.0));
}
"""
