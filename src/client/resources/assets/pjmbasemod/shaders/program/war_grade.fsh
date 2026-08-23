#version 150

uniform sampler2D DiffuseSampler;
uniform float GradeStrength;
uniform float WarmStrength;
uniform float GlowStrength;

in vec2 texCoord;
in vec2 oneTexel;

out vec4 fragColor;

float luminance(vec3 color) {
    return dot(color, vec3(0.2126, 0.7152, 0.0722));
}

float warmMask(vec3 color) {
    float highest = max(color.r, max(color.g, color.b));
    float lowest = min(color.r, min(color.g, color.b));
    float saturation = (highest - lowest) / max(highest, 0.001);
    float redLead = smoothstep(0.015, 0.22, color.r - color.b);
    float notMagenta = 1.0 - smoothstep(0.04, 0.24, color.b - color.g);
    float visible = smoothstep(0.08, 0.55, luminance(color));
    return clamp(saturation * redLead * notMagenta * visible * 1.7, 0.0, 1.0);
}

vec3 warmEmission(vec2 offset) {
    vec3 sampleColor = texture(DiffuseSampler, texCoord + offset).rgb;
    return sampleColor * warmMask(sampleColor);
}

void main() {
    vec4 source = texture(DiffuseSampler, texCoord);
    float light = luminance(source.rgb);
    vec3 gray = vec3(light);

    vec3 desaturated = mix(gray, source.rgb, 0.36);
    float shadow = 1.0 - smoothstep(0.30, 0.82, light);
    vec3 cold = desaturated * mix(vec3(1.0), vec3(0.88, 0.96, 1.08), 0.25 * shadow);
    cold = (cold - 0.5) * 1.08 + 0.5;
    cold *= mix(0.84, 1.0, smoothstep(0.10, 0.72, light));

    float warm = warmMask(source.rgb);
    vec3 warmColor = mix(gray, source.rgb, 1.22) * vec3(1.12, 1.04, 0.90);
    warmColor *= 1.0 + WarmStrength * (0.08 + 0.16 * light);

    vec2 glowStep = oneTexel * 2.0;
    vec3 glow = warmEmission(vec2(glowStep.x, 0.0));
    glow += warmEmission(vec2(-glowStep.x, 0.0));
    glow += warmEmission(vec2(0.0, glowStep.y));
    glow += warmEmission(vec2(0.0, -glowStep.y));
    glow *= 0.25 * GlowStrength;

    vec3 graded = mix(cold, warmColor, warm) + glow;
    fragColor = vec4(clamp(mix(source.rgb, graded, GradeStrength), 0.0, 1.0), source.a);
}
