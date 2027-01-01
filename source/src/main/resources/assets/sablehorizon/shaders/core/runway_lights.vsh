#version 150

in vec3 Position;
in vec4 Color;
in vec3 Normal;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec2 ScreenSize;
uniform float FogStart;
uniform float FogEnd;

noperspective out float lateral;
out float visibility;
flat out vec4 lamp;

void main() {
    // Project the segment tangent homogeneously. No divide by w near the
    // camera or endpoint flip as a line crosses the eye plane.
    vec4 view = ModelViewMat * vec4(Position, 1.);
    vec4 clip = ProjMat * view;
    vec4 tangent = ProjMat * (ModelViewMat * vec4(Normal, 0.));
    vec2 delta = (tangent.xy * clip.w - clip.xy * tangent.w) * ScreenSize;
    vec2 n = vec2(-delta.y, delta.x) * inversesqrt(max(1e-14, dot(delta,delta)));
    float unit = clamp(ScreenSize.y / 1080., .85, 2.5);
    lateral = (gl_VertexID % 2 == 0 ? 11. : -11.);
    clip.xy += n * (2. * lateral * unit * clip.w) / ScreenSize;
    gl_Position = clip;
    lamp = Color;
    visibility = 1. - smoothstep(FogStart, max(FogEnd,FogStart + 1.), length(view.xyz));
}
