"""Local K2 peer for AndroidFlowTest, using the exact terminal listings."""
import sys

from pb2 import PB, WIDTH, TERMINAL
def peer(packet):
    sys.stdout.buffer.write(len(packet).to_bytes(2,'big')+packet)
    sys.stdout.buffer.flush()
    res=sys.stdin.buffer.readline(256)
    assert res.endswith(b'\r\n') and len(res)<=4*WIDTH+27
    return res
if sys.argv[1]=='RUN2':
    sim=PB([],peer,start=2).run()
    assert sim.frames==[b"K2HA!\r\n"] and sim.screen[0]=="VX4 LINK OK"
elif sys.argv[1]=='DEMO':
    sim=PB(['1','TEST','1','2','6','6','4','9','8','9','0'],peer).run()
    assert sim.screens[3]==sim.screens[4]==sim.screens[5]==sim.screens[6]
    assert '2/3 RAM' in sim.screens[7][0] and '1/3 RAM' in sim.screens[9][0]
    assert b''.join(f[2:3] for f in sim.frames)==b'HQGFFB'
elif sys.argv[1]=='WEB':
    sim=PB(['1','ﾄｲ','1','6','7','0'],peer).run()
    assert sim.screens[-1]==sim.screens[-2]==sim.screens[-3] and tuple(r.rstrip() for r in sim.screens[-1][:2])==("Q: ﾄｲ","A: ｺﾀｴ｡[1]")
    assert b''.join(f[2:3] for f in sim.frames)==b'HQFG'
else:
    raise ValueError('unknown test case')
print(TERMINAL,sys.argv[1],'PASS',len(sim.frames),file=sys.stderr)
