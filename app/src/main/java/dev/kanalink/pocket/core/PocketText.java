package dev.kanalink.pocket.core;

import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The model is asked for display-ready text. These local fallbacks never request another answer. */
public final class PocketText {
    public static final int MAX_INPUT=16384;
    public static final String SHORTENED="\n(イカ ショウリャク)";
    static final String PHONE="(スマホ デ カクニン)";
    private static final Pattern SIMPLE=Pattern.compile("[ぁ-ゖァ-ヶー。、・「」\\n\\x20-\\x5F\\u3000\\uFF61-\\uFF9F\\u3099-\\u309C]+");
    private static final Pattern MARK=Pattern.compile("\\[[1-8]\\]");
    private static final Pattern BOLD=Pattern.compile("(?<![0-9*])\\*\\*([^*\\n]+)\\*\\*(?![0-9*])");
    private static final Pattern UNIT=Pattern.compile("(?<=[0-9]) *(mAh?|mV|mW|MW|kW|kWh|MHz|kHz|GHz|km|cm|mm|kg|ms|mg|mL|MB|Mb|GB|Gb|kbps|Mbps|Gbps|MBps|GBps)(?![A-Za-z])");

    private static boolean pictograph(int cp) {
        return cp>=0x1f000 && cp<=0x1faff || cp>=0x2600 && cp<=0x27ff;
    }
    private static boolean joiner(String text,int at) {
        if(at==0||at+1>=text.length())return false;
        int left=text.codePointBefore(at);
        if(left==0xfe0f&&at>1)left=text.codePointBefore(at-1);
        return pictograph(left)&&pictograph(text.codePointAt(at+1));
    }
    private static void check(String raw) {
        if(raw==null||raw.length()>MAX_INPUT)throw new IllegalArgumentException("answer length");
        for(int i=0;i<raw.length();){
            int cp=raw.codePointAt(i);
            if((Character.isISOControl(cp)&&cp!='\n'&&cp!='\r'&&cp!='\t')
                    ||Character.getType(cp)==Character.SURROGATE
                    ||(Character.getType(cp)==Character.FORMAT && !(cp==0x200d && joiner(raw,i))))
                throw new IllegalArgumentException("unsafe answer");
            i+=Character.charCount(cp);
        }
    }
    // Keep a complete prefix. Do not cut through a surrogate pair, a mark, a
    // citation number or the middle of a numeric quantity.
    private static String shorten(String text) {
        if(text.length()<=Book.ANSWER_LIMIT)return text;
        int cut=Book.ANSWER_LIMIT-SHORTENED.length();
        for(int j=cut;j>cut-128;j--){
            char prev=text.charAt(j-1);
            if("。!?\n".indexOf(prev)>=0){cut=j;break;}
        }
        if(Character.isLowSurrogate(text.charAt(cut)))cut--;
        int next=text.codePointAt(cut);
        while(cut>0 && (Character.getType(next)==Character.NON_SPACING_MARK ||
                next==0xff9e||next==0xff9f||next==0x309b||next==0x309c||next==0x200d||
                text.charAt(cut-1)==0x200d || next>=0x1f3fb&&next<=0x1f3ff)) {
            cut=text.offsetByCodePoints(cut,-1);next=text.codePointAt(cut);
        }
        int open=text.lastIndexOf('[',cut-1);
        if(open>=0 && cut-open<=2 && text.startsWith("]",open+2))cut=open;
        if(cut>0&&numeric(text.charAt(cut))&&numeric(text.charAt(cut-1)))
            while(cut>0&&numeric(text.charAt(cut-1)))cut--;
        return text.substring(0,cut).trim()+SHORTENED;
    }
    private static boolean numeric(char c) {
        return Character.isDigit(c)||"+-−.,%＋－．，％".indexOf(c)>=0;
    }
    private static boolean content(String text,boolean screen) {
        if(text.endsWith(SHORTENED))text=text.substring(0,text.length()-SHORTENED.length());
        text=MARK.matcher(text).replaceAll("");
        for(int i=0;i<text.length();) {
            int cp=text.codePointAt(i);i+=Character.charCount(cp);
            if(screen ? cp>='A'&&cp<='Z'||cp>='0'&&cp<='9'||cp>='ァ'&&cp<='ヶ' :
                    Character.isLetterOrDigit(cp)&&cp!='ー'&&cp!='ｰ')return true;
        }
        return false;
    }

    /** Keep mixed text legible on the phone. Only the pocket view uses glyph
     * substitutions; the stored text, history and citation positions never contain placeholders. */
    static String keep(String raw) {
        check(raw); // scan even the portion that will not be stored
        String text=raw.replace("\r\n","\n").replace('\r','\n').replace('\t',' ')
                .replace('\u2028','\n').replace('\u2029','\n').replace('\u3000',' ').trim();
        text=BOLD.matcher(text).replaceAll("$1");
        text=shorten(text);
        if(SIMPLE.matcher(text).matches()&&text.indexOf('\\')<0)text=Kana.full(text);
        if(text.isEmpty()||text.length()>Book.ANSWER_LIMIT||!content(text,false))return "";
        return text;
    }

    // Exact, whole common expressions only. Never assign readings to the characters of an
    // unfamiliar compound or name one by one. Kana.layout renders unresolved glyphs as '?'.
    private static String reading(String word) {
        switch(word){
            case "東京":return "トウキョウ";
            case "大阪":return "オオサカ";
            case "富士山":return "フジサン";
            case "日本語":return "ニホンゴ";
            case "漢字":return "カンジ";
            case "天気":return "テンキ";
            case "天気予報":return "テンキヨホウ";
            case "気温":return "キオン";
            case "予報":return "ヨホウ";
            case "未確認":return "ミカクニン";
            case "不明":return "フメイ";
            case "禁止":return "キンシ";
            case "危険":return "キケン";
            case "最高気温":return "サイコウキオン";
            case "最低気温":return "サイテイキオン";
            case "気圧":return "キアツ";
            case "湿度":return "シツド";
            case "降水確率":return "コウスイカクリツ";
            case "時間":return "ジカン";
            case "時刻":return "ジコク";
            case "質問":return "シツモン";
            case "回答":return "カイトウ";
            case "検索":return "ケンサク";
            case "出典":return "シュッテン";
            case "確認":return "カクニン";
            case "注意":return "チュウイ";
            case "温度":return "オンド";
            case "電圧":return "デンアツ";
            case "電流":return "デンリュウ";
            case "電力":return "デンリョク";
            case "速度":return "ソクド";
            default:return word;
        }
    }
    private static String unit(String u) {
        switch(u){
            case "mA":return "ミリアンペア";
            case "mAh":return "ミリアンペアジ";
            case "mV":return "ミリボルト";
            case "mW":return "ミリワット";
            case "MW":return "メガワット";
            case "kW":return "キロワット";
            case "kWh":return "キロワットジ";
            case "MHz":return "メガヘルツ";
            case "kHz":return "キロヘルツ";
            case "GHz":return "ギガヘルツ";
            case "km":return "キロメートル";
            case "cm":return "センチメートル";
            case "mm":return "ミリメートル";
            case "kg":return "キログラム";
            case "mg":return "ミリグラム";
            case "ms":return "ミリビョウ";
            case "mL":return "ミリリットル";
            case "kbps":return "キロビット/ビョウ";
            case "Mbps":return "メガビット/ビョウ";
            case "Gbps":return "ギガビット/ビョウ";
            case "MBps":return "メガバイト/ビョウ";
            case "GBps":return "ギガバイト/ビョウ";
            case "Mb":return "メガビット";
            case "MB":return "メガバイト";
            case "Gb":return "ギガビット";
            case "GB":return "ギガバイト";
            default:return u;
        }
    }
    /** A display hint never enters the saved answer or history. Oversize compatibility
     * expansions stay readable on the phone rather than dropping or moving citations. */
    static String view(String saved) {
        if(SIMPLE.matcher(saved).matches()&&saved.indexOf('\\')<0)return saved;
        String text=saved.replace("℃","°C").replace("℉","°F").replace("°C","ド(セッシ)").replace("°F","ド(カシ)")
                .replace("°","ド").replace("￥","エン ").replace("¥","エン ").replace("≠","!=")
                .replace("≤","<=").replace("≥",">=").replace("±","+/-").replace("²","^2").replace("³","^3")
                .replace("…","...").replace('“','「').replace('”','」').replace('『','「').replace('』','」').replace('【','[').replace('】',']')
                .replace('\uFF3C','?').replace('\\','?').replace("\uFE0F","").replace("\u200D","");
        text=Normalizer.normalize(text,Normalizer.Form.NFKC).replace('⁄','/').replace('∕','/');
        Matcher m=UNIT.matcher(text);
        StringBuffer converted=new StringBuffer();
        while(m.find())m.appendReplacement(converted,unit(m.group(1)));
        text=m.appendTail(converted).toString();
        StringBuilder out=new StringBuilder();
        for(int i=0;i<text.length();){
            int start=i,cp=text.codePointAt(i);
            i+=Character.charCount(cp);
            if(Character.isIdeographic(cp)){
                while(i<text.length()&&Character.isIdeographic(text.codePointAt(i)))i+=Character.charCount(text.codePointAt(i));
                String word=text.substring(start,i);
                if(word.equals("晴")&&text.startsWith("れ",i))out.append('ハ');
                else if(word.equals("曇")&&text.startsWith("り",i))out.append("クモ");
                else if(start>0&&Character.isDigit(text.charAt(start-1))&&word.equals("円"))out.append("エン");
                else if(start>0&&Character.isDigit(text.charAt(start-1))&&word.equals("度"))out.append('ド');
                else out.append(reading(word));
            }else out.appendCodePoint(cp);
        }
        String result;
        try {result=Kana.full(out.toString());}
        catch(IllegalArgumentException excessiveExpansion){return PHONE;}
        return content(result,true)?result:PHONE;
    }
    private PocketText() {}
}
