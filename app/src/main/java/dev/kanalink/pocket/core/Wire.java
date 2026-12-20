package dev.kanalink.pocket.core;

import java.nio.charset.StandardCharsets;

/**
 * K1 stop-and-wait protocol and the physical line reader shared with K2. The checksum detects noise; it is not an authenticator.
 * All fields are printable, so BASIC INPUT# never sees commas, quotes or binary data.
 */
public final class Wire {
    public static final String ZERO = "000000000000";
    public static final int MAX_MESSAGE=96, MAX_BODY=2*MAX_MESSAGE, MAX_FRAME=22+MAX_BODY;
    public static final long IDLE_MS=2500, FRAME_MS=12000;
    public static final String HEX="0123456789ABCDEF";
    public enum End { CRLF("\r\n"), CR("\r"), LF("\n"); public final String value; End(String v){value=v;} }

    public static String hex(byte[] bytes) {
        StringBuilder b = new StringBuilder(bytes.length*2);
        for (byte v:bytes) b.append(HEX.charAt((v&255)>>>4)).append(HEX.charAt(v&15));
        return b.toString();
    }
    public static byte[] unhex(String s) {
        if (s.length()>MAX_BODY || (s.length()&1)!=0) throw new IllegalArgumentException("HEX length");
        byte[] a=new byte[s.length()/2];
        for(int i=0;i<a.length;i++) {
            int h=HEX.indexOf(s.charAt(i*2)), l=HEX.indexOf(s.charAt(i*2+1));
            if (h<0 || l<0) throw new IllegalArgumentException("HEX alphabet");
            a[i]=(byte)((h<<4)+l);
        }
        return a;
    }
    public static String dec(int value) {
        if (value<0 || value>999) throw new IllegalArgumentException("range");
        return Integer.toString(value+1000).substring(1);
    }
    public static int check(String s) {
        int c=0;
        for(int i=0; i<s.length(); i++) c=(c*31+s.charAt(i))%997;
        return c;
    }
    public static boolean validId(String id) { return id!=null && id.matches("[0-9A-F]{12}"); }

    public static final class Frame {
        public final char op;
        public final String ticket, body;
        public final int page, row;
        public Frame(char op,String ticket,int page,int row,String body) {
            if (op<'A'||op>'Z'||!validId(ticket)||page<0||page>999||row<0||row>8||
                    body==null||body.length()>MAX_BODY||!body.matches("[A-Z0-9]*"))
                throw new IllegalArgumentException("frame");
            this.op=op;
            this.ticket=ticket;
            this.page=page;
            this.row=row;
            this.body=body;
        }
        public Frame(char op,String id) { this(op,id,0,0,""); }
        public String line() {
            String head = "K1"+op+ticket+dec(page)+row+body;
            return head+dec(check(head));
        }
        public byte[] bytes(End end) { return (line()+end.value).getBytes(StandardCharsets.US_ASCII); }
        public static Frame parse(String line) {
            if (line.length()<22 || line.length()>MAX_FRAME || !line.startsWith("K1"))
                throw new IllegalArgumentException("header");
            int n=line.length()-3;
            if (!line.substring(n).equals(dec(check(line.substring(0,n)))) || !line.substring(15,19).matches("[0-9]{4}"))
                throw new IllegalArgumentException("checksum/field");
            return new Frame(line.charAt(2),line.substring(3,15),Integer.parseInt(line.substring(15,18)),
                    line.charAt(18)-'0',line.substring(19,n));
        }
    }

    /** A zero tag identifies a checksummed K1 frame. K2 uses A...Z. */
    static final class Packet {
        final Frame frame;
        final char tag;
        Packet(Frame frame,char tag) { this.frame=frame; this.tag=tag; }
        boolean fast() { return tag!=0; }
    }

    /** One instance per physical connection. A bad or expired line is drained through its terminator. */
    public static final class Reader {
        private final byte[] line=new byte[MAX_FRAME+2]; // optional PRINT# quotes
        private int used;
        private long start,last;
        private boolean discard;
        public long invalid, timeouts, received;

        public void tick(long now) {
            if (used!=0 && (now<last || now-last>=IDLE_MS || now-start>=FRAME_MS)) {
                used=0; discard=true; timeouts++;
            }
        }

        /** Exactly one byte per call; null means no accepted frame, including malformed data. */
        public Frame take(int b,long now) {
            Packet p=read(b,now,false);
            return p==null?null:p.frame;
        }

        Packet read(int b,long now,boolean allowFast) {
            tick(now);
            if (b=='\r'||b=='\n') {
                if (discard || used==0) { discard=false; return null; }
                int n=used;
                used=0;
                int i=0;
                if (n>=2 && line[0]=='"' && line[n-1]=='"') { i++; n--; }
                try {
                    Packet f=allowFast && n-i>=2 && line[i]=='K' && line[i+1]=='2'
                            ? Fast.parse(line,i,n-i)
                            : new Packet(Frame.parse(new String(line,i,n-i,StandardCharsets.US_ASCII)),(char)0);
                    received++;
                    return f;
                } catch (IllegalArgumentException bad) { invalid++; return null; }
            }
            if (discard) return null;
            if ((allowFast?!Fast.printable(b):b<32||b>126)||used>=line.length) { invalid++; used=0; discard=true; return null; }
            if (used==0) start=now;
            last=now;
            line[used++]=(byte)b;
            return null;
        }
    }

    /** Hardware-free sender also used by the Android pocket preview. */
    public static Frame loop(Frame in, End end) {
        Reader reader=new Reader();
        Frame result=null;
        for(byte b:in.bytes(end)) {
            Frame f=reader.take(b & 255,0);
            if (f!=null) result=f;
        }
        if(result==null) throw new IllegalStateException("loop");
        return result;
    }

    private Wire() {}
}
