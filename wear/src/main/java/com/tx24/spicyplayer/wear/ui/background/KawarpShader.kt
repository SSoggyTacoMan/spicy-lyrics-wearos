package com.tx24.spicyplayer.wear.ui.background

/**
 * The phone's fused Kawarp shader, for the watch's own canvas: the blurred cover sampled through
 * a domain warp, then its vignette, saturation, dithering and the CSS grading the reference
 * applies.
 *
 * The warp is the phone's, with its two finest noise fields dropped: at a watch's size they cost
 * more than they show. Kept here rather than shared with `:app`, because the watch module must not
 * depend on the phone app; the two strings change together, and this is the watch's version.
 */
internal const val KAWARP_AGSL = """
uniform float2 uResolution;
uniform float uTime;
uniform float uBlend;
uniform float uIntensity;
uniform float uSaturation;
uniform float uDithering;
uniform float uScale;
uniform shader texCur;
uniform shader texNext;

const float BLUR_SIZE = 128.0;
const float2 CANVAS_SIZE = float2(300.0, 150.0);

float3 mod289v3(float3 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
float2 mod289v2(float2 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
float3 permute(float3 x) { return mod289v3(((x * 34.0) + 1.0) * x); }

float snoise(float2 v) {
    const float4 C = float4(0.211324865405187, 0.366025403784439,
                            -0.577350269189626, 0.024390243902439);
    float2 i  = floor(v + dot(v, C.yy));
    float2 x0 = v - i + dot(i, C.xx);
    float2 i1 = (x0.x > x0.y) ? float2(1.0, 0.0) : float2(0.0, 1.0);
    float4 x12 = x0.xyxy + C.xxzz;
    x12.xy -= i1;
    i = mod289v2(i);
    float3 p = permute(permute(i.y + float3(0.0, i1.y, 1.0)) + i.x + float3(0.0, i1.x, 1.0));
    float3 m = max(0.5 - float3(dot(x0, x0), dot(x12.xy, x12.xy), dot(x12.zw, x12.zw)), 0.0);
    m = m * m; m = m * m;
    float3 x = 2.0 * fract(p * C.www) - 1.0;
    float3 h = abs(x) - 0.5;
    float3 ox = floor(x + 0.5);
    float3 a0 = x - ox;
    m *= 1.79284291400159 - 0.85373472095314 * (a0 * a0 + h * h);
    float3 g;
    g.x = a0.x * x0.x + h.x * x0.y;
    g.y = a0.y * x12.x + h.y * x12.y;
    g.z = a0.z * x12.z + h.z * x12.w;
    return 130.0 * dot(m, g);
}

float hash(float3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.zyx + 31.32);
    return fract((p.x + p.y) * p.z);
}

half4 main(float2 fragCoord) {
    float2 vTexCoord = float2(fragCoord.x / uResolution.x, 1.0 - fragCoord.y / uResolution.y);
    float2 uv = clamp((vTexCoord - 0.5) / uScale + 0.5, 0.0, 1.0);

    float t = uTime * 0.05;
    float2 center = uv - 0.5;
    float centerWeight = 1.0 - smoothstep(0.0, 0.7, length(center));
    // The phone's four noise fields, cut to the two that carry the flow: on a watch's GPU the
    // finest pair costs more than it shows at this size.
    float n1 = snoise(uv * 0.42 + float2(t, t * 0.7));
    float n2 = snoise(uv * 0.42 + float2(-t * 0.8, t * 0.5) + float2(50.0, 50.0));
    float2 warp = float2(n1, n2) * centerWeight;
    float2 warpedUV = clamp(uv + warp * uIntensity, 0.0, 1.0);

    float2 texPos = warpedUV * BLUR_SIZE;
    half4 c1 = texCur.eval(texPos);
    half4 c2 = texNext.eval(texPos);
    half4 color = mix(c1, c2, half(uBlend));

    float2 vc = vTexCoord - 0.5;
    float vignette = 1.0 - dot(vc, vc) * 0.3;
    color.rgb *= half(vignette);
    half gray = dot(color.rgb, half3(0.299, 0.587, 0.114));
    color.rgb = mix(half3(gray), color.rgb, half(uSaturation));
    float frame = floor(uTime * 60.0);
    float2 grid = vTexCoord * CANVAS_SIZE - 0.5;
    float2 cell = floor(grid);
    float2 f = grid - cell;
    float2 lo = clamp(cell, float2(0.0), CANVAS_SIZE - 1.0);
    float2 hi = clamp(cell + 1.0, float2(0.0), CANVAS_SIZE - 1.0);
    float noise = mix(
        mix(hash(float3(lo.x, lo.y, frame)), hash(float3(hi.x, lo.y, frame)), f.x),
        mix(hash(float3(lo.x, hi.y, frame)), hash(float3(hi.x, hi.y, frame)), f.x),
        f.y);
    color.rgb += half3(half((noise - 0.5) * uDithering));
    color.rgb = clamp(color.rgb, half3(0.0), half3(1.0));

    half cssGray = dot(color.rgb, half3(0.213, 0.715, 0.072));
    color.rgb = mix(half3(cssGray), color.rgb, half(2.5));
    color.rgb = clamp(color.rgb, half3(0.0), half3(1.0));
    color.rgb *= half(0.65);
    return color;
}
"""
