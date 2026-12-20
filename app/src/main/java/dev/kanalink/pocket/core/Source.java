package dev.kanalink.pocket.core;

import java.net.URI;
import java.util.*;

/** Only links supplied in typed search annotations can enter the local citation list. */
public final class Source {
    public static final int MAX_COUNT=8, TOTAL=4096;
    public final String url, host;
    public Source(String url) {
        if (url==null || url.length()>2048 || !url.startsWith("https://") ||
                url.matches("(?s).*[\\p{Cc}\\p{Cf}\\p{Z}].*"))
            throw new IllegalArgumentException("url");
        URI uri=URI.create(url);
        String name=uri.getHost();
        if (name==null || !name.equalsIgnoreCase(uri.getRawAuthority()) || name.length()>253 ||
                !name.matches("(?i)[a-z0-9.-]+\\.[a-z][a-z0-9-]*") ||
                name.toLowerCase(Locale.ROOT).matches(".*\\.(local|localhost|internal|lan|home|onion)") ||
                url.matches("(?i).*%(00|0a|0d).*")) throw new IllegalArgumentException("host");
        this.url=uri.toASCIIString();
        if(this.url.length()>2048)throw new IllegalArgumentException("url");
        host=name.toLowerCase(Locale.ROOT);
    }
    public static List<Source> checked(List<Source> links,String text) {
        if (links.isEmpty()) return Collections.emptyList();
        if (links.size()>MAX_COUNT) throw new IllegalArgumentException("sources");
        List<Source> copy=new ArrayList<>();
        int size=0;
        for (Source link:links) {
            if (link==null || (size+=link.url.length())>TOTAL || !text.contains("["+(copy.size()+1)+"]"))
                throw new IllegalArgumentException("reference");
            copy.add(link);
        }
        return Collections.unmodifiableList(copy);
    }
}
