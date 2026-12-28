#version 300 es
// Afterwards: only the light running in the veins, over the live screen. L says how bright each moment of the map is.
precision highp float;precision highp sampler2D;
uniform sampler2D T,V,L;uniform vec2 res;out vec4 o;
void main(){vec2 uv=gl_FragCoord.xy/res;uv.y=1.-uv.y;
 o=vec4(vec3(.16,1.,.42)*(texture(V,uv).r*texture(L,vec2(texture(T,uv).r*(511./512.)/1.1+.5/512.,.5)).r),0.);}
