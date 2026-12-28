// Veins by space colonisation from the orb's rim, then an eikonal "creep" out of them: when each spot is taken over.
#include <stdio.h>
#include <stdlib.h>
#include <math.h>
#include <string.h>
#define W 960
#define H 540
#define N 60000
static float X[N],Y[N],TT[N],TH[N],BR[N];static int P[N],K[N];static int n;
static unsigned long long s=88172645463325252ULL;static float rnd(){s^=s<<13;s^=s>>7;s^=s<<17;return (s%1000003)/1000003.f;}
static float hsh(int x,int y,int k){unsigned h=x*374761393u+y*668265263u+k*1274126177u;h=(h^(h>>13))*1274126177u;return ((h^(h>>16))&0xffffff)/(float)0xffffff;}
static float noise(float x,float y,int k){int i=floorf(x),j=floorf(y);float u=x-i,v=y-j;u=u*u*(3-2*u);v=v*v*(3-2*v);
 return (hsh(i,j,k)*(1-u)+hsh(i+1,j,k)*u)*(1-v)+(hsh(i,j+1,k)*(1-u)+hsh(i+1,j+1,k)*u)*v;}
static float fbm(float x,float y,int k){float a=.5,r=0;for(int o=0;o<5;o++){r+=a*noise(x,y,k+o);x*=2.03;y*=2.03;a*=.5;}return r;}
static float T[W*H];static unsigned char st[W*H];static int heap[W*H*4],hn,pos[W*H];
static void up(int i){while(i>0){int p=(i-1)/2;if(T[heap[p]]<=T[heap[i]])break;int t=heap[p];heap[p]=heap[i];heap[i]=t;pos[heap[p]]=p;pos[heap[i]]=i;i=p;}}
static void dn(int i){for(;;){int c=2*i+1;if(c>=hn)break;if(c+1<hn&&T[heap[c+1]]<T[heap[c]])c++;if(T[heap[i]]<=T[heap[c]])break;int t=heap[c];heap[c]=heap[i];heap[i]=t;pos[heap[c]]=c;pos[heap[i]]=i;i=c;}}
static void put(int q){if(st[q]!=1){st[q]=1;heap[hn]=q;pos[q]=hn;hn++;}up(pos[q]);}
int main(){float cx=480,cy=232.5,R=57;int A=5200;float*ax=malloc(A*4),*ay=malloc(A*4),*ad=malloc(A*4);int*an=malloc(A*4);
 int a=0;for(int tr=0;tr<900000&&a<A;tr++){float x=rnd()*(W+80)-40,y=rnd()*(H+80)-40;if(hypotf(x-cx,y-cy)<R+8)continue;int ok=1;for(int i=0;i<a&&ok;i++)if(hypotf(x-ax[i],y-ay[i])<9.5)ok=0;if(ok){ax[a]=x;ay[a]=y;ad[a]=1e9;an[a]=-1;a++;}}
 A=a;int S=17;for(int i=0;i<S;i++){float t=6.28318f*(i+.55f*rnd())/S;X[n]=cx+R*cosf(t);Y[n]=cy+R*sinf(t);P[n]=-1;n++;}
 int nw=0;float*dx=calloc(N,4),*dy=calloc(N,4);int*dc=calloc(N,4);
 for(int it=0;it<1500;it++){for(int i=0;i<A;i++)if(ad[i]>=0)for(int k=nw;k<n;k++){float d=hypotf(ax[i]-X[k],ay[i]-Y[k]);if(d<ad[i]){ad[i]=d;an[i]=k;}}
  nw=n;memset(dc,0,n*4);memset(dx,0,n*4);memset(dy,0,n*4);
  for(int i=0;i<A;i++)if(ad[i]>=0){if(ad[i]<5){ad[i]=-1;continue;}if(ad[i]>150)continue;int k=an[i];dx[k]+=(ax[i]-X[k])/ad[i];dy[k]+=(ay[i]-Y[k])/ad[i];dc[k]++;}
  int m=n;for(int k=0;k<m&&n<N;k++)if(dc[k]){float x=dx[k],y=dy[k];float an2=(fbm(X[k]*.03f,Y[k]*.03f,9)-.48f)*9;float l=hypotf(x,y)+1e-6;x=x/l+.8f*cosf(an2)+.25f*(rnd()-.5f);y=y/l+.8f*sinf(an2)+.25f*(rnd()-.5f);l=hypotf(x,y)+1e-6;
   if(K[k]>3)continue;X[n]=X[k]+2.4f*x/l;Y[n]=Y[k]+2.4f*y/l;P[n]=k;K[k]++;n++;}
  if(n==m)break;}
 // pipe model: a vein is as thick as what it feeds
 for(int i=0;i<n;i++)TH[i]=0;for(int i=n-1;i>=0;i--){if(TH[i]==0)TH[i]=1;if(P[i]>=0)TH[P[i]]+=TH[i];}
 for(int r=0;r<14;r++)for(int i=S;i<n;i++){int p=P[i];if(p<0||P[p]<0)continue;X[p]+=.22f*((X[i]+X[P[p]])/2-X[p])/K[p];Y[p]+=.22f*((Y[i]+Y[P[p]])/2-Y[p])/K[p];}
 for(int i=0;i<n;i++)BR[i]=P[i]<0?.72f+.85f*rnd():(K[P[i]]>1?BR[P[i]]*(.86f+.26f*rnd()):BR[P[i]]);for(int i=0;i<n;i++)BR[i]=fminf(1.75f,fmaxf(.55f,BR[i]));
 for(int i=0;i<n;i++){float r=.34f*powf(TH[i],.36f);TH[i]=r>4.6f?4.6f:r;if(P[i]<0)TT[i]=.10f*rnd();else{float d=hypotf(X[i]-X[P[i]],Y[i]-Y[P[i]]);float v=.42f+.40f*powf(TH[i],.9f);TT[i]=TT[P[i]]+d/(v*250*BR[i]);}}
 for(int i=0;i<W*H;i++)T[i]=1e9;
 for(int i=S;i<n;i++){int p=P[i];for(int q=0;q<6;q++){float u=q/6.f;int x=X[p]+(X[i]-X[p])*u,y=Y[p]+(Y[i]-Y[p])*u;if(x<0||y<0||x>=W||y>=H)continue;float t=TT[p]+(TT[i]-TT[p])*u;if(t<T[y*W+x])T[y*W+x]=t;}}
 for(int y=0;y<H;y++)for(int x=0;x<W;x++){float d=hypotf(x-cx,y-cy);if(d<R)T[y*W+x]=0;}
 for(int i=0;i<W*H;i++)if(T[i]<1e8)put(i);
 while(hn){int q=heap[0];hn--;heap[0]=heap[hn];pos[heap[0]]=0;if(hn)dn(0);st[q]=2;int x=q%W,y=q/W;
  for(int k=0;k<4;k++){int x2=x+(k==0)-(k==1),y2=y+(k==2)-(k==3);if(x2<0||y2<0||x2>=W||y2>=H)continue;int r=y2*W+x2;if(st[r]==2)continue;
   float a1=1e9,b1=1e9;if(x2>0)a1=fminf(a1,T[r-1]);if(x2<W-1)a1=fminf(a1,T[r+1]);if(y2>0)b1=fminf(b1,T[r-W]);if(y2<H-1)b1=fminf(b1,T[r+W]);
   float f=.018f+.075f*powf(fbm(x2*.055f,y2*.055f,40),1.6f)*1.6f;float lo=fminf(a1,b1),hi=fmaxf(a1,b1),t=hi-lo>=f?lo+f:(a1+b1+sqrtf(2*f*f-(a1-b1)*(a1-b1)))/2;
   if(t<T[r]){T[r]=t;put(r);}}}
 // veins at full size: round profile
 int w=1920,h=1080;unsigned char*V=calloc(w*h,1);for(int i=S;i<n;i++){int p=P[i];float x0=X[p]*2,y0=Y[p]*2,x1=X[i]*2,y1=Y[i]*2,r0=TH[p]*2,r1=TH[i]*2,rm=fmaxf(r0,r1)+1.5f;
  for(int y=fmaxf(0,fminf(y0,y1)-rm);y<=fminf(h-1,fmaxf(y0,y1)+rm);y++)for(int x=fmaxf(0,fminf(x0,x1)-rm);x<=fminf(w-1,fmaxf(x0,x1)+rm);x++){float ex=x1-x0,ey=y1-y0,l=ex*ex+ey*ey+1e-6,u=((x-x0)*ex+(y-y0)*ey)/l;u=u<0?0:u>1?1:u;float d=hypotf(x-x0-ex*u,y-y0-ey*u),r=r0+(r1-r0)*u+.6f;if(d<r){float z=sqrtf(1-d*d/(r*r))*fminf(1,.42f+r*.11f);int c=255*z;if(c>V[y*w+x])V[y*w+x]=c;}}}
 float mx=0;for(int i=0;i<W*H;i++)if(T[i]>mx)mx=T[i];fprintf(stderr,"nodes %d attractors %d max %.3f\n",n,A,mx);
 FILE*f=fopen("t.f32","wb");fwrite(T,4,W*H,f);fclose(f);f=fopen("v.u8","wb");fwrite(V,1,w*h,f);fclose(f);}
