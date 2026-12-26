package dev.kanalink.pocket.core;

import java.util.Arrays;

/** Screen geometry and one-byte glyph table. A preset never certifies wiring. */
public final class Profile {
    // These indices also key saved preferences. Keep 0..8 in the original order.
    public static final int VX4=0, PB1000=4, E500=6, CUSTOM=8, OM53B=9;
    public static final String[] MODELS = {"VX-4", "Z-1GR", "FX-890P", "Z-1", "PB-1000", "AI-1000", "PC-E500", "PC-E200", "カスタム", "AI-1000＋OM-53B"};
    // Preference IDs are not Spinner positions. The legacy names above are retained for
    // reading older data and protocol tests. Only these four are selectable in the app.
    private static final int[] PICKER={VX4,PB1000,E500,OM53B};
    public static String[] choices(){
        String[] result=new String[PICKER.length];
        for(int i=0;i<result.length;i++)result[i]=MODELS[PICKER[i]];
        return result;
    }
    public static int position(int id){
        for(int i=0;i<PICKER.length;i++)if(PICKER[i]==id)return i;
        return -1;
    }
    public static int atPosition(int position){
        if(position<0||position>=PICKER.length)throw new IllegalArgumentException("機種を選択してください");
        return PICKER[position];
    }
    private static final int[] WIDTHS = {32,32,32,32,32,32,40,24,24,32};
    public final int model, cols, rows;
    public final boolean roman;
    public final String mapping;
    private final int[] code = new int[63], inverse = new int[256];

    public Profile(int model, int cols, int rows, boolean roman, String mapping) {
        if (model < 0 || model >= MODELS.length || cols < 8 || cols > 40 || rows < 1 || rows > 8)
            throw new IllegalArgumentException("表示は 8～40 桁・1～8 行です");
        this.model = model;
        this.cols = cols;
        this.rows = rows;
        this.roman = roman;
        this.mapping = mapping;
        if (!mapping.isEmpty() && !mapping.matches("[0-9A-Fa-f]{126}"))
            throw new IllegalArgumentException("仮名表は 63 バイト、16進数 126 桁です");
        Arrays.fill(inverse, -1);
        for (int i = 0; i < code.length; i++) {
            int b = mapping.isEmpty() ? 0xa1 + i : Integer.parseInt(mapping.substring(2*i, 2*i+2),16);
            if (b < 0x80 || inverse[b] >= 0)
                throw new IllegalArgumentException("仮名表には 80～FF を重複なく指定してください");
            code[i] = b;
            inverse[b] = i;
        }
    }

    public static Profile preset(int model) {
        if (model < 0 || model >= MODELS.length) throw new IllegalArgumentException("機種番号");
        return new Profile(model, WIDTHS[model], 4, false, "");
    }

    public boolean hasTerminal() { return position(model)>=0; }
    public String terminal() { return model==VX4 ? "VX4" : model==OM53B ? "AI2" : model==PB1000 ? "PB2" : model==E500 ? "E5" : "ポケコン"; }
    public boolean supportsK2() {
        return hasTerminal() && cols==WIDTHS[model] && rows==Fast.ROWS && !roman && mapping.isEmpty();
    }
    public String name() { return MODELS[model]; }
    public String encoding() { return roman ? "英数" : mapping.isEmpty() ? "カナ仮表" : "個別表"; }
    public String spec() { return (cols < 10 ? "0" : "") + cols + rows + (roman ? "A" : mapping.isEmpty() ? "K" : "M"); }

    /** A character probe, not a claim about any ROM. All examples pass through the selected map. */
    public String chart() {
        StringBuilder text=new StringBuilder();
        text.append("ASCII  A=41 (65)  0=30 (48)\n");
        if(roman)return text.append("英数モードでは仮名を送信しません。").toString();
        text.append("表示　16進 (10進)\n");
        for (int i=0;i<code.length;i++) {
            char c=(char)('\uff61'+i);
            text.append(c).append("  ").append(Wire.hex(new byte[]{(byte)code[i]}))
                .append(" (").append(code[i]).append(")").append(i%3==2 ? "\n" : "   ");
        }
        return text.toString();
    }

    public String[] sample() {
        String[] out=new String[rows];
        String[] kana={"READY","アイウエオ","ガギグゲゴ","パピプペポ"};
        for(int i=0;i<rows;i++) {
            if(i>=kana.length){out[i]="";continue;}
            out[i]=Kana.layout(this,kana[i]).text(1,1);
        }
        return out;
    }

    int encode(char c) {
        if (c >= ' ' && c <= '~') return c;
        if (!roman && c >= '\uff61' && c <= '\uff9f') return code[c - 0xff61];
        throw new IllegalArgumentException("文字表外");
    }

    /** No control characters are valid in a single display row or a question. */
    public String decode(byte[] bytes) {
        StringBuilder s = new StringBuilder();
        for (byte value : bytes) {
            int n = value & 255;
            if (n >= 32 && n <= 126) s.append((char)n);
            else if (!roman && inverse[n] >= 0) s.append((char)(0xff61 + inverse[n]));
            else throw new IllegalArgumentException("バイトが文字表外です");
        }
        return s.toString();
    }
}
