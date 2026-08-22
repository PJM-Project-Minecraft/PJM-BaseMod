#version 150

uniform sampler2D DiffuseSampler;
uniform vec2 Direction;
uniform float Radius;

in vec2 texCoord;
in vec2 oneTexel;

out vec4 fragColor;

void main() {
    vec4 center = texture(DiffuseSampler, texCoord);
    vec2 stepOffset = oneTexel * Direction * max(Radius, 0.0);

    vec3 color = center.rgb * 0.227027;
    color += texture(DiffuseSampler, texCoord + stepOffset * 1.384615).rgb * 0.316216;
    color += texture(DiffuseSampler, texCoord - stepOffset * 1.384615).rgb * 0.316216;
    color += texture(DiffuseSampler, texCoord + stepOffset * 3.230769).rgb * 0.070270;
    color += texture(DiffuseSampler, texCoord - stepOffset * 3.230769).rgb * 0.070270;

    fragColor = vec4(color, center.a);
}
