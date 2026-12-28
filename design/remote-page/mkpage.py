"""Builds the phone remote's page (phone-remote/app/src/main/assets/index.html) from page.html."""
import os
H=os.path.dirname(os.path.abspath(__file__))
import base64,json
b=lambda w:'data:font/woff2;base64,'+base64.b64encode(open(f'{H}/fonts/lexend-latin-{w}-normal.woff2','rb').read()).decode()
s=open(f'{H}/page.html').read(); pl=json.load(open(f'{H}/plants.json'))
for w in (300,400,500): s=s.replace(f'@F{w}@',b(w))
v=json.load(open(f'{H}/vines.json'))
for i in range(4): s=s.replace(f'@V{i}@',v[i])
s=s.replace('@ART@',json.dumps({k:'data:image/webp;base64,'+base64.b64encode(open(f'{H}/orb/{k}.webp','rb').read()).decode() for k in ['glow','beam','core','arcs_a','arcs_b','outer','dots','hash','sphere']}))
s=s.replace('@FERN@',pl[0]).replace('@VINE@',pl[2]).replace('<svg class="i">','<svg class="i" viewBox="0 0 24 24">')
assert '%TV%' in s and '@F' not in s.replace('@font','')
open(f'{H}/../../phone-remote/app/src/main/assets/index.html','w').write(s); print(len(s))
