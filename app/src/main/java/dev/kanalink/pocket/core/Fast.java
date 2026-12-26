package dev.kanalink.pocket.core;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static dev.kanalink.pocket.core.Wire.*;

/**
 * K2 is a single-line 32×4 PB2 / AI2 / VX4 or 40×4 E5 screen transfer. Only the USB host translates
 * between pocket bytes and the existing conversation operations. No charset
 * decoder on the wire: ISO-8859-1 is just a reversible byte container.
 */
final class Fast {
    static final int ROWS=4;
    static Packet parse(byte[] line,int offset,int length) {
        if (length<5 || length>20+2*MAX_MESSAGE || line[offset+length-1]!='!')
            throw new IllegalArgumentException("K2 length");
        String s=new String(line,offset,length-1,StandardCharsets.ISO_8859_1);
        char tag=s.charAt(3), op=s.charAt(2);
        if (!s.startsWith("K2") || tag<'A'||tag>'Z')
            throw new IllegalArgumentException("K2 header");
        if (op=='H'||op=='L') {
            if (length!=5) throw new IllegalArgumentException("K2 type");
            return new Packet(new Frame(op,ZERO),tag);
        }
        if (length<17) throw new IllegalArgumentException("K2 ticket");
        String id=s.substring(4,16);
        if (!validId(id) || ZERO.equals(id)) throw new IllegalArgumentException("K2 ticket");
        if (op=='Q' && length>=22) {
            // Repeat only the small outbound question. The PB does one string
            // concatenation. Replaying a Q with the same ticket is idempotent.
            int count=(length-20)/2;
            if (length!=20+count*2 || !s.regionMatches(16,dec(count),0,3)
                    || !s.regionMatches(19,s,19+count,count))
                throw new IllegalArgumentException("K2 question");
            byte[] body=Arrays.copyOfRange(line,offset+19,offset+19+count);
            for (byte b:body) if (!printable(b&255)) throw new IllegalArgumentException("K2 glyph");
            return new Packet(new Frame('Q',id,0,0,hex(body)),tag);
        }
        if (op=='G' && length==20) {
            String field=s.substring(16);
            if (!field.matches("[0-9]{3}") || field.equals("000")) throw new IllegalArgumentException("K2 page");
            return new Packet(new Frame('G',id,Integer.parseInt(field),1,""),tag);
        }
        if ((op=='S'||op=='B'||op=='F') && length==17) return new Packet(new Frame(op,id),tag);
        throw new IllegalArgumentException("K2 operation");
    }

    static boolean printable(int n) { return n>=32&&n<=126 || n>=0xa1&&n<=0xdf; }

    static byte[] status(char op,char tag,String value,End end) {
        return ("K2"+op+tag+value+"!"+end.value).getBytes(StandardCharsets.US_ASCII);
    }

    static byte[] screen(char tag,String id,int page,Kana.Pages pages,End end) {
        // Pad interior rows only. The last '!' protects trailing spaces. On
        // the terminal each row is just a MID$ slice printed at its location.
        int width=pages.width();
        byte[] data=new byte[ROWS*width];
        Arrays.fill(data,(byte)' ');
        int length=0;
        for (int r=0;r<ROWS;r++) {
            byte[] line=pages.row(page,r+1);
            if (line.length==0) continue;
            System.arraycopy(line,0,data,r*width,line.length);
            length=r*width+line.length;
        }
        byte[] head=("K2P"+tag+id+dec(page)+dec(pages.count)+dec(length)).getBytes(StandardCharsets.US_ASCII);
        byte[] tail=("!"+end.value).getBytes(StandardCharsets.US_ASCII);
        byte[] bytes=Arrays.copyOf(head,head.length+length+tail.length);
        System.arraycopy(data,0,bytes,head.length,length);
        System.arraycopy(tail,0,bytes,head.length+length,tail.length);
        return bytes;
    }

    private Fast() {}
}
