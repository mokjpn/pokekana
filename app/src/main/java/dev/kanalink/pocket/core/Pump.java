package dev.kanalink.pocket.core;

import java.io.IOException;

import static dev.kanalink.pocket.core.Wire.*;

/** Single worker, finite I/O waits, no unbounded queues, no unsolicited writes. */
public final class Pump {
    public interface Port extends AutoCloseable {
        int read(byte[] dst,int timeoutMs) throws IOException;
        void write(byte[] bytes,int timeoutMs) throws IOException;
        @Override void close() throws IOException;
    }
    public interface Clock {
        long now();
        void waitMillis(int ms) throws InterruptedException;
    }
    // Payload bytes returned by the serial driver, decoded frames and completed writes.
    // Do not retain the contents of a read for diagnostics.
    public interface Event { void stats(long raw,long rx,long tx,long bad,long late); }
    private final Protocol protocol;
    private final Clock clock;
    private final Event events;
    private final End end;
    /** PB2 keeps COM0 open. A legacy BASIC still needs time to reopen for input. */
    public static final int AUTO=-1;
    private final int delay;
    private volatile boolean lastFast;
    public boolean lastFast() { return lastFast; }
    private volatile boolean stopped;
    public Pump(Protocol protocol,Clock clock,Event events,End end,int delay) {
        if (delay<AUTO || delay>3000) throw new IllegalArgumentException("wait");
        this.protocol=protocol; this.clock=clock; this.events=events; this.end=end; this.delay=delay;
    }
    public void stop() { stopped=true; }
    public boolean stopped() { return stopped; }
    public void run(Port port) throws IOException, InterruptedException {
        byte[] buffer=new byte[512];
        Reader input=new Reader();
        long raw=0, tx=0, interval=clock.now(), previous=-1, reported=0, lastReport=interval;
        int bytes=0, frames=0;
        try(Port active=port) {
            while(!stopped) {
                int n=active.read(buffer,150);
                if (stopped || n==-1) {
                    if(raw!=reported)events.stats(raw,input.received,tx,input.invalid,input.timeouts);
                    break;
                }
                if(n<0||n>buffer.length) throw new IOException("read length");
                long now=clock.now();
                input.tick(now);
                if(now-interval>=1000) { interval=now; bytes=0; frames=0; }
                raw+=n; bytes+=n;
                if(bytes>8192) throw new IOException("input rate");
                for(int i=0; i<n && !stopped; i++) {
                    Packet f=input.read(buffer[i]&255,now,true);
                    if(f==null) continue;
                    if(++frames>12) throw new IOException("frame rate");
                    if(stopped) break;
                    byte[] response=protocol.reply(f,end);
                    if(response==null) continue;
                    lastFast=f.fast();
                    // Publish RX before the response delay or a possibly blocked write.
                    events.stats(raw,input.received,tx,input.invalid,input.timeouts);
                    int wait=delay==AUTO?(lastFast?100:700):delay;
                    if(wait!=0) clock.waitMillis(wait);
                    if(stopped) break;
                    active.write(response,5500);
                    tx++;
                }
                long sum=input.received+input.invalid+input.timeouts;
                // Coalesce partial reads to avoid posting a UI event per byte.
                if(previous!=sum || (raw!=reported && (reported==0 || n==0 || now-lastReport>=150))) {
                    previous=sum; reported=raw; lastReport=now;
                    events.stats(raw,input.received,tx,input.invalid,input.timeouts);
                }
            }
        }
    }
}
