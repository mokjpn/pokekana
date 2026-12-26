#!/usr/bin/env python3
"""PB2, AI2, E5 and VX4 through the production DirectClient. No network or attached serial device."""
from pb2 import Java, PB, ROOT, JAVA_ARGS, TERMINAL, WIDTH, VX
import subprocess
import os

class PlanHost(Java):
    def __init__(self, mode):
        self.proc=subprocess.Popen([*JAVA_ARGS,"-cp",os.environ["DIRECT_TEST_CP"],
                                    "dev.kanalink.pocket.PlanHost",mode],
                                   stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.PIPE,bufsize=0)
        self.damage=(lambda _:b"") if mode=="DROP" else None
        self.replies=[]

def run(mode,keys,ops,q='ﾊﾙﾉ ﾊﾅﾊ'):
    peer=PlanHost(mode)
    try:
        sim=PB(["1",q,"1",*keys,"0"],peer).run()
    finally:
        peer.finish()
    assert "".join(chr(f[2]) for f in sim.frames)==ops,sim.frames
    print(f"PASS {TERMINAL} {mode:10} {ops:8} questions={peer.turns}")
    return sim.screens

def pair(screen,q,a):
    assert tuple(row.rstrip() for row in screen[:2])==("Q: "+q,"A: "+a),screen

first="ﾊﾙﾉ ﾊﾅﾊ"
short="ﾊﾙﾉ ﾊﾅﾊ ｻｸﾗ ﾃﾞｽ｡"
for mode in ("SHORT","NO_HEADER"):
    pair(run(mode,[],"HQ")[-1],first,short)
pair(run("WEB_PLAIN",["3"],"HQL","ｺﾝﾆﾁﾊ")[-1],"ｺﾝﾆﾁﾊ","ｺﾝﾆﾁﾊ｡")
assert run("WEB_MISSING",[],"HQ")[-1][0].startswith("ERR 10")
web=run("WEB",["6","4","7"],"HQFBG")
assert web[-1]==web[-2]==web[-3]==web[-4]
pair(web[-1],first,"ｺﾀｴ｡[1]")
pair(run("DROP",["5"],"HQQ")[-1],first,short)
assert run("INCOMPLETE",[],"HQ")[-1][0].startswith("ERR 10")
assert run("BUDGET",["1"],"HQH")[-1][0].startswith("ERR 09")
history=run("HISTORY",["1","ｶﾞﾊﾟ","1","4","6","3"],"HQHQBFL")
assert history[-4]==history[-2]==history[-1]
pair(history[-1],"ｶﾞﾊﾟ","ｶﾞﾊﾟ｡")
pair(history[-3],first,short)
pages=run("PAGES",["2","8","7"],"HQGG")
assert pages[-4]==pages[-2]==pages[-1]
assert "".join(row.rstrip() for row in pages[-3])=="ｱ"*(WIDTH+3)+"ｶﾞﾊﾟ｡"
slow=run("SLOW",["5"],"HQS")
assert slow[-2][0].startswith("WAIT")
pair(slow[-1],first,short)
mixed=run("SLOW_MIX",["5","7","4","6","3"],"HQSGBFL")
assert mixed[2][0].startswith("WAIT")
assert mixed[3:]==[mixed[3]]*5
pair(mixed[-1],first,"ﾄｳｷｮｳﾊ -5ﾄﾞ(ｾｯｼ)｡?")
assert mixed[-1][2].rstrip()=="ABC"+("､" if WIDTH==40 else ",")+"ｶﾞﾊﾟ"
q="ｶﾞﾊﾟ"*24
long=run("MAX_QA",["2","6","4","8","3"],"HQGFBL",q)
assert long[2]==long[-1]==long[-2] and long[3]==long[4]==long[5]
assert all(not row.startswith(("ﾞ","ﾟ")) for sc in long[2:] for row in sc)
assert long[3][0].startswith("ｶﾝﾏ" if WIDTH==40 else "A: ｶﾞﾊﾟ｡")
comma="､" if WIDTH==40 else ","
assert "".join(row.rstrip() for page in long[2:4] for row in page)=="Q: "+q+"A: ｶﾞﾊﾟ｡ｶﾝﾏ"+comma+"ｱﾘ｡ｵﾜﾘ"
for mode,edge in (("EDGE_GA","ｶﾞﾊﾟ"),("EDGE_PA","ﾊﾟｶﾞ")):
    pages=run(mode,["2","8","2","7","3","2"],"HQGGLG","ｶﾞﾊﾟ"*(WIDTH//2))
    assert pages[2]==pages[4]==pages[7] and pages[3]==pages[5]==pages[6]==pages[8]
    assert pages[2][3].rstrip()=="A: "+"ｱ"*(WIDTH-5)
    assert pages[3][0]==edge and not any(pages[3][1:])

# 96 bytes of Q and 2,048 voiced characters of A. Keep the current page
# and one (VX4) or two (other machines) previous pages on the way back.
count=34 if WIDTH==32 else 27
full=run("FULL","2"*(count-1)+"8"*(count-1),"HQ"+"G"*(2*count-1-(2 if VX else 3)),q)[2:]
assert len(full)==2*count-1 and full==full[::-1]
assert all(len(page[3])<WIDTH for page in full)
assert all(not row.startswith(("ﾞ","ﾟ")) for page in full for row in page)
combined="".join(row.rstrip() for page in full[:count] for row in page)
assert combined=="Q: "+q+"A: "+("ｶﾞﾋﾟｸﾞﾍﾟﾎﾞ"*410)[:4096]
print(f"PASS {TERMINAL} {count} full-length Q/A pages in both directions")

# Simulate an app update after an old answer-only screen and page 2 have been cached.
# Keep the same ticket and BASIC instance. LAST must discard all previous pages,
# so 2 requests the new page, 8 uses the new cache, 7 refreshes only this page.
peer=PlanHost("PAGES")
def old_then_new(f):
    result=peer(f)
    if len(peer.replies) in (2,3):
        assert result[:3]==b"K2P"
        data=b"OLD-A" if len(peer.replies)==2 else b"OLD-B"
        return result[:22]+b"005"+data+b"!\r\n"
    return result
try:
    sim=PB(["1",first,"1","2","3","2","8","7","0"],old_then_new).run()
finally:
    peer.finish()
assert b"".join(f[2:3] for f in sim.frames)==b"HQGLGG" and peer.turns==1
assert sim.screens[2][0]=="OLD-A" and sim.screens[3][0]=="OLD-B"
assert sim.screens[4]==sim.screens[6]==sim.screens[7] and sim.screens[4][0].rstrip()=="Q: "+first
assert sim.screens[5][0]=="ｱ"*WIDTH
assert len({peer.replies[i][4:16] for i in range(1,6)})==1
print(f"PASS {TERMINAL} LAST discards cached old pages on the same ticket")
print(f"PASS {TERMINAL}.BAS + USB Pump + simulated Responses stream, no external calls")

# Reopen a saved USB turn in every client; phone-only turns must not cross the wire.
for mode,expected in [("REOPEN_OFF","ﾄﾞﾉ ｷ ﾃﾞｽｶ"),("REOPEN_ON","ｷﾊ ﾎﾟﾌﾟﾗ")]:
    peer=PlanHost(mode)
    try:
        sim=PB(["3","1","ｻｯｷﾉ ｷﾊ","1","4","6","0"],peer).run()
    finally:
        peer.finish()
    assert "".join(chr(f[2]) for f in sim.frames)=="LHQBF"
    assert sim.screens[1]==sim.screens[-2] and sim.screens[-3]==sim.screens[-1]
    pair(sim.screens[1],"ｷﾉ ﾅﾏｴｦ ｷﾒﾃ","ﾎﾟﾌﾟﾗ")
    pair(sim.screens[-1],"ｻｯｷﾉ ｷﾊ",expected)
    assert peer.turns==1
    print(f"PASS {TERMINAL} {mode} restored USB, LHQBF, one request, separate handset")
