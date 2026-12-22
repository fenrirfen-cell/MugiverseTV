# A stand-in TV: serves the real page, speaks the same messages, sends a click every second of the "show".
import socket,threading,time,json,base64,hashlib,struct,array,math,random
page=open('../../app/src/main/assets/mugi_listen.html','rb').read()
OFF=5_000_000.0
T=lambda: time.perf_counter()*1000+OFF
class Show:
    def __init__(s): s.p=100000.0; s.at=T(); s.on=True
    def pos(s,now=None): return s.p+((now or T())-s.at if s.on else 0)
    def seek(s,p): s.p=p; s.at=T()
    def play(s,on): s.p=s.pos(); s.at=T(); s.on=on
show=Show(); extra={'jitter':0}
def pcm(p,ms=100,rate=48000):
    n=rate*ms//1000; a=array.array('h',bytes(n*4))
    for i in range(n):
        m=(p+i*1000/rate)%1000
        if m<4: a[2*i]=a[2*i+1]=int(20000*math.sin(i*0.4))
    return struct.pack('<dII',p,rate,0)+a.tobytes()
def frame(b,op): 
    l=len(b); h=bytes([0x80|op])+(bytes([l]) if l<126 else b'\x7e'+struct.pack('>H',l) if l<65536 else b'\x7f'+struct.pack('>Q',l)); return h+b
def handle(c):
    f=c.makefile('rb'); req=f.readline().decode(); H={}
    while (l:=f.readline().strip()): k,v=l.decode().split(':',1); H[k.lower()]=v.strip()
    if 'upgrade' not in H.get('connection','').lower():
        c.sendall(b'HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: %d\r\nConnection: close\r\n\r\n'%len(page)+page); c.close(); return
    a=base64.b64encode(hashlib.sha1((H['sec-websocket-key']+'258EAFA5-E914-47DA-95CA-C5AB0DC85B11').encode()).digest()).decode()
    c.sendall(f'HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: {a}\r\n\r\n'.encode())
    L=threading.Lock()
    def js(o):
        with L: c.sendall(frame(json.dumps(o).encode(),1))
    js({'t':'title','title':'Harbor Lights'}); js({'t':'tracks','list':[{'i':0,'name':'English','on':False},{'i':1,'name':'Spanish','on':True}]})
    def push():
        sent=None
        try:
            while True:
                p=show.pos(); n=T()
                js({'t':'s','p':round(show.pos(n)+random.uniform(-1,1)*extra['jitter']),'at':round(n),'on':show.on,'v':1})
                if sent is None or p<sent-9000 or p>sent: js({'t':'reset'}); sent=(p//100)*100-200; time.sleep(.6)
                while sent<p+8000:
                    with L: c.sendall(frame(pcm(sent),2))
                    sent+=100
                time.sleep(.25)
        except OSError: pass
    threading.Thread(target=push,daemon=True).start()
    try:
        while True:
            h=f.read(2); n=h[1]&127
            if n==126: n=struct.unpack('>H',f.read(2))[0]
            m=f.read(4); d=bytes(x^m[i%4] for i,x in enumerate(f.read(n)))
            if h[0]&15==8: return
            o=json.loads(d)
            if o['t']=='ping': at=T(); time.sleep(random.random()*.01); js({'t':'pong','sent':o['sent'],'at':at})
    except Exception: pass
def start():
    s=socket.create_server(('127.0.0.1',0)); 
    def loop():
        while True: threading.Thread(target=handle,args=(s.accept()[0],),daemon=True).start()
    threading.Thread(target=loop,daemon=True).start(); return s.getsockname()[1]
