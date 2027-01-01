#version 150

noperspective in float lateral;
in float visibility;
flat in vec4 lamp;
out vec4 fragColor;

void main() {
    // Aircraft centre lines have priority over width boundaries. Keep the
    // coloured surround on snow and concrete, and a soft falloff over dark ground.
    float primary = step(.8,lamp.a);
    float width = mix(2.0, 3.4, primary);
    float x = abs(lateral);
    float aa = max(.25, .5 * fwidth(lateral));
    float beam = 1. - smoothstep(width-aa, width+aa, x);
    float centre = 1. - smoothstep(.07*width, .69*width, x);
    float reach = max(0., x-width) * mix(.31,.215,primary);
    float haze = max(0.,1.-reach*.62);
    float glow = haze * haze * mix(.58,.86,primary);
    vec3 hue = clamp((lamp.rgb - .52) * 1.75 + .48, 0., 1.);
    vec3 light = mix(hue, vec3(1.), centre*.77);
    // A narrow contrast band keeps the amber/cyan light visible above
    // a bright concrete slab. Outside it, the tint tapers to transparent.
    float rim = 1. - smoothstep(width+.15, width+1.6, x);
    vec3 rgb = mix(hue * (1. - .62 * rim), light, beam);
    fragColor = vec4(rgb, visibility * mix(glow, mix(.83, 1., primary), beam));
}
