package ru.arenapvp.pvo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import static java.lang.Math.*;

/** The dialog is 17 lines of styled, clickable text. The standard view only
 * needs Minecraft's uniform font. The optional HD font changes the chart art. */
record MenuView(String prefix,long tick,int radius,int maxRadius,int page,List<Contact> dots,
                int[] ammo,int pause,boolean hd,boolean packAllowed) {
    static final int COUNT=4, HEIGHT=17, PHASES=40, W=278;
    static final int WHITE=0xf5fbff, AQUA=0x40f9d5, BLUE=0x9fe5ef, MUTED=0x96aebb,
        DIM=0x4a6975, YELLOW=0xffdb55, RED=0xff645d, ORANGE=0xffa346;
    static final Key BASE=Key.key("minecraft:uniform"), ART=Key.key("arenapvo:console");
    static final int OFFSET=0xe100, FIELD=0xe300, SIDE=0xf400, ICON=0xf500;
    static final int[] TILES=tileIndex();
    private static int[] tileIndex() {
        try(var in=MenuView.class.getResourceAsStream("/radar-tiles.txt")) {
            int[] ids=Arrays.stream(new String(in.readAllBytes(),java.nio.charset.StandardCharsets.US_ASCII)
                .trim().split("\\s+")).mapToInt(Integer::parseInt).toArray();
            if(ids.length!=PHASES*HEIGHT*7) throw new IllegalStateException("HD tile index length");
            return ids;
        } catch(java.io.IOException e) {throw new java.io.UncheckedIOException(e);}
    }
    static final int[] BITS={1,8,2,16,4,32,64,128};
    static final char[][][] SWEEPS=makeSweeps();
    record Contact(int id,String name,boolean rocket,boolean locked,double dx,double dz,int altitude) {
        int distance(){return (int)round(hypot(dx,dz));}
        int color(){return locked?YELLOW:rocket?RED:ORANGE;}
        String symbol(){return locked?"◎":rocket?"◆":"▲";}
        String action(){return "target/"+id;}
        String label(){return name.replace("Баллистическая ракета","Баллистическая");}
    }
    static int pages(int n){return max(1,(n+COUNT-1)/COUNT);}
    static String two(int n) {return n<10?"0"+n:""+n;}
    int phase() {return (int)(tick/3%PHASES);}
    boolean visible(Contact c){return c.dx*c.dx+c.dz*c.dz<=(double)radius*radius;}
    int x(Contact c){return 77+(int)round(c.dx*63/radius);}
    int y(Contact c){return 76+(int)round(c.dz*63/radius);}

    // Each line is centered independently by Minecraft. Keep the left and right
    // columns fixed even as the numbers change. Units here are GUI pixels.
    static int width(String s) {
        int w=0;
        for(char c:s.toCharArray())w+=switch(c) {
            case '│' -> 1;
            case '[',']','·','.','(',')',':','‹','›' -> 2;
            case '1','I','•','-','<','>','↑' -> 3;
            case 'Д','Щ','щ','№','─','━','—' -> 5;
            default -> c>=0x2800&&c<=0x28ff?3:4;
        };
        return w;
    }
    static String advance(int pixels) {
        return pixels==0?"":String.valueOf((char)(OFFSET+pixels));
    }
    private final class Line {
        final TextComponent.Builder out=Component.text();
        int at;
        void add(String text,int width,int rgb,Key font,String action) {
            if(text.isEmpty())return;
            Component piece=Component.text(text,TextColor.color(rgb)).font(font);
            if(action!=null) {
                piece=piece.clickEvent(ClickEvent.custom(Key.key("arenapvo",prefix+action)));
                if(action.equals("hd"))piece=piece.hoverEvent(Component.text(hd?
                    "Переключить оформление":"HD-графика радара • дополнительный ресурс-пак"));
            }
            out.append(piece);
            at+=width;
        }
        void text(String s,int color,String action){
            if(!hd) {add(s,width(s),color,BASE,action);return;}
            int width=0;
            for(int i=0;i<s.length();i++)width+=s.charAt(i)==' '?3:5;
            add(s,width,color,ART,action);
        }
        void text(String s,int color){text(s,color,null);}
        void graphic(char ch,int amount,String action){add(String.valueOf(ch),amount,WHITE,ART,action);}
        void jump(int target) {
            int dx=target-at;
            if(hd) {
                while(abs(dx)>240) {
                    int n=dx>0?240:-240;
                    add(advance(n),n,WHITE,ART,null);
                    dx-=n;
                }
                add(advance(dx),dx,WHITE,ART,null);
            } else if(dx>0) {
                // Three-pixel dot cells and four-pixel spaces also work with Force Unicode enabled.
                int threes=(4-dx%4)%4;
                if(dx<threes*3) {
                    text("│".repeat(dx),DIM);
                } else {
                    text(" ".repeat((dx-threes*3)/4)+"⠀".repeat(threes),0x293d45);
                }
            }
        }
        Component done(){if(hd) jump(W);else{jump(W-1);text("│",DIM);}return out.build();}
    }

    Component body() {
        var root=Component.text().shadowColor(ShadowColor.none());
        List<Contact> plotted=new ArrayList<>();
        // Cap the drawing cost of crowded maps. All contacts remain available in the paged list.
        for(int begin=page*COUNT,k=0;k<dots.size()&&plotted.size()<48;k++) {
            var c=dots.get((begin+k)%dots.size());
            if(visible(c))plotted.add(c);
        }
        for(int row=0;row<HEIGHT;row++) {
            if(row>0)root.append(Component.newline());
            Line l=new Line();
            if(hd) chartHD(l,row,plotted); else chart(l,row,plotted);
            l.jump(162);
            side(l,row);
            root.append(l.done());
        }
        return root.build();
    }

    private void side(Line l,int row) {
        int pages=pages(dots.size());
        if(row==0) {
            l.text("ЦЕЛИ   "+two(dots.size()),AQUA);
            if(pages>1) {
                l.jump(210);
                l.text(" ◀ ",page==0?DIM:WHITE,"back");
                l.text(" "+(page+1)+"/"+pages+" ",MUTED);
                l.text(" ▶ ",page+1==pages?DIM:WHITE,"next");
            }
        } else if(row>=2 && row<=12) {
            int index=page*COUNT+(row-2)/3;
            if(index<dots.size()) {
                var c=dots.get(index);
                if((row-2)%3==0) {
                    l.text(c.symbol()+"  "+two(c.id)+"   ",c.color(),c.action());
                    l.text(c.label(),c.locked?YELLOW:WHITE,c.action());
                } else if((row-2)%3==1) {
                    l.jump(173);
                    if(c.locked)l.text("Перехватчик в пути",YELLOW,c.action());
                    else l.text(c.distance()+" бл.   "+Grid.direction(c.dx,c.dz)+"   Y "+c.altitude,BLUE,c.action());
                }
            } else if(dots.isEmpty()) {
                switch(row) {
                    case 3 -> l.text("Воздух чист",WHITE);
                    case 5 -> l.text("Ожидание целей",MUTED);
                    case 8 -> l.text("▲  Шахед",ORANGE);
                    case 9 -> l.text("◆  Ракета",RED);
                    case 10 -> l.text("◎  Перехватчик в пути",YELLOW);
                }
            }
        } else if(row==13) {
            l.text("ЗАРЯДЫ   ",MUTED);
            for(int t:ammo)l.text(t==0?"● ":"○ ",t==0?AQUA:DIM);
            if(pause>0) l.text(" "+pause+" с",YELLOW);
            else if(Arrays.stream(ammo).noneMatch(v->v==0))
                l.text(" "+Arrays.stream(ammo).min().orElse(0)+" с",YELLOW);
        } else if(row==15) {
            l.text("[ − ]",radius==maxRadius?DIM:AQUA,"out");
            l.text("  "+radius+" бл.  ",WHITE,"reset");
            l.text("[ + ]",radius==16?DIM:AQUA,"in");
            if(packAllowed){l.jump(hd?249:247);l.text(hd?"[SD]":"[ HD ]",AQUA,"hd");}
        }
    }

    private void chartHD(Line l,int row,List<Contact> targets) {
        // Bitmap providers advance one extra pixel after each glyph.
        var bg=new StringBuilder(22);
        for(int part=0;part<7;part++)
            bg.append((char)(FIELD+TILES[(phase()*HEIGHT+row)*7+part])).append(advance(-1));
        for(int part=0;part<4;part++)
            bg.append((char)(SIDE+row*4+part)).append(advance(-1));
        l.add(bg.toString(),W,WHITE,ART,null);
        // Draw the part of a moving marker inside this nine-pixel line.
        for(int i=targets.size()-1;i>=0;i--) {
            var c=targets.get(i);
            int offset=y(c)-9*row;
            if(offset < -5 || offset>13)continue;
            int type=(c.locked?2:0)+(c.rocket?1:0);
            l.jump(x(c)-5);
            l.graphic((char)(ICON+19*type+5+offset),12,c.action());
        }
        l.jump(162);
    }

    private void chart(Line l,int row,List<Contact> targets) {
        char[] field=SWEEPS[phase()][row];
        Contact[] tags=new Contact[51];
        boolean[] used=new boolean[51];
        for(Contact c:targets) {
            if(y(c)/9!=row)continue;
            int left=Math.clamp(x(c)/3-2,0,47);
            if(used[left]||used[left+1]||used[left+2]||used[left+3])continue;
            tags[left]=c;
            Arrays.fill(used,left,left+4,true);
        }
        for(int col=0;col<51;) {
            Contact c=tags[col];
            if(c!=null) {
                l.text("«"+c.symbol()+"»",c.color(),c.action());
                col+=4;
                continue;
            }
            int label= row==8 ? col==0?'З':col==47?'В':col==23?'⊕':0 :
                col==23 ? row==0?'С':row==16?'Ю':0 : 0;
            if(label!=0&&!used[col]&&!used[col+1]&&!used[col+2]&&!used[col+3]) {
                l.text(" "+(char)label+" ",row==8&&col==23?WHITE:AQUA);
                col+=4;
                continue;
            }
            boolean beam=field[col]>0x28ff;
            int start=col++;
            while(col<51 && tags[col]==null && (field[col]>0x28ff)==beam &&
                col!=23 && col!=47)col++;
            StringBuilder sb=new StringBuilder();
            for(int i=start;i<col;i++) sb.append((char)(0x2800|(field[i]&255)));
            l.text(sb.toString().replace("⠀⠀⠀⠀","   "),beam?0x5effc3:0x42b1b2);
        }
        l.text(" │",DIM);
    }

    private static char[][][] makeSweeps() {
        char[][][] sweeps=new char[PHASES][HEIGHT][51];
        for(int row=0;row<HEIGHT;row++)for(int col=0;col<51;col++) {
            for(int dot=0;dot<8;dot++) {
                double x=(col-25)*3+((dot&1)-.5)*1.5;
                double z=(row-8)*9+((dot>>1)-1.5)*1.9;
                double r=hypot(x,z);
                int bit=BITS[dot];
                boolean line=abs(r-63)<1.02||abs(r-42)<.8||abs(r-21)<.8
                    ||(r<63&&(abs(x)<.8||abs(z)<1||abs(abs(x)-abs(z))<.8));
                for(int phase=0;phase<PHASES;phase++) {
                    if(line)sweeps[phase][row][col]|=bit;
                    double angle=phase*2*PI/PHASES;
                    double projection=x*sin(angle)-z*cos(angle);
                    double d=x*cos(angle)+z*sin(angle);
                    if(r<=63 && projection>0 && (abs(d)<1.2 || d<0&&d>-.38*r&&(row+col+dot)%3==0))
                        sweeps[phase][row][col]|=(char)(0x100|bit);
                }
            }
        }
        for(var sweep:sweeps)for(var row:sweep)for(int col=0;col<51;col++)row[col]|=0x2800;
        return sweeps;
    }
}
