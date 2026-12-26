#!/usr/bin/env python3
"""Run PB2.BAS, AI2.BAS, E5.BAS or VX4.BAS statements. No ROM/CPU timing or physical serial port."""
import ast
import hashlib
import os
from functools import lru_cache
import operator
from pathlib import Path
import re
import select
import subprocess
import sys

ROOT=Path(__file__).resolve().parent.parent
TERMINAL=os.getenv("KANALINK_TERMINAL","PB2")
assert TERMINAL in ("PB2","AI2","E5","VX4")
AI=TERMINAL=="AI2"
E5=TERMINAL=="E5"
VX=TERMINAL=="VX4"
WIDTH=40 if E5 else 32
JAVA_ARGS=["java","-ea","-Dterminal.ai2="+str(AI).lower(),"-Dterminal.e5="+str(E5).lower(),
           "-Dterminal.vx4="+str(VX).lower()]
source=(ROOT/"terminal"/(TERMINAL+".BAS")).read_bytes()
if E5:
    assert all(op not in source for op in (b"TIME$",b"CALL",b"POKE",b"CLEAR",b"LINE INPUT",b" MOD "))
    assert b'OPEN "COM:1200,N,8,1,A,L,&H1A,N,N" AS #1' in source
if AI or VX:
    assert all(op not in source for op in (b"TIME$",b"DATE$",b"CALL",b"POKE",b"CLEAR",b"SYSTEM"))
    assert b'OPEN "COM0:5,N,8,1,N,N,N,N,N" AS #1' in source
assert source.endswith(b"\r\n") and source.count(b"\n")==source.count(b"\r\n")
assert max(map(len,source.splitlines()))<=127


def split(s,c):
    q=False
    p=0
    for i,ch in enumerate(s):
        if ch=='"':
            q=not q
        elif not q and ch==c:
            if p<i:
                yield s[p:i]
            p=i+1
    assert not q
    if s[p:]: yield s[p:]


def pbchars(text):
    return text.encode("shift_jis").decode("latin1")


def render(text):
    return text.encode("latin1").decode("shift_jis",errors="replace")


functions={"STRd":lambda n:f"{int(n): d}","LEN":len,"INT":int,
           "MIDd":lambda s,i,k:s[int(i)-1:int(i+k)-1],"LEFTd":lambda s,i:s[:int(i)],
           "RIGHTd":lambda s,i:s[-int(i):],"CHRd":chr,"VAL":int}
operators={ast.Div:operator.truediv,ast.Mult:operator.mul,ast.Mod:operator.mod,ast.Add:operator.add,ast.Sub:operator.sub,ast.Eq:operator.eq,
           ast.NotEq:operator.ne,ast.Lt:operator.lt,ast.Gt:operator.gt,ast.LtE:operator.le,ast.GtE:operator.ge}


@lru_cache(None)
def parse(expr):
    # Only static BASIC statements go into this restricted expression tree.
    if re.fullmatch(r'"[^"]*"',expr): return ast.Constant(expr[1:-1])
    s=re.sub(r'(?<![<>])=',"==",expr).replace("<>","!=").replace("$","d")
    return ast.parse(s.replace(" MOD "," % ").replace(" OR "," or ").replace(" AND "," and "),mode="eval").body


inst=[]
lookup={}
for line in source.decode("ascii").splitlines():
    number,cmd=line.split(" ",1)
    lookup[int(number)]=len(inst)
    inst.extend((int(number),p) for p in split(cmd,":"))
assert sorted(lookup)==list(lookup) and len(lookup)==len(source.splitlines())
# Line numbers are sparse. Include destinations which are not hit during a normal run.
assert not {int(n) for n in re.findall(rb"(?:GOTO|GOSUB|THEN) +(\d+)",source)}-lookup.keys()


class PB:
    """C61 subset for deterministic traces, including serial EOF and keyboard release."""
    def __init__(self,keys,peer,start=1):
        self.keys=iter(keys)
        self.peer=peer
        self.pc=lookup[start]
        self.stack=[]
        self.values={}
        self.port=None
        self.opened=[]
        self.release=False
        self.serial=""
        self.screens=[]
        self.frames=[]
        self.stamps=[]
        self.steps=self.peak=self.ticks=self.polls=0
        self.clear()

    def clear(self):
        self.screen=[""]*4
        self.row=0

    def evaluate(self,a):
        if isinstance(a,ast.Name):
            if a.id=="TIMEd":
                assert not (AI or VX)
                self.ticks+=1
                return f"11:22:{self.ticks%60:02d}"
            if a.id=="INKEYd":
                if self.release:
                    self.release=False
                    return ""
                self.screens.append(tuple(map(render,self.screen)))
                self.stamps.append((len(self.frames),self.steps))
                self.release=True
                return next(self.keys)
            return self.values[a.id]
        if isinstance(a,ast.Constant): return a.value
        if isinstance(a,ast.BinOp): return operators[type(a.op)](self.evaluate(a.left),self.evaluate(a.right))
        if isinstance(a,ast.UnaryOp) and isinstance(a.op,ast.USub): return -self.evaluate(a.operand)
        if isinstance(a,ast.Compare):
            assert len(a.ops)==1
            return operators[type(a.ops[0])](self.evaluate(a.left),self.evaluate(a.comparators[0]))
        if isinstance(a,ast.BoolOp):
            values=[self.evaluate(x) for x in a.values]
            return any(values) if isinstance(a.op,ast.Or) else all(values)
        if isinstance(a,ast.Call):
            if a.func.id=="EOF":
                assert self.port and self.evaluate(a.args[0])==1
                self.polls+=1
                return 0 if self.serial and self.polls>=2 else -1
            return functions[a.func.id](*(self.evaluate(x) for x in a.args))
        raise ValueError(a)

    def ex(self,s):
        return self.evaluate(parse(s))

    def assign(self,name,value):
        assert re.fullmatch("[A-Z][A-Z0-9]?[$]?",name),name
        k=name.replace("$","d")
        if k.endswith("d"):
            assert isinstance(value,str) and len(value)<=(254 if E5 else 255)
            if VX and len(name)==2: assert len(value)<=30,name  # A$..Z$ are short on this model
            total=sum(len(t)+1 for t in self.values.values() if isinstance(t,str))
            self.peak=max(self.peak,total+len(value)+1)
            assert E5 or self.peak<=(512 if VX else 1024), self.peak
        self.values[k]=value

    def run(self):
        try:
            for self.steps in range(30000):
                n,s=inst[self.pc]
                self.pc+=1
                if s=="END":
                    assert self.port is None
                    assert next(self.keys,None) is None
                    return self
                if s=="CLS": self.clear()
                elif s.startswith("IF "):
                    cond,dst=s[3:].split(" THEN ")
                    if self.ex(cond): self.pc=lookup[int(dst)]
                elif s.startswith("GOSUB "):
                    self.stack.append(self.pc)
                    assert len(self.stack)<5
                    self.pc=lookup[int(s[6:])]
                elif s.startswith("GOTO "): self.pc=lookup[int(s[5:])]
                elif s=="RETURN": self.pc=self.stack.pop()
                elif E5 and s=="WAIT 0": pass
                elif E5 and s.startswith("LOCATE 0,"):
                    self.row=int(s.split(",")[1])
                    assert 0<=self.row<=3
                elif s.startswith('INPUT "'): self.assign(s.split(";")[1],pbchars(next(self.keys)))
                elif s.startswith("OPEN "):
                    assert not self.port and s.endswith(" AS #1")
                    self.port=self.ex(s[5:-6])
                    if E5: assert self.port=="COM:1200,N,8,1,A,L,&H1A,N,N"
                    else: assert re.fullmatch("COM0:[567],N,8,1,N,N,N,N,N",self.port)
                    self.opened.append(self.port)
                elif s==("CLOSE" if VX else "CLOSE #1"):
                    assert self.port
                    self.port=None
                elif s=="PRINT #1,F1$":
                    assert self.port and not self.serial
                    f=self.values["F1d"].encode("latin1")+b"\r\n"
                    assert len(f)<=214
                    self.frames.append(f)
                    self.serial=self.peer(f).decode("latin1").rstrip("\r\n")
                    self.polls=0
                elif s==("INPUT #1,R1$" if E5 else "LINE INPUT #1,R1$"):
                    assert self.port and self.serial
                    if E5: assert "," not in self.serial and len(self.serial)<=185
                    self.assign("R1$","".join(c for c in self.serial if ord(c)>=32 and ord(c)!=127))
                    self.serial=""
                elif s.startswith("PRINT "):
                    text="".join(str(self.ex(it)) for it in split(s[6:],";"))
                    assert len(text)+self.row*WIDTH<4*WIDTH,(n,text)
                    for i in range(0,len(text),WIDTH):
                        self.screen[self.row+i//WIDTH]=text[i:i+WIDTH]
                    self.row+=len(text)//WIDTH+(not s.endswith(";"))
                else:
                    lhs,rhs=s.split("=",1)
                    self.assign(lhs,self.ex(rhs))
            raise AssertionError("statement limit")
        except Exception:
            print("BASIC",n,s,"screens",self.screens[-2:],file=sys.stderr)
            raise


class Java:
    def __init__(self,mode="ECHO",damage=None):
        self.proc=subprocess.Popen([*JAVA_ARGS,"-cp",str(ROOT/"build/fast-test"),
                                    "dev.kanalink.pocket.core.FastHost",mode],
                                   stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.PIPE,bufsize=0)
        self.damage=damage
        self.replies=[]

    def __call__(self,f):
        self.proc.stdin.write(f)
        if not select.select([self.proc.stdout],[],[],5)[0]: raise TimeoutError("host")
        reply=self.proc.stdout.readline(256)
        assert reply.endswith(b"\r\n") and len(reply)<=4*WIDTH+27,reply
        self.replies.append(reply)
        if self.damage and f.startswith(b"K2Q"):
            transform,self.damage=self.damage,None
            return transform(reply)
        return reply

    def finish(self):
        self.proc.stdin.close()
        try:
            self.proc.wait(timeout=5)
        finally:
            if self.proc.poll() is None: self.proc.kill()
        status=self.proc.stderr.read().decode()
        assert self.proc.returncode==0,status
        self.turns=int(status.split("=")[1])


def check(label,keys,ops,turns=1,mode="ECHO",damage=None,start=1):
    j=Java(mode,damage)
    try: pb=PB(keys,j,start).run()
    finally: j.finish()
    assert j.turns==turns,j.turns
    assert "".join(chr(f[2]) for f in pb.frames)==ops,pb.frames
    assert len(pb.opened)==1 and pb.opened[0].startswith("COM:1200," if E5 else "COM0:"+str(max(5,start)))
    print(f"OK  {label:25} {ops:10} peak={pb.peak:3} steps={pb.steps:4} bytes={sum(map(len,pb.frames+j.replies))}")
    return pb


def self_test():
    if VX:
        assert len(source)==3398 and len(lookup)==102 and b"\x1a" not in source
        # Match the exact ASCII LOAD streams in docs/VX4.md. Neither test uses a port.
        # The single open file belongs to this program. Do not require a channel on VX4 CLOSE.
        assert source.count(b"CLOSE")==1 and b":CLOSE:END\r\n" in source
        assert not any(n!=82 for n,s in inst if s=="CLOSE")
        trial=b'10 PRINT "VX4"\r\n20 END\r\n\x1a'
        assert hashlib.sha256(trial).hexdigest()=="faa76d4791ebc5217777774052f312bd1e04aaba40bc6f0bb528a00b45d3e04f"
        assert hashlib.sha256(source+b"\x1a").hexdigest()=="e4a28b5970b310cb78c6e6932de3c48ba66c95235000cbb68f7a4e512eef0894"
        sim=check("RUN 2 no question",[],"H",0,start=2)
        assert sim.frames==[b"K2HA!\r\n"] and sim.screen[0]=="VX4 LINK OK"
        for bad in (b"",b"K2TZ123456789ABC!\r\n",b"K2TA1!\r\n",b"K2PA123456789ABC001001001X!\r\n"):
            sim=PB([],lambda f:bad,start=2).run()
            assert sim.screen[0]=="LINK" and sim.frames==[b"K2HA!\r\n"] and sim.port is None
        sim=PB([],lambda f:b"K2EA11!\r\n",start=2).run()
        assert sim.screen[0]=="ERR 11" and sim.port is None
        print("OK  VX4 probe stops on silence, wrong tag, length, reply type, E11")
        # EXIT in the WAIT screen must not send another question or poll. A failed
        # status check uses the same ticket and closes cleanly when 0 is pressed.
        for keys,ops in [(["0"],""),(["1","テスト","1","0"],"HQ"),(["1","テスト","1","5","0"],"HQS")]:
            def endpoint(f):
                tag=f[3:4]
                if f[2:3]==b"H": return b"K2T"+tag+b"ABCDEF012345!\r\n"
                assert f[4:16]==b"ABCDEF012345"
                if f[2:3]==b"Q": return b"K2W"+tag+b"ABCDEF012345!\r\n"
                assert f[2:3]==b"S"
                return b"K2E"+tag+b"10!\r\n"
            shut=PB(keys,endpoint).run()
            assert shut.port is None and b"".join(f[2:3] for f in shut.frames)==ops.encode()
            if ops: assert any(sc[0].startswith("WAIT") for sc in shut.screens)
            if ops=="HQS": assert shut.screens[-1][0].startswith("ERR 10")
        print("OK  VX4 EXIT at menu, WAIT, and E10 without additional Q")
        # Fill both slots, reload, walk the boundaries, then ask a maximum-length question.
        many=check("two-slot stress",list("3227446632")+["1","ｶﾞ"*48,"1"]+list("4263380"),
                   "LGGGBBFFLGHQBGFLL",turns=2,mode="PAGES")
        assert many.screens[-1][0]=="ｶﾞ"*16
        edit=check("long edit buffers",["1","A"*253,"9","ｶﾞ"*48,"4","A"*254,"9","1","0"],"HQ")
        assert edit.frames[1][19:115]==bytes.fromhex("B6DE"*48)
        assert sum(s[0]=="MAX 96" for s in edit.screens)==2
    pb=check("both history boundaries",["1","TEST","1","2","6","6","9","4","8","4","0"],
             "HQGFFBB",mode="DEMO")
    assert pb.screens[3]==pb.screens[4]==pb.screens[5]==pb.screens[7]
    assert "2/3 RAM" in pb.screens[6][0] and pb.screens[2]==pb.screens[8]==pb.screens[9]
    assert not any(s[0].startswith("ERR") for s in pb.screens)
    pb=check("demo page/cache/reread",["1","TEST","1","9","2","9","8","9","5","7","0"],"HQGG",mode="DEMO")
    assert pb.screens[2][0].startswith("ﾎﾟｹｺﾝ") and pb.screens[2][3].startswith("ｽﾏﾎ")
    assert pb.screens[2]==pb.screens[6]==pb.screens[8]==pb.screens[9]
    assert [p[0] for p in pb.stamps]==[0,1,2,2,3,3,3,3,3,4]
    assert "RAM" in pb.screens[7][0] and "USB" in pb.screens[5][0]
    # Same keys as the offline acceptance check on Android. 8/9 are local, 4/6 each read a saved turn.
    pb=check("first run + back/forward",["1","ABC123","1","1","ｶﾞﾊﾟ","1","1","TEST","1","2","8","9","4","6","0"],
             "HQHQHQGBF",3,mode="DEMO")
    assert pb.screens[2][0]=="ABC123" and pb.screens[4][0]==pb.screens[-2][0]=="ｶﾞﾊﾟ"
    assert pb.screens[6]==pb.screens[8]==pb.screens[-1] and pb.screens[7][0].startswith("ｶﾞｷﾞｸﾞｹﾞｺﾞ")
    assert [t[0] for t in pb.stamps[7:10]]==[7,7,7] and "1/3 RAM" in pb.screens[9][0]
    pb=check("combined short/long test",["1","ｶﾞﾊﾟ","1","1","TEST","1","2","8","4","0"],"HQHQGB",2,mode="DEMO")
    assert pb.screens[2]==pb.screens[-1] and pb.screens[-1][0]=="ｶﾞﾊﾟ"
    assert pb.screens[4]==pb.screens[6] and pb.screens[4][0].startswith("ﾎﾟｹｺﾝ")
    pb=check("echo/edit/history",["1","ABC124","3","4","3","9","5","1","1","ｶﾞﾊﾟ","1","4","6","3","0"],"HQHQBFL",2)
    assert pb.screens[-4][0]==pb.screens[-2][0]=="ｶﾞﾊﾟ" and pb.screens[-3][0]=="ABC123"
    assert pb.frames[3][19:-3]==bytes.fromhex("B6DECADF"*2)
    if E5:
        pb=check("E5 comma and voiced edge",["1","A,B"+"X"*36+"ｶﾞ","1","0"],"HQ")
        assert pb.screens[-1][:2]==("A､B"+"X"*36+" ","ｶﾞ")
    for line in ([1] if AI or E5 or VX else [1,5,6,7]):
        pb=check("max question RUN "+str(line),["1","ｶﾞ"*48,"1","0"],"HQ",start=line)
        assert len(pb.frames[-1])==214 and pb.screens[-1][2]=="ｶﾞ"*(48-WIDTH)
    pb=check("five full pages plus Q/A",list("322222888880"),"L"+"G"*(9 if VX else 8),mode="PAGES")
    assert pb.screens[1:]==pb.screens[:0:-1] and len(pb.screens)==12
    assert all(len(screen[3])==WIDTH-1 for screen in pb.screens[1:6])
    shown="".join(row.rstrip() for screen in pb.screens[1:7] for row in screen)
    assert shown=="Q: TESTA: "+"".join(c*(4*WIDTH-1) for c in "ABCDE")
    pb=check("overlong -> correct",["1","A"*95+"ｶﾞ","9","ｶﾞﾊﾟ","1","0"],"HQ")
    assert any(sc[0]=="MAX 96" for sc in pb.screens) and pb.screens[-1][0]=="ｶﾞﾊﾟ"
    pb=check("append overflow",["1","AB","4","ｲ"*95,"9","1","0"],"HQ")
    assert any(sc[0]=="MAX 96" for sc in pb.screens) and pb.screens[-1][0]=="AB"
    pb=check("cancel before Q",["1","ABC","0"],"H",0)
    assert pb.port is None
    pb=check("answer pending",["1","ABC","1","5","5","0"],"HQSS",mode="WAIT")
    assert tuple(s.rstrip() for s in pb.screens[-1][:3])==("Q: ABC","A: ｶﾞﾊﾟ","OK")
    pb=check("no history",list("310"),"L",0)
    assert pb.screens[1][0].startswith("ERR 04")
    for label,damage in [("dropped response",lambda b:b""),("missing glyph",lambda b:b[:25]+b[26:]),
                         ("wrong tag",lambda b:b[:3]+b"Z"+b[4:]),("wrong ticket",lambda b:b[:4]+b"0"*12+b[16:]),
                         ("bad page",lambda b:b[:16]+b"002"+b[19:]),("bad suffix",lambda b:b[:-3]+b"?\r\n")]:
        pb=check(label,["1","ABC123","1","5","0"],"HQQ",damage=damage)
        assert pb.frames[1]==pb.frames[2] and pb.screens[-1][0]=="ABC123"
    pb=check("printable fault + 7",["1","ABC123","1","7","0"],"HQG",damage=lambda b:b[:25]+b"Z"+b[26:])
    assert pb.screens[-2][0]=="ZBC123" and pb.screens[-1][0]=="ABC123"
    if AI or E5 or VX:
        # No response to the handshake. Counted EOF poll must end locally, without Q or automatic resend.
        sim=PB(["1","0"],lambda f:b"").run()
        assert sim.ticks==0 and sim.polls==1001 and sim.frames==[b"K2HA!\r\n"]
        assert sim.screens[0][0].startswith(TERMINAL+" ") and sim.screens[1][0].startswith("LINK")
        assert sim.port is None
        print("PASS",TERMINAL,"bounded empty port, no TIME$, no automatic retransmission")
    print("PASS",TERMINAL,"listing + Android Pump, no real devices")


if __name__=="__main__": self_test()
