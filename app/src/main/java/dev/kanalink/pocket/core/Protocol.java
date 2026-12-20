package dev.kanalink.pocket.core;

import static dev.kanalink.pocket.core.Wire.*;
import dev.kanalink.pocket.core.Book.Turn;

/** Bound to one conversation, one geometry and one origin for the life of a connection. */
public final class Protocol {
    public interface Cursor { void viewed(String ticket,int page); }
    private final Profile profile;
    private final Book book;
    private final boolean usb;
    private final Book.Mode mode;
    private final Book.Relay relay;
    private final Cursor cursor;
    private Turn cached;
    private Kana.Pages pages;

    public Protocol(Profile profile,Book book,boolean usb,Book.Mode mode,Book.Relay relay,Cursor cursor) {
        this.profile=profile; this.book=book; this.usb=usb; this.mode=mode; this.relay=relay; this.cursor=cursor;
    }

    private Kana.Pages layout(Turn t) {
        if (cached!=t) { pages=Kana.layout(profile,t.display()); cached=t; }
        return pages;
    }
    private Frame error(String id,String code) { return new Frame('E',id,0,0,code); }

    /** Returns null for non-requests to avoid bouncing responses between two adapters. */
    public synchronized Frame handle(Frame f) {
        return dispatch(f,false);
    }

    private Frame dispatch(Frame f,boolean fast) {
        String id=f.ticket;
        boolean zero=id.equals(ZERO);
        try {
            if ("TRAWE".indexOf(f.op)>=0) return null;
            if(f.op!='G' && (f.page!=0||f.row!=0)) return error(id,"01");
            if(f.op!='Q' && !f.body.isEmpty()) return error(id,"01");
            if(f.op=='H') {
                if(!zero) return error(id,"01");
                // Refuse a new prompt before the slow PB keyboard step. Q replays,
                // history and page requests still use the original ticket.
                if(fast&&mode==Book.Mode.RELAY&&(relay==null||!relay.available()))return error(id,"09");
                return new Frame('T',book.ticket(usb),0,0,profile.spec());
            }
            Turn t;
            if(f.op=='Q') {
                if(zero||f.body.isEmpty()) return error(id,"01");
                String q=Kana.full(profile.decode(unhex(f.body)));
                if(q.isEmpty() || Kana.layout(profile,q).replacements!=0) return error(id,"01");
                // Explicit PB2 test mode lets a short echo and a long demo
                // share a connection. Manual and relay text is never intercepted.
                Book.Mode replyMode=fast && mode==Book.Mode.DEMO && !q.equals("TEST") ? Book.Mode.ECHO : mode;
                t=book.submit(id,q,usb,replyMode,relay);
            } else if(f.op=='L' || f.op=='B'||f.op=='F') {
                if(zero!=(f.op=='L')) return error(id,"01");
                t=book.adjacent(usb,id,f.op=='F'?1:-1);
                // K2 arrows stop at either end. Never convert an unknown ticket,
                // another input source, or an empty LAST into a successful lookup.
                if (fast && !zero && t==null) {
                    Turn current=book.find(id);
                    if (current!=null && current.usb==usb && current.state==Book.State.DONE) t=current;
                }
            } else if(f.op=='S'||f.op=='G') {
                if(zero) return error(id,"01");
                t=book.find(id);
            } else return error(id,"01");
            if (t==null || t.usb!=usb) return error(id,"04");
            if (fast && usb && relay!=null && t.mode==Book.Mode.RELAY && t.state==Book.State.PENDING
                    && (f.op=='Q'||f.op=='S')) {
                // E5 polls EOF a bounded number of times, without a real-time clock.
                // Avoid spending the CASIO wait budget before sending its first byte.
                long hold=relay.holdMillis();
                t=book.awaitReply(t,profile.model==Profile.E500?Math.min(400,hold):hold);
            }
            if (t.state==Book.State.PENDING) return new Frame('W',t.ticket);
            if (t.state==Book.State.FAILED||t.state==Book.State.CANCELLED) return error(t.ticket,"10");
            Kana.Pages p=layout(t);
            if (f.op=='G') {
                if(f.page<1||f.page>p.count||f.row<1||f.row>profile.rows) return error(id,"05");
                if(f.row==1 && cursor!=null) cursor.viewed(id,f.page);
                return new Frame('R',id,f.page,f.row,fast?"":hex(p.row(f.page,f.row)));
            }
            return new Frame('A',t.ticket,p.count,0,"");
        } catch (Book.Problem e) { return error(id,e.code); }
        catch (IllegalArgumentException invalid) { return error(id,"01"); }
    }

    /** Same storage, origin checks, page layout and manual/relay lifecycle as K1.
     * A K2 question, history lookup or ready status includes page one directly. */
    synchronized byte[] reply(Packet packet,End end) {
        Frame f=packet.frame;
        if (!packet.fast()) {
            Frame out=handle(f);
            return out==null?null:out.bytes(end);
        }
        char tag=packet.tag;
        if (!usb || !profile.supportsK2()) return Fast.status('E',tag,"11",end);
        Frame out=dispatch(f,true);
        if (out==null) return null;
        switch (out.op) {
            case 'E': return Fast.status('E',tag,out.body,end);
            case 'W': case 'T': return Fast.status(out.op,tag,out.ticket,end);
            case 'A': case 'R':
                int page=out.op=='R'?out.page:1;
                Turn t=book.find(out.ticket);
                if (t==null || !t.usb || t.state!=Book.State.DONE) return Fast.status('E',tag,"04",end);
                boolean boundary=(f.op=='B'||f.op=='F') && out.ticket.equals(f.ticket);
                if (out.op=='A' && cursor!=null && !boundary) cursor.viewed(out.ticket,page);
                return Fast.screen(tag,out.ticket,page,layout(t),end);
            default: return null;
        }
    }

    public Frame exchange(Frame request) {
        Frame response=handle(loop(request,End.CRLF));
        if (response==null) throw new IllegalArgumentException("応答フレームを受信");
        return loop(response,End.CRLF);
    }

    /** Use the complete wire path for the built-in demonstration. */
    public Frame demoQuestion() {
        Frame hello=exchange(new Frame('H',ZERO));
        if (hello.op!='T' || !hello.body.equals(profile.spec())) throw new IllegalStateException("profile");
        String question=profile.roman?"DEMO":"デモ";
        Kana.Pages p=Kana.layout(profile,question);
        return exchange(new Frame('Q',hello.ticket,0,0,hex(p.row(1,1))));
    }

    public String[] preview(String ticket,int page) {
        String[] screen=new String[profile.rows];
        for(int i=0; i<profile.rows; i++) {
            Frame r=exchange(new Frame('G',ticket,page,i+1,""));
            if(r.op!='R' || !r.ticket.equals(ticket) || r.page!=page || r.row!=i+1)
                throw new IllegalStateException("行を受信できません");
            screen[i]=profile.decode(unhex(r.body));
        }
        return screen;
    }
}
