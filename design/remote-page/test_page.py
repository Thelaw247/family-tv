"""Tries the page in a browser against a stand-in TV. Needs playwright and Pillow."""
import os
HERE=os.path.dirname(os.path.abspath(__file__))
# The page against a pretend TV: same calls as Server.java
import http.server,json,threading,io,sys
from PIL import Image,ImageDraw
from playwright.sync_api import sync_playwright
S=dict(tv="Living Room TV",screen=True,link="off",linkProblem="",app="Netflix",pkg="com.netflix.ninja",volume=14,max=40,muted=False,console="")
APPS=[("Netflix","com.netflix.ninja","#b00610"),("Prime Video","com.amazon.amazonvideo.livingroom","#0f79af"),("Paramount+","com.cbs.ca","#0a50dc"),("Disney+","com.disney.disneyplus","#12305e"),("Crave","ca.bellmedia.cravetv","#0b8fb5"),("YouTube","com.google.android.youtube.tv","#eee"),("Spotify","com.spotify.tv.android","#1a7f3d"),("CBC Gem","ca.cbc.gem","#a11"),("Plex","com.plexapp.android","#c80")]
import time
SLOW=[0]; batches=[]
log=[]
class H(http.server.BaseHTTPRequestHandler):
    def log_message(s,*a):pass
    def out(s,b,t="application/json",c=200):
        b=b if isinstance(b,bytes) else json.dumps(b).encode(); s.send_response(c); s.send_header("content-type",t); s.end_headers(); s.wfile.write(b)
    def do_GET(s):
        if s.path=="/": return s.out(open(HERE+'/../../phone-remote/app/src/main/assets/index.html').read().replace('%TV%',S['tv']).replace('%KIND%','tv').encode(),"text/html; charset=utf-8")
        if not s.path.startswith("/api"): return s.out(b"","text/plain",404)
        if s.headers.get("X-Webmote-Key")!="k": return s.out({},c=401)
        if s.path=="/api/status": return s.out(S)
        if s.path=="/api/apps": return s.out([dict(label=a,pkg=p) for a,p,_ in APPS])
        if s.path=="/api/inputs": return s.out([dict(id="a/HW5",name="HDMI 1",port="",on=False,console=False),dict(id="a/HW7/x",name="Xbox",port="HDMI 3",on=bool(S["console"]),console=True),dict(id="a/HW2",name="AV",port="",on=False,console=False)])
        if s.path.startswith("/api/icon/"):
            for a,p,c in APPS:
                if s.path.endswith(p):
                    i=Image.new("RGB",(320,180),c); ImageDraw.Draw(i).text((160,90),a,fill="black" if c=="#eee" else "white",anchor="mm",font_size=44); b=io.BytesIO(); i.save(b,"PNG"); return s.out(b.getvalue(),"image/png")
        s.out({},c=404)
    def do_POST(s):
        d=json.loads(s.rfile.read(int(s.headers["content-length"])))
        if s.path=="/api/keys":
            time.sleep(SLOW[0]); batches.append(d["keys"])
            for k in d["keys"].split(","): log.append(("/api/key",{"key":k}))
        else: log.append((s.path,d))
        if s.path=="/api/pair": return s.out({"key":"k"} if d["pin"]=="123456" else {"error":"That PIN isn't right."},c=200 if d["pin"]=="123456" else 403)
        if s.path=="/api/link/finish":
            if d["code"]=="A1B2C3": S["link"]="ready"
            return s.out(dict(ok=S["link"]=="ready",error="" if S["link"]=="ready" else "That code isn't right."))
        s.out({"ok":True,"error":"","real":S["link"]=="ready"})
srv=http.server.ThreadingHTTPServer(("127.0.0.1",8199),H); threading.Thread(target=srv.serve_forever,daemon=True).start()
bad=[]
def ck(n,ok):
    print("ok  " if ok else "FAIL",n); bad.append(n) if not ok else None
with sync_playwright() as p:
    b=p.chromium.launch(); c=b.new_context(viewport=dict(width=390,height=844),device_scale_factor=1.5,has_touch=True,is_mobile=True); g=c.new_page(); err=[]
    g.on("pageerror",lambda e:err.append(str(e))); g.goto("http://127.0.0.1:8199/"); g.wait_for_timeout(500)
    ck("asks the TV to show its PIN",("/api/pair/show",{}) in log); g.screenshot(path="/tmp/r0.png")
    g.fill("#pin","999999"); g.wait_for_timeout(300); ck("wrong PIN explained","right" in g.inner_text("#pairNote"))
    g.fill("#pin","123456"); g.wait_for_timeout(900); ck("paired",g.is_visible("#pad")); g.screenshot(path="/tmp/r1.png")
    n=len(log); bx=g.locator("#pad").bounding_box(); g.mouse.click(bx["x"]+bx["width"]*.5,bx["y"]+bx["width"]*.1); g.wait_for_timeout(300); ck("an arrow in Netflix opens the one-time step",g.is_visible("#linkS")); g.click("#linkS [data-close]"); g.wait_for_timeout(100)
    g.click("#need"); g.click("#linkAsk"); g.wait_for_timeout(300); g.fill("#linkIn","a1b2c3"); g.screenshot(path="/tmp/r2.png"); g.click("#linkGo"); g.wait_for_timeout(2000); ck("arrow step done and gone",not g.is_visible("#need"))
    def key(sel,k):
        n=len(log); g.click(sel); g.wait_for_timeout(120); ck("key "+k,log[n:]==[("/api/key",{"key":k})])
    bx=g.locator("#pad").bounding_box(); W=bx["width"]
    for k,x,y in(("up",.5,.1),("down",.5,.9),("left",.1,.5),("right",.9,.5),("ok",.5,.5)):
        n=len(log); g.mouse.click(bx["x"]+W*x,bx["y"]+W*y); g.wait_for_timeout(120); ck("pad "+k,log[n:]==[("/api/key",{"key":k})])
    for k in("back","home","vol_down","vol_up","mute","rewind","play_pause","forward"): key(f'[data-key={k}]',k)
    n=len(log); g.mouse.move(bx["x"]+W*.5,bx["y"]+W*.9); g.mouse.down(); g.wait_for_timeout(1000); g.mouse.up(); m=len(log)-n; g.wait_for_timeout(400); ck(f"holding an arrow repeats ({m}) and stops",m>3 and len(log)-n<=m+1)
    SLOW[0]=.15; n=len(log); want=[]
    for i in range(40):
        k,x,y=[("down",.5,.9),("right",.9,.5),("ok",.5,.5),("up",.5,.1)][i%4]; want.append(k); g.mouse.click(bx["x"]+W*x,bx["y"]+W*y)
    g.wait_for_timeout(1500); SLOW[0]=0; ck("40 quick presses on slow Wi-Fi: all there, in order",[x[1]["key"] for x in log[n:]]==want)
    n=len(log); g.click("#power"); g.wait_for_timeout(200); ck("a tap on power does nothing",len(log)==n)
    q=g.locator("#power").bounding_box(); g.mouse.move(q["x"]+26,q["y"]+26); g.mouse.down(); g.wait_for_timeout(1050); g.mouse.up(); g.wait_for_timeout(150); ck("a hold turns it off once",log[n:]==[("/api/key",{"key":"off"})])
    g.wait_for_timeout(4400); ck("stays off while the TV catches up",g.evaluate("document.getElementById('app').classList.contains('off')")); g.screenshot(path="/tmp/off.png")
    g.click("#power"); g.wait_for_timeout(150); ck("a tap turns it on",log[-1]==("/api/key",{"key":"on"}))
    n=len(log); g.click("#shelf button >> nth=0"); g.wait_for_timeout(150); ck("shelf opens Netflix",log[-1]==("/api/launch",{"pkg":"com.netflix.ninja"}))
    g.click("#appsBtn"); g.wait_for_timeout(500); ck("all apps listed",g.locator("#apps button").count()==len(APPS)); g.screenshot(path="/tmp/r3.png"); g.click("#apps button >> nth=6"); g.wait_for_timeout(150); ck("opens any app",log[-1][1]=={"pkg":APPS[6][1]})
    g.click("#findBtn"); g.type("#findIn","ab",delay=20); n=len(log); g.wait_for_timeout(2300); ck("typing waits for Send",len(log)==n or not any(x[0]=="/api/find" for x in log[n:])); g.fill("#findIn","The Office"); g.screenshot(path="/tmp/talk.png"); g.wait_for_timeout(2200); ck("find a show",log[-1]==("/api/find",{"text":"The Office"}) and not g.is_visible("#findS"))
    g.click("#typeBtn"); g.wait_for_timeout(100); ck("typing starts clean",log[-1]==("/api/text",{"text":""})); g.fill("#typeIn","hey"); g.wait_for_timeout(350); ck("typing goes over",log[-1]==("/api/text",{"text":"hey"})); g.keyboard.press("Enter"); g.wait_for_timeout(200); ck("enter",log[-1][1].get("enter") is True)
    S["update"]="ready"; g.wait_for_timeout(4200); ck("shows an update is ready","news" in g.get_attribute("#fixBtn","class")); g.click("#fixBtn"); g.screenshot(path="/tmp/fix.png"); g.click("#upd"); g.wait_for_timeout(100); ck("asks for it",log[-1][0]=="/api/update"); S["update"]=""; g.wait_for_timeout(1900); ck("says when it is done","up to date" in g.inner_text("#updWhy")); g.click("#fresh"); g.wait_for_timeout(200); ck("start fresh",log[-1][0]=="/api/fresh"); g.wait_for_timeout(2700); ck("wakes again",not g.evaluate("document.getElementById('app').classList.contains('off')"))
    S["console"]="a/HW7/x"; g.wait_for_timeout(4300); ck("goes green with the Xbox on",g.evaluate("document.documentElement.className")=="game"); g.wait_for_timeout(2500); g.screenshot(path="/tmp/r4.png")
    g.locator("#fixS [data-close]").click() if g.locator("#fixS").is_visible() else None; g.click("#fixBtn"); g.click("#jar"); g.wait_for_timeout(150); ck("switches our look off",log[-1]==("/api/jarvis",{"on":"no"})); S["jarvis"]=False; g.wait_for_timeout(4200); g.click("#fixBtn"); ck("then offers it back","look on" in g.inner_text("#jar")); g.screenshot(path="/tmp/more.png"); g.click("#jar"); g.wait_for_timeout(150); ck("and on again",log[-1]==("/api/jarvis",{"on":"yes"})); S["jarvis"]=True; g.wait_for_timeout(4200)
    g.click("#xbox"); g.wait_for_timeout(150); ck("Xbox button switches",log[-1]==("/api/input",{"id":"a/HW7/x"}))
    g.click("#inBtn"); g.wait_for_timeout(400); g.screenshot(path="/tmp/r5.png"); g.click("#inputs button >> nth=1"); g.wait_for_timeout(150); ck("any input switches",log[-1][0]=="/api/input")
    seen=lambda:g.evaluate("()=>['u','d','l','r'].every(i=>{const p=document.getElementById('pad').getBoundingClientRect(),r=document.querySelector('#'+i+' svg').getBoundingClientRect();return r.width>=18&&r.left>=p.left&&r.right<=p.right&&r.top>=p.top&&r.bottom<=p.bottom&&(i==='u'?r.bottom<p.top+p.height*.3:i==='d'?r.top>p.top+p.height*.7:i==='l'?r.right<p.left+p.width*.3:r.left>p.left+p.width*.7)})")
    ck("all four arrows show",seen())
    for h in(667,568):
        g.set_viewport_size(dict(width=375 if h>600 else 320,height=h)); g.wait_for_timeout(300)
        o=g.evaluate("""()=>{const a=document.getElementById('app'),p=document.getElementById('panel').getBoundingClientRect(),d=document.getElementById('pad').getBoundingClientRect();return [p.bottom<=innerHeight,d.width,document.documentElement.scrollWidth<=innerWidth]}"""); ck("arrows show",seen()); ck(f"fits {h}px tall phone {o}",o[0] and o[1]>=130 and o[2]); g.screenshot(path=f"/tmp/s{h}.png")
    ck("no page errors "+str(err),not err); b.close()
im=[Image.open(f"/tmp/r{i}.png").convert("RGB").resize((390,844)) for i in range(6)]
o=Image.new("RGB",(1170,1688))
for i,x in enumerate(im): o.paste(x,(i%3*390,i//3*844))
o.save("/tmp/r.png"); print("FAILED" if bad else "ALL OK")
