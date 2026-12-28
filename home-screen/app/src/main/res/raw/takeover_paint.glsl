#version 300 es
// Second pass, large: the sharp parts. The screen before and after, the edge between them, and the veins.
precision highp float;precision highp sampler2D;
uniform sampler2D A,B,V,E,F;uniform float dir;uniform vec2 res;out vec4 o;
void main(){vec2 uv=gl_FragCoord.xy/res;uv.y=1.-uv.y;
 vec4 f=texture(F,uv);float a=f.x,aa=clamp(fwidth(a),.0008,.02);
 if(a<-.2){o=vec4(texture(A,uv).rgb,1.);return;}
 float soft=dir>0.?0.:1.-smoothstep(.015,.20,a);
 vec2 after=uv+f.yz*soft*soft;vec3 col;
 float side=smoothstep(-aa,aa,a);
 if(a<=-aa)col=texture(A,uv+f.yz).rgb;
 else{col=texture(B,after).rgb;if(a<aa)col=mix(texture(A,uv).rgb,col,side);}
 if(a<(dir>0.?.75:.35)){vec4 e=texture(E,uv);col=col*e.a+e.rgb;}
 if(a>-aa)col+=vec3(.16,1.,.42)*(texture(V,uv+f.yz).r*f.w*side);
 if(abs(a)<.2){float thin=max(dir>0.?.0065:.0085,aa*.8),line=exp(-a*a/(thin*thin));
  if(dir>0.)col+=side*(vec3(.55,1.,.70)*line*1.1+vec3(.08,.85,.3)*exp(-abs(a)*70.)*.5);
  else col+=vec3(1.,.78,.45)*line*1.15+vec3(1.,.34,.06)*exp(-abs(a)*42.)*.62;}
 o=vec4(col,1.);}
