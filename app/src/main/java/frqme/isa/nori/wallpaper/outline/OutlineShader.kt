package frqme.isa.nori.wallpaper.outline

/**
 * The transition, as AGSL. Both pictures and both maps are fitted to the screen already, so a
 * picture's pixel is the screen's pixel. [progress] runs 0..1 over the whole change.
 *
 * Style (how the subject arrives): 0 pen, 1 cut-out, 2 ink, 3 silhouette.
 * Reveal (how the rest follows): 0 outward, 1 clock hand, 2 iris, 3 sweep, 4 dissolve.
 */
internal object OutlineShader {
    const val AGSL = """
uniform shader oldPic;
uniform shader newPic;
uniform shader fieldSoft;
uniform shader fieldHard;
uniform shader orderMap;
uniform float2 size;
uniform float2 mapSize;
uniform float progress;
uniform float lineW;
uniform float sdRange;
uniform float3 ink;
uniform float2 subject;
uniform float style;
uniform float reveal;

const float CELL = 4.0;

float ease(float x) {
    x = clamp(x, 0.0, 1.0);
    return x * x * (3.0 - 2.0 * x);
}

float span(float t, float a, float b) {
    return ease((t - a) / (b - a));
}

float2 zoomed(float2 p, float z) {
    float2 c = size * 0.5;
    return c + (p - c) / z;
}

float scatter(float2 q) {
    return fract(sin(dot(q, float2(12.9898, 78.233))) * 43758.5453);
}

float arrivalAt(float2 p) {
    float rough = orderMap.eval(p).r;
    if (reveal < 0.5) {
        return rough;
    }
    float aspect = size.x / size.y;
    float2 uv = p / size;
    float2 d = (uv - subject) * float2(aspect, 1.0);
    float reach = max(length(max(subject, 1.0 - subject) * float2(aspect, 1.0)), 0.001);
    if (reveal < 1.5) {
        float turn = length(d) < 0.00001 ? 0.0 : atan(d.x, -d.y);
        return clamp(fract(turn / 6.2831853 + 1.0) * 0.94 + rough * 0.06, 0.0, 1.0);
    }
    if (reveal < 2.5) {
        return clamp(length(d) / reach * 0.95 + rough * 0.05, 0.0, 1.0);
    }
    if (reveal < 3.5) {
        float side = subject.x < 0.5 ? uv.x : 1.0 - uv.x;
        float slant = 0.2 * (uv.y - 0.5);
        return clamp((side + slant + 0.1) / 1.3 * 0.94 + rough * 0.06, 0.0, 1.0);
    }
    return clamp(scatter(floor(p / 14.0)) * 0.65 + length(d) / reach * 0.35, 0.0, 1.0);
}

half4 main(float2 p) {
    float t = progress;
    float3 old = oldPic.eval(p).rgb;
    bool cut = style > 0.5 && style < 1.5;

    // The subject settles in from a touch larger; the rest a little less.
    float zs = 1.0 + (cut ? 0.05 : 0.03) * (1.0 - ease(cut ? t / 0.5 : t));
    float zr = 1.0 + 0.015 * (1.0 - ease(t));

    float2 ps = zoomed(p, zs);
    half4 f = fieldSoft.eval(ps);
    float sd = (f.b * 2.0 - 1.0) * sdRange * (size.x / mapSize.x) * zs;
    float inside = clamp(0.5 - sd, 0.0, 1.0);
    float core = clamp(0.5 - (abs(sd) - lineW * 0.5), 0.0, 1.0);
    float lineOrder = fieldHard.eval(ps).r;

    float2 cell = (floor(p / CELL) + 0.5) * CELL;
    float3 subj = newPic.eval(ps).rgb;
    float3 rest = newPic.eval(zoomed(p, zr)).rgb;

    float subjCover = 0.0;
    float restCover = 0.0;
    float lineAmount = 0.0;
    float dim = 0.0;

    if (style < 0.5) {
        // Pen: two pens trace the edge, then the subject fills in crisp cells from its edge inward.
        float fill = span(t, 0.38, 0.66) * 1.04 - 0.02;
        subjCover = fieldSoft.eval(zoomed(cell, zs)).g <= fill ? 1.0 : 0.0;
        float front = span(t, 0.5, 0.97) * 1.04 - 0.02;
        restCover = arrivalAt(zoomed(cell, zr)) <= front ? 1.0 : 0.0;
        float drawn = clamp(t / 0.38, 0.0, 1.0);
        if (lineOrder > 0.0 && lineOrder <= drawn) {
            lineAmount = core * (1.0 - span(t, 0.58, 0.82));
        }
        dim = 0.32 * span(t, 0.0, 0.1);
    } else if (cut) {
        // Cut-out: the subject lifts in whole over the dimmed old picture, ringed by its line.
        subjCover = span(t, 0.04, 0.3);
        float front = span(t, 0.4, 0.96) * 1.08 - 0.03;
        restCover = clamp((front - arrivalAt(p)) / 0.035, 0.0, 1.0);
        lineAmount = core * span(t, 0.04, 0.24) * (1.0 - span(t, 0.45, 0.67));
        dim = 0.4 * span(t, 0.0, 0.15);
    } else if (style < 2.5) {
        // Ink: the pen draws, then ink floods inward and leaves a wet edge in the line colour.
        float flood = span(t, 0.15, 0.58) * 1.22 - 0.03 - f.g;
        subj = mix(subj, ink, (1.0 - smoothstep(0.0, 0.12, flood)) * 0.8);
        subjCover = clamp(flood / 0.05, 0.0, 1.0);
        float floodRest = span(t, 0.36, 0.96) * 1.2 - 0.03 - arrivalAt(zoomed(p, zr));
        rest = mix(rest, ink, (1.0 - smoothstep(0.0, 0.1, floodRest)) * 0.5);
        restCover = clamp(floodRest / 0.04, 0.0, 1.0);
        float drawn = clamp(t / 0.3, 0.0, 1.0);
        if (lineOrder > 0.0 && lineOrder <= drawn) {
            lineAmount = core * (1.0 - span(t, 0.52, 0.78));
        }
        dim = 0.3 * span(t, 0.0, 0.12);
    } else {
        // Silhouette: a flat shape in the line colour develops into the picture.
        subj = mix(ink, subj, span(t, 0.3, 0.62));
        subjCover = span(t, 0.03, 0.22);
        float front = span(t, 0.5, 0.97) * 1.03 - 0.015;
        restCover = arrivalAt(zoomed(cell, zr)) <= front ? 1.0 : 0.0;
        dim = 0.42 * span(t, 0.0, 0.12);
    }

    // Each side is exact at full cover, so the last frame is the new picture with no seam.
    float3 base = old * (1.0 - dim * (1.0 - span(t, 0.8, 1.0)));
    float3 subjOut = mix(base, subj, subjCover);
    float3 restOut = mix(base, rest, restCover);
    float3 col = mix(restOut, subjOut, inside);
    col = mix(col, ink, lineAmount);
    return half4(half3(col), 1.0);
}
"""
}
