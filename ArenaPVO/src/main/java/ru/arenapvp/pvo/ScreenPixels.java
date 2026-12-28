package ru.arenapvp.pvo;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.map.MapPalette;

/** Translates RGB to map colours off-thread and builds only the dirty rectangle in each tile. */
final class ScreenPixels {
    record Patch(int tile,int left,int top,int width,int height,byte[] colors) {}
    private static final int[] RGB=new int[248];
    private static final byte[] LOOKUP=new byte[32768];
    static {
        for (int i=4;i<248;i++) RGB[i]=color(i).getRGB();
        for (int key=0;key<LOOKUP.length;key++) {
            int r=(key>>10)*8+4,g=(key>>5&31)*8+4,b=(key&31)*8+4;
            int best=Integer.MAX_VALUE;
            for (int idx=4;idx<248;idx++) {
                int rgb=RGB[idx];
                int dr=r-(rgb>>16&255),dg=g-(rgb>>8&255),db=b-(rgb&255);
                int delta=dr*dr*3+dg*dg*4+db*db*2;
                if(delta<best) { best=delta; LOOKUP[key]=(byte)idx; }
            }
        }
        for(int i=4;i<RGB.length;i++) LOOKUP[key(RGB[i])]=(byte)i;
    }
    @SuppressWarnings("removal")
    private static Color color(int i) { return MapPalette.getColor((byte)i); }
    private static int key(int rgb) { return (rgb>>9&31744)|(rgb>>6&992)|(rgb>>3&31); }
    static int rgb(byte color) { return RGB[color&255]; }
    private final byte[] prev=new byte[Panel.W*Panel.H];

    List<Patch> diff(BufferedImage image) {
        int[] pixels=((DataBufferInt)image.getRaster().getDataBuffer()).getData();
        List<Patch> result=new ArrayList<>(Panel.TILES);
        for (int t=0;t<Panel.TILES;t++) {
            int start=t/Panel.COLS*128*Panel.W+(t%Panel.COLS)*128;
            int left=128,top=128,right=-1,bottom=-1;
            for (int y=0;y<128;y++) {
                int offset=start+y*Panel.W;
                for (int x=0;x<128;x++) {
                    int i=offset+x;
                    byte v=LOOKUP[key(pixels[i])];
                    if (v==prev[i]) continue;
                    prev[i]=v;
                    left=Math.min(left,x); right=Math.max(right,x);
                    top=Math.min(top,y); bottom=y;
                }
            }
            if (right<left) continue;
            int width=right-left+1,height=bottom-top+1;
            byte[] changes=new byte[width*height];
            for(int y=0;y<height;y++)
                System.arraycopy(prev,start+(top+y)*Panel.W+left,changes,y*width,width);
            result.add(new Patch(t,left,top,width,height,changes));
        }
        return result;
    }
    BufferedImage preview() {
        var copy=new BufferedImage(Panel.W,Panel.H,BufferedImage.TYPE_INT_RGB);
        for(int i=0;i<prev.length;i++) copy.setRGB(i%Panel.W,i/Panel.W,rgb(prev[i]));
        return copy;
    }
}
