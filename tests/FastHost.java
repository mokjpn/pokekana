package dev.kanalink.pocket.core;

import java.io.*;

/** Binary stdin/stdout test port through the production USB loop. No Android, network or API credentials. */
public final class FastHost {
    private static final class Console implements Pump.Port, Pump.Clock {
        long now;
        public int read(byte[] dst,int timeout) throws IOException {
            now+=250; // independent bursts, arbitrary fragmentation
            return System.in.read(dst,0,17);
        }
        public void write(byte[] bytes,int timeout) {
            System.out.write(bytes,0,bytes.length);
            System.out.flush();
        }
        public void close() {}
        public long now() { return now; }
        public void waitMillis(int ms) { now+=ms; }
    }
    public static void main(String[] args) throws Exception {
        if (args.length!=1 || !args[0].matches("ECHO|DEMO|MANUAL|PAGES|WAIT")) throw new IllegalArgumentException();
        String mode=args[0];
        Book book=Book.create(Book.newId(),"PB2",data->{},()->{});
        if (mode.equals("PAGES")) {
            String id=book.ticket(true);
            book.submit(id,"TEST",true,Book.Mode.MANUAL,null);
            StringBuilder b=new StringBuilder();
            for(int p=1;p<=5;p++) for(int i=0;i<(Boolean.getBoolean("terminal.e5")?159:127);i++) b.append((char)('A'+p-1));
            book.resolveManual(id,b.toString());
            mode="ECHO";
        }
        boolean waiting=mode.equals("WAIT");
        Book.Mode kind=waiting?Book.Mode.MANUAL:Book.Mode.valueOf(mode);
        Console port=new Console();
        int model=Boolean.getBoolean("terminal.vx4")?Profile.VX4:
                Boolean.getBoolean("terminal.e5")?Profile.E500:Boolean.getBoolean("terminal.ai2")?Profile.OM53B:Profile.PB1000;
        Protocol protocol=new Protocol(Profile.preset(model),book,true,kind,null,null);
        new Pump(protocol,port,(rawRx,rx,tx,bad,late)->{
            // Model a human finishing a reply on the phone after the first poll.
            if (waiting && tx==3 && book.pendingManual()!=null) {
                try {book.resolveManual(book.pendingManual().ticket,"ガパ\nOK");}
                catch(Exception e){throw new AssertionError(e);}
            }
        },Wire.End.CRLF,model==Profile.E500?300:Pump.AUTO).run(port);
        System.err.println("turns="+book.size());
    }
}
