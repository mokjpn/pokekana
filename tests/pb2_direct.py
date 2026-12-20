#!/usr/bin/env python3
"""PB2, AI2 and E5 through the production DirectClient. No network or attached serial device."""
from pb2 import Java, PB, ROOT, JAVA_ARGS, TERMINAL
import subprocess
import os

class PlanHost(Java):
    def __init__(self, mode):
        self.proc=subprocess.Popen([*JAVA_ARGS,"-cp",os.environ["DIRECT_TEST_CP"],
                                    "dev.kanalink.pocket.PlanHost",mode],
                                   stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.PIPE,bufsize=0)
        self.damage=(lambda _:b"") if mode=="DROP" else None
        self.replies=[]

def run(mode,keys,ops):
    peer=PlanHost(mode)
    try:
        sim=PB(["1","ﾊﾙﾉ ﾊﾅﾊ","1",*keys,"0"],peer).run()
    finally:
        peer.finish()
    assert "".join(chr(f[2]) for f in sim.frames)==ops,sim.frames
    print(f"PASS {TERMINAL} {mode:10} {ops:8} questions={peer.turns}")
    return sim.screens

short="ﾊﾙﾉ ﾊﾅﾊ ｻｸﾗ ﾃﾞｽ｡"
assert run("SHORT",[],"HQ")[-1][0]==short
assert run("NO_HEADER",[],"HQ")[-1][0]==short
web=run("WEB",["6","4","7"],"HQFBG")
assert web[-1]==web[-2]==web[-3]==web[-4] and web[-1][0]=="ｺﾀｴ｡[1]"
assert run("DROP",["5"],"HQQ")[-1][0]==short
assert run("INCOMPLETE",[],"HQ")[-1][0].startswith("ERR 10")
assert run("BUDGET",["1"],"HQH")[-1][0].startswith("ERR 09")
history=run("HISTORY",["1","ｶﾞﾊﾟ","1","4","6"],"HQHQBF")
assert history[-3][0]==history[-1][0]=="ｶﾞﾊﾟ｡" and history[-2][0]==short
pages=run("PAGES",["2","8","7"],"HQGG")
assert pages[-3][0]=="ｶﾞﾊﾟ｡" and pages[-4]==pages[-2]==pages[-1]
slow=run("SLOW",["5"],"HQS")
assert slow[-2][0].startswith("WAIT") and slow[-1][0]==short
print(f"PASS {TERMINAL}.BAS + USB Pump + simulated Responses stream, no external calls")

# Restart on OM-53B with a saved USB turn and a different, private handset turn.
# L/B/F browse safely regardless of the history opt-in. The one Q is the only call.
if TERMINAL=="AI2":
    for mode,expected in [("REOPEN_OFF","ﾄﾞﾉ ｷ ﾃﾞｽｶ"),("REOPEN_ON","ｷﾊ ﾎﾟﾌﾟﾗ")]:
        peer=PlanHost(mode)
        try:
            sim=PB(["3","1","ｻｯｷﾉ ｷﾊ","1","4","6","0"],peer).run()
        finally:
            peer.finish()
        assert "".join(chr(f[2]) for f in sim.frames)=="LHQBF"
        assert sim.screens[1][0]==sim.screens[-2][0]=="ﾎﾟﾌﾟﾗ"
        assert sim.screens[-3][0]==sim.screens[-1][0]==expected
        assert peer.turns==1
        print(f"PASS AI2 {mode} restored USB, LHQBF, one request, separate handset")
