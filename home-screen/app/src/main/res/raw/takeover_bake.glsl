#version 300 es
// Once, when the maps are loaded: everything about a spot that never changes, so each frame looks it up in two reads.
precision highp float;precision highp sampler2D;
uniform sampler2D T,V,N;uniform vec2 res;
layout(location=0) out vec4 g;     // when it is taken over, which way that spreads, the vein there
layout(location=1) out vec4 h;     // the vein's slope, and two grains of noise
void main(){vec2 uv=gl_FragCoord.xy/res,px=uv*vec2(1920.,1080.),e=vec2(3.2/1920.,0.),f=vec2(0.,3.2/1080.);
 float t=texture(T,uv).r,v=texture(V,uv).r;
 vec2 gn=vec2(texture(T,uv+e).r-t,texture(T,uv+f).r-t);gn/=length(gn)+1e-4;
 g=vec4(t,gn,v);
 h=vec4(texture(V,uv+e).r-v,texture(V,uv+f).r-v,texture(N,px/110.).r-.5,texture(N,px/38.).g-.5);}
