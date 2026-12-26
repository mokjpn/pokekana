import sys,stat
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED, ZIP_STORED
w=Path(sys.argv[1])
with ZipFile(w/'base.apk') as z:
    data={n:z.read(n) for n in z.namelist()}
data['classes.dex']=(w/'dex/classes.dex').read_bytes()
if len(list((w/'dex').glob('*.dex'))) != 1:
    sys.exit('Unexpected number of DEX files')
if b'chatgpt.tokens.use.direct' not in data['classes.dex']:
    sys.exit('Missing login client')
for name in ('PRIVACY.md', 'pokekana-MIT.txt', 'usb-serial-MIT.txt', 'usb-serial-NOTICE.txt', 'Apache-2.0.txt'):
    if data.get('assets/' + name) != (w/'assets'/name).read_bytes():
        sys.exit('Missing license: ' + name)
with ZipFile(w/'packed.apk','w') as z:
    for name,d in sorted(data.items()):
        i=ZipInfo(name,(2000,1,1,0,0,0))
        i.external_attr=(stat.S_IFREG|0o644)<<16
        z.writestr(i,d,compress_type=ZIP_STORED if name=='resources.arsc' else ZIP_DEFLATED,compresslevel=9)
