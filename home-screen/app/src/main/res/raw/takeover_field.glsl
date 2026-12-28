#version 300 es
// First pass, small: how long ago each spot was taken over, and what the goo there looks like.
precision highp float;precision highp sampler2D;
uniform sampler2D G,H,N;uniform float front,dir,time,act;uniform vec2 res;
layout(location=0) out vec4 look;     // light to add, and how much of the picture shows through
layout(location=1) out vec4 place;    // age, how the picture (ahead) or the veins (behind) are pushed, light in the veins
void main(){vec2 uv=gl_FragCoord.xy/res;float t0=texture(G,uv).r;
 look=vec4(0.,0.,0.,1.);
 if(t0-front>(dir>0.?.26:.46)){place=vec4(front-t0,0.,0.,0.);return;}      // nowhere near it yet
 vec2 px=uv*vec2(1920.,1080.),n1=texture(N,px/1500.+time*.012).rg-.5,n2=texture(N,px/330.-time*.03).rg-.5;
 vec2 warp=(n1*.016+n2*.005)*act;vec4 g=texture(G,uv+warp),h=texture(H,uv+warp);
 float t=g.x,n3=h.z,n4=h.w,v=g.w;vec2 gn=g.yz,gv=h.xy;
 if(dir>0.){
  float a=front-t-(n3*.022+n4*.010);
  if(a<-.17){place=vec4(a,0.,0.,0.);return;}
  float run=pow(.5+.5*sin(t*34.-time*6.),10.),slow=pow(.5+.5*sin(t*15.-time*1.7),12.);
  if(a>.75){place=vec4(a,warp,exp(-a*3.4)*.95+run*.55*exp(-a*1.1)+(.05+.30*slow)*exp(-t*2.6));return;}   // long since soaked in
  if(a<0.){float near=smoothstep(-.075,0.,a);near*=near;
   look=vec4(vec3(.10,.95,.35)*exp(a*46.)*.32,1.-.72*near);place=vec4(a,-gn*near*vec2(20./1920.,20./1080.),0.);return;}
  float rise=smoothstep(0.,.045,a);
  vec3 nrm=normalize(vec3(-gn*(1.-rise)*1.7-gv*3.1-n2*.55*rise-vec2(n3,n4)*.35,1.));
  float d=max(dot(nrm,normalize(vec3(-.249,-.360,.899))),0.),d2=d*d,d8=d2*d2*d2*d2,d32=d8*d8*d8*d8,fr=pow(1.-nrm.z,1.6);
  vec3 goo=vec3(.002,.016,.008)+vec3(.02,.20,.08)*d8*d*.55+vec3(.72,1.,.82)*d32*d8*.85+vec3(.05,.75,.26)*fr*.55;
  float clear=smoothstep(.10,.30,a+n2.x*.16+n3*.08+(1.-act)*.5);
  look=vec4(goo*(1.-clear),clear);
  place=vec4(a,warp,exp(-a*3.4)*.95*rise+run*.55*exp(-a*1.1)+(.05+.30*slow)*exp(-t*2.6)*clear);
 }else{
  float a=front-t-(n3*.011+n4*.005)-(n1.x*.14+n2.x*.17+n3*.05)*smoothstep(0.,.12,t);
  if(a<-.17){place=vec4(a,0.,0.,0.);return;}
  if(a<0.){float hz=smoothstep(-.16,0.,a);look=vec4(vec3(1.,.36,.10)*hz*hz*.34,1.);place=vec4(a,n2*hz*.013,0.);return;}
  float ch=1.-smoothstep(.015,.20,a+n3*.07),mixed=ch*ch*(3.-2.*ch);
  vec3 coal=vec3(.020,.012,.008)+vec3(1.,.30,.05)*(v*1.5+smoothstep(.10,.34,abs(n4)+abs(n3)*.6)*.35)*exp(-a*13.);
  look=vec4(coal*mixed,1.-mixed);
  place=vec4(a,mix(warp,gn*vec2(9./1920.,9./1080.),ch),(1.-ch)*(.10+.5*pow(.5+.5*sin(t*30.+time*11.),8.))*exp(-t*.9));
 }}
