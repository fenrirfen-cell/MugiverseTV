import sys,glob,time; sys.path.insert(0,'.')
import tvfake as tv
from playwright.sync_api import sync_playwright
port=tv.start()
exe=glob.glob('/opt/pw-browsers/chromium-*/chrome-linux*/chrome')[0]
# what is heard, against where the TV is: each scheduled piece's show time vs. the TV's own place at that very moment
JS="""()=>{const o=__log.splice(0);return o}"""
with sync_playwright() as p:
    b=p.chromium.launch(executable_path=exe,args=['--autoplay-policy=no-user-gesture-required'])
    pg=b.new_page(viewport={'width':390,'height':780},device_scale_factor=2); errs=[]
    pg.on('pageerror',lambda e:errs.append(str(e)))
    pg.goto(f'http://127.0.0.1:{port}/l/abc'); pg.screenshot(path='/tmp/p1.png')
    pg.evaluate("()=>{window.__log=[];window.__heard=(m,when,rate,long)=>__log.push([m,performance.now()+(when-ctx.currentTime)*1000+(ctx.outputLatency||ctx.baseLatency||0)*1000,rate,long])}")
    pg.click('#go')
    def delta(): # page clock -> TV clock
        best=None
        for _ in range(15):
            a=tv.T(); x=pg.evaluate('performance.now()'); c=tv.T()
            if best is None or c-a<best[0]: best=(c-a,(a+c)/2-x)
        return best[1]
    def check(name,wait,settle=1.5):
        time.sleep(settle); pg.evaluate(JS); time.sleep(wait); d=delta(); L=pg.evaluate(JS); 
        e=[m-tv.show.pos(at+d) for m,at,r,l in L]
        gaps=[L[i+1][1]-(L[i][1]+L[i][3]*1000/L[i][2]) for i in range(len(L)-1)]
        print(f"{name}: pieces {len(L)}", f"off avg {sum(e)/len(e):.1f} worst {max(e,key=abs):.1f} ms, biggest hole {max(gaps,key=abs):.1f} ms" if e else 'silent', pg.inner_text('#status'))
    check('start',5); pg.screenshot(path='/tmp/p2.png')
    tv.show.seek(400000); check('after a jump',4,3)
    tv.show.play(False); check('paused',1.5,.6); tv.show.play(True); check('after pause',4)
    tv.extra['jitter']=12; check('uneven TV',6)
    tv.extra['jitter']=0; pg.click('#more'); check('slider +20 (want +20)',3)
    print('errors',errs); b.close()
