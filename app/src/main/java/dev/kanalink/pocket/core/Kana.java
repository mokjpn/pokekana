package dev.kanalink.pocket.core;

import java.io.ByteArrayOutputStream;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** NFKC first, then one-byte groups. Never split a voiced kana at the right edge. */
public final class Kana {
    private static final Map<Character, String> HALF = new HashMap<>();
    private static final Map<Character, String> ROMAN = new HashMap<>();
    static {
        for (char c = '\uff61'; c <= '\uff9d'; c++) {
            String wide = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFKC);
            HALF.put(wide.charAt(0), String.valueOf(c));
        }
        HALF.put('ヮ',"ﾜ"); HALF.put('ヵ',"ｶ"); HALF.put('ヶ',"ｹ");
        HALF.put('ヰ',"ｲ"); HALF.put('ヱ',"ｴ");
        String kana = "アイウエオカキクケコサシスセソタチツテトナニヌネノハヒフヘホマミムメモヤユヨラリルレロワヲン"
                + "ガギグゲゴザジズゼゾダヂヅデドバビブベボパピプペポヴァィゥェォャュョッヮヵヶヰヱー。「」、・";
        String[] letters = ("A I U E O KA KI KU KE KO SA SHI SU SE SO TA CHI TSU TE TO NA NI NU NE NO HA HI FU HE HO "
                + "MA MI MU ME MO YA YU YO RA RI RU RE RO WA WO N "
                + "GA GI GU GE GO ZA JI ZU ZE ZO DA JI ZU DE DO BA BI BU BE BO PA PI PU PE PO VU A I U E O YA YU YO TSU WA KA KE I E - . [ ] , /").split(" ");
        if (letters.length != kana.length()) throw new AssertionError("Roman table");
        for (int i=0; i<letters.length; i++) ROMAN.put(kana.charAt(i), letters[i]);
    }

    public static String full(String text) {
        if (text == null || text.length() > 4096) throw new IllegalArgumentException("文字数の上限を超えています");
        text = text.replace("\r\n","\n").replace('\r','\n').replace('\t',' ')
                .replace('\u309b','\u3099').replace('\u309c','\u309a')
                .replace('\u2028','\n').replace('\u2029','\n');
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC);
        StringBuilder out = new StringBuilder();
        for (int i=0; i<normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (c >= 'ぁ' && c <= 'ゖ') c += 0x60;
            if (c >= 'a' && c <= 'z') c -= 32;
            switch (c) {
                case '−': case '—': case '–': c='-'; break;
                case '“': case '”': c='"'; break;
                case '‘': case '’': c='\''; break;
                case '〜': case '~': c='-'; break;
                case '\\': case '¥': c='/'; break;
                case '×': c='*'; break;
                case '÷': c='/'; break;
                case '→': out.append("->"); continue;
                case '←': out.append("<-"); continue;
            }
            out.append(c);
        }
        if (out.length() > 4096) throw new IllegalArgumentException("正規化後の上限を超えています");
        return out.toString();
    }

    private static String kana(char c) {
        String plain = HALF.get(c);
        if (plain != null) return plain;
        String n = Normalizer.normalize(String.valueOf(c),Normalizer.Form.NFD);
        if (n.length() == 2 && HALF.containsKey(n.charAt(0))) {
            if (n.charAt(1) == '\u3099') return HALF.get(n.charAt(0)) + "ﾞ";
            if (n.charAt(1) == '\u309a') return HALF.get(n.charAt(0)) + "ﾟ";
        }
        return null;
    }

    /** Format only the display. The saved turn, USB question and AI transcript stay unlabelled. */
    public static Pages turn(Profile profile,Book.Turn t) {
        // Use the stored mode even when viewing old AI replies in an offline session.
        if (t.state==Book.State.DONE && t.mode==Book.Mode.RELAY) {
            String view=PocketText.view(t.answer);
            try {
                Pages pages=dialogue(profile,t.question,view);
                return view.equals(t.answer)?pages:new Pages(pages,view.equals(PocketText.PHONE));
            } catch(IllegalArgumentException tooLarge) {
                // A very small custom screen can exceed 999 pages. Keep the full text on the phone.
                return new Pages(dialogue(profile,t.question,PocketText.PHONE),true);
            }
        }
        if (t.state==Book.State.DONE && t.mode==Book.Mode.MANUAL)
            return dialogue(profile,t.question,t.answer);
        return layout(profile,t.display());
    }

    public static boolean hasQuestion(String text) {
        if (text==null) return false;
        for (int i=0;i<text.length();i++) {
            char c=text.charAt(i);
            if (!Character.isWhitespace(c) && !Character.isSpaceChar(c)) return true;
        }
        return false;
    }

    /** Also used for the manual confirmation so the preview and the saved page count agree. */
    public static Pages dialogue(Profile profile,String question,String answer) {
        if (hasQuestion(question)) {
            try {
                // Wrap both fields together: the reserved lower-right cell depends on the
                // actual row, including lines consumed by the question and both labels.
                return layout(profile,"Q: "+question+"\nA: "+answer);
            } catch (IllegalArgumentException tooLarge) {
                // Exceptionally expansive NFKC text on the phone or a 999-page custom
                // layout can exceed the existing display limits. Keep the answer readable.
                Pages only=layout(profile,answer);
                return new Pages(profile,only.lines,only.replacements,true);
            }
        }
        return layout(profile,answer);
    }

    /** Conversion is explicit about loss. Spaces and empty interior rows are preserved. */
    public static Pages layout(Profile p, String input) {
        String text = full(input);
        List<byte[]> lines = new ArrayList<>();
        ByteArrayOutputStream line = new ByteArrayOutputStream(p.cols);
        int replacements = 0;
        // PB-1000 PRINT advances at the lower right. Leave that cell free.
        // Apply to the preview and both protocols so page numbers agree.
        boolean reserveCorner=p.supportsK2();
        for (int i=0; i<text.length();) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\n') {
                lines.add(line.toByteArray());
                line.reset();
                continue;
            }
            String group = null;
            // SHARP INPUT # treats a comma as a field separator. Only change
            // the display, keeping the original question and answer in Book.
            if (cp=='[' && i+1<text.length() && text.charAt(i)>='1' && text.charAt(i)<='8' && text.charAt(i+1)==']') {
                group=text.substring(i-1,i+2);i+=2; // Keep a citation marker on one row.
            } else if (cp==',' && p.model==Profile.E500 && reserveCorner) group="､";
            else if (cp >= 32 && cp <= 126) group = String.valueOf((char)cp);
            else if (cp <= 0xffff) {
                char c = (char)cp;
                group = p.roman ? ROMAN.get(c) : kana(c);
                if (p.roman && group != null && i < text.length()) {
                    char next = text.charAt(i);
                    String right = ROMAN.get(next);
                    if (c == 'ッ' && right != null && "KSTPHGMBDJZFR".indexOf(right.charAt(0))>=0)
                        group = right.substring(0,1);
                    if ("ャュョ".indexOf(next) >= 0 && "キギシジチヂニヒビピミリ".indexOf(c) >= 0) {
                        group = group.substring(0,group.length()-1)
                                + ("シジチヂ".indexOf(c)>=0 ? right.substring(1) : right);
                        i++;
                    }
                }
            }
            if (group == null) { group = "?"; replacements++; }
            int width=p.cols-(reserveCorner && lines.size()%p.rows==p.rows-1?1:0);
            if (line.size() + group.length() > width) {
                lines.add(line.toByteArray());
                line.reset();
            }
            for (int j=0; j<group.length(); j++) line.write(p.encode(group.charAt(j)));
        }
        if (line.size()>0 || lines.isEmpty() || text.endsWith("\n")) lines.add(line.toByteArray());
        if (lines.size()>999*p.rows) throw new IllegalArgumentException("999 ページを超えました");
        return new Pages(p,lines,replacements,false);
    }

    public static final class Pages {
        private final Profile profile;
        private final List<byte[]> lines;
        public final int count, replacements;
        public final boolean questionOmitted, adapted, onPhone;
        private Pages(Pages base,boolean onPhone) {
            profile=base.profile;lines=base.lines;count=base.count;replacements=base.replacements;
            questionOmitted=base.questionOmitted;adapted=true;this.onPhone=onPhone;
        }
        int width(){return profile.cols;}
        private Pages(Profile profile,List<byte[]> lines,int replacements,boolean questionOmitted) {
            this.questionOmitted=questionOmitted;adapted=false;onPhone=false;
            this.profile = profile;
            this.lines = lines;
            count = (lines.size()+profile.rows-1)/profile.rows;
            this.replacements = replacements;
        }
        public byte[] row(int page, int row) {
            if (page<1 || page>count || row<1 || row>profile.rows) throw new IllegalArgumentException("ページ範囲外");
            int index=(page-1)*profile.rows+row-1;
            return index < lines.size() ? lines.get(index).clone() : new byte[0];
        }
        public String text(int page,int row) { return profile.decode(row(page,row)); }
    }
    private Kana() {}
}
