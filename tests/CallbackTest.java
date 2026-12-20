package dev.kanalink.pocket;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import static dev.kanalink.pocket.Plan.*;
import static dev.kanalink.pocket.PlanTest.*;

/** Browser-shaped requests sent exclusively to a temporary IPv4 loopback socket on this machine. */
public final class CallbackTest {
    static int port(PlanCallback listener)throws Exception{
        URI url=new URI(listener.attempt.callback);
        check(url.getHost().equals("127.0.0.1")&&url.getScheme().equals("http"));
        return url.getPort();
    }
    static Socket connect(int port)throws Exception{
        Socket socket=new Socket(Proxy.NO_PROXY);socket.setSoTimeout(3500);
        socket.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}),port),1000);
        return socket;
    }
    static void probe(PlanCallback listener,String target,String host,boolean match)throws Exception{
        try(Socket socket=connect(port(listener))){
            String head="GET "+target+" HTTP/1.1\r\nHost: "+host+"\r\nAccept: text/html\r\n\r\n";
            socket.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            String page=PlanNet.read(socket.getInputStream(),10000);
            check(page.startsWith(match?"HTTP/1.1 200":"HTTP/1.1 400"));
            check(page.contains("Cache-Control: no-store")&&page.contains("Referrer-Policy: no-referrer"));
            check(!page.contains("fake")&&!page.contains(listener.attempt.state)&&!page.contains(CLIENT));
        }
    }
    public static void main(String[]args)throws Exception{
        ExecutorService browser=Executors.newSingleThreadExecutor();
        try{
            try(PlanCallback receiver=new PlanCallback(HOST,"",12)){
                Future<Grant> grant=browser.submit(receiver::await);
                String target=target(receiver.attempt),host="127.0.0.1:"+port(receiver);
                probe(receiver,target,"example.invalid",false);
                probe(receiver,target,host+"\r\nHost: "+host,false);
                probe(receiver,target+"&state=fake",host,false);
                probe(receiver,target.replace(receiver.attempt.state,"fake"),host,false);
                probe(receiver,"/favicon.ico",host,false);
                probe(receiver,target,host,true);
                check(grant.get(3,TimeUnit.SECONDS).id.equals(CLIENT));
                reject(()->connect(port(receiver)).close());
            }
            try(PlanCallback receiver=new PlanCallback(HOST,CLIENT,12)){
                Future<Grant> grant=browser.submit(receiver::await);
                probe(receiver,CALLBACK+"?state="+receiver.attempt.state+"&error=access_denied","127.0.0.1:"+port(receiver),true);
                check(grant.get(3,TimeUnit.SECONDS).denied);
            }
            try(PlanCallback receiver=new PlanCallback(HOST,CLIENT,3)){
                Future<Grant> grant=browser.submit(receiver::await);
                try(Socket incomplete=connect(port(receiver))){
                    incomplete.getOutputStream().write(utf("GET /auth/callback HTTP/1.1\r\n"));
                    receiver.close();
                    try {grant.get(1,TimeUnit.SECONDS);throw new AssertionError();}
                    catch(ExecutionException e){check(e.getCause() instanceof IOException);}
                }
            }
            try(PlanCallback receiver=new PlanCallback(HOST,CLIENT,1)){
                try {receiver.await();throw new AssertionError();}
                catch(SocketTimeoutException ok){check(true);}
            }
        }finally{browser.shutdownNow();}
        System.out.println("PASS "+count+" checks on local browser callback, ephemeral port, rejection and timeout");
    }
}
