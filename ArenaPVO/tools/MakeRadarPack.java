import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.StringJoiner;
import java.util.zip.*;
import javax.imageio.ImageIO;
import static java.lang.Math.*;

/** Run with java tools/MakeRadarPack.java output.zip src/main/resources/radar-tiles.txt. Only adds arenapvo:console.
 * Seven small 4x tiles fill one line. Identical tiles are shared between the 40 sweep frames.
 * Thin alpha pins keep the advances of the clipped icons equal on all rows. */
public class MakeRadarPack {
    static final int PHASES=40, W=308,H=306;
    static final String NS="assets/arenapvo/";
    static final StringJoiner providers=new StringJoiner(",","{\"providers\":[","]}");
    static ZipOutputStream zip;
    static void file(String path,byte[] data) throws IOException {
        var entry=new ZipEntry(path);
        entry.setTimeLocal(java.time.LocalDateTime.of(2026,1,1,0,0));
        zip.putNextEntry(entry);zip.write(data);zip.closeEntry();
    }
    static void meta(String path,String json) throws IOException {file(path,json.getBytes(StandardCharsets.UTF_8));}
    static void atlas(String name,BufferedImage image,String[] chars) throws IOException {
        var bytes=new ByteArrayOutputStream();
        ImageIO.write(image,"png",bytes);
        file(NS+"textures/font/"+name+".png",bytes.toByteArray());
        providers.add("{\"type\":\"bitmap\",\"file\":\"arenapvo:font/"+name+
            ".png\",\"height\":9,\"ascent\":7,\"chars\":[\""+String.join("\",\"",chars)+"\"]}");
    }
    static Graphics2D ctx(BufferedImage b) {
        Graphics2D g=b.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,RenderingHints.VALUE_STROKE_PURE);
        return g;
    }
    static Color color(int rgb){return new Color(rgb);}
    static void line(Graphics2D g,double x1,double y1,double x2,double y2) {
        g.draw(new Line2D.Double(x1,y1,x2,y2));
    }
    static void label(Graphics2D g,String s,int x,int y) {
        g.drawString(s,x-g.getFontMetrics().stringWidth(s)/2,y+5);
    }
    static BufferedImage field(int frame) {
        var b=new BufferedImage(W*2,H*2,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=ctx(b);g.scale(2,2);
        g.setColor(color(0x06161c));g.fillRect(0,0,W,H);
        g.setColor(color(0x203c43));g.drawRect(0,0,W,H-1);
        g.translate(154,152);
        g.setPaint(new RadialGradientPaint(0,0,126,new float[]{0,1},
            new Color[]{color(0x0d3036),color(0x081d25)}));
        g.fillOval(-126,-126,252,252);
        g.setColor(color(0x10363d));
        for(int i=-5;i<=5;i++) {
            double a=21*i,z=sqrt(126*126-a*a);
            line(g,a,-z,a,z);line(g,-z,a,z,a);
        }
        for(int i=0;i<120;i++){
            double a=i*PI/60,s=sin(a),c=-cos(a),r=i%10==0?138:i%5==0?134:131;
            g.setColor(color(i%10==0?0x76edda:0x377c80));
            line(g,s*128,c*128,s*r,c*r);
            if(i%10==0) {
                g.setColor(color(i%30==0?0x438489:0x1d4b52));line(g,0,0,s*126,c*126);
            }
        }
        for(int radius:new int[]{42,84,126}) {
            g.setStroke(new BasicStroke(radius==126?1.5f:1f));
            g.setColor(color(radius==126?0x3fc7b3:0x327379));
            g.drawOval(-radius,-radius,2*radius,2*radius);
        }
        double angle=frame*2*PI/PHASES;
        // Continuous, fading fan without visible spokes between arc segments.
        for(int v=52;v<556;v++)for(int u=56;u<560;u++) {
            double xp=u+.5-308,yp=v+.5-304;
            if(xp*xp+yp*yp>252*252) continue;
            double gap=(angle-atan2(xp,-yp)+2*PI)%(2*PI);
            if(gap>1)continue;
            double mix=.54*pow(1-gap,1.65);
            int rgb=b.getRGB(u,v);
            int red=(int)((rgb>>16&255)*(1-mix)+7*mix);
            int green=(int)((rgb>>8&255)*(1-mix)+245*mix);
            int blue=(int)((rgb&255)*(1-mix)+175*mix);
            b.setRGB(u,v,0xff000000|(red<<16)|(green<<8)|blue);
        }
        double x=126*sin(angle),y=-126*cos(angle);
        g.setColor(color(0x55ffda));line(g,0,0,x,y);
        g.fill(new Ellipse2D.Double(x-2.7,y-2.7,5.4,5.4));
        g.setColor(color(0x041114));g.fillOval(-8,-8,16,16);
        g.setColor(color(0x58ecc6));g.drawOval(-7,-7,14,14);
        g.setColor(color(0xffffff));g.fillOval(-3,-3,6,6);
        g.setFont(new Font("DejaVu Sans",Font.BOLD,13));
        g.setColor(color(0x62f5d6));label(g,"С",0,-144);
        g.setColor(color(0x94b6bf));
        label(g,"Ю",0,144);label(g,"З",-145,0);label(g,"В",145,0);
        g.dispose();
        return b;
    }
    // Lossless geometry, compact palette for the opaque teal chart.
    static BufferedImage indexed(BufferedImage b) {
        int[] pixels=b.getRGB(0,0,b.getWidth(),b.getHeight(),null,0,b.getWidth());
        var counts=new java.util.TreeMap<Integer,Integer>();
        for(int p:pixels) counts.merge(p,1,Integer::sum);
        // Farthest-point samples preserve infrequent but bright bearing marks.
        int[] palette=new int[256];
        int[] colors=counts.keySet().stream().mapToInt(Integer::intValue).toArray();
        int[] best=new int[colors.length],which=new int[colors.length];
        java.util.Arrays.fill(best,Integer.MAX_VALUE);
        int next=0;
        for(int j=0;j<palette.length;j++) {
            int p=palette[j]=colors[next],far=-1;
            for(int i=0;i<colors.length;i++){
                int q=colors[i],dr=(p>>16&255)-(q>>16&255),dg=(p>>8&255)-(q>>8&255),db=(p&255)-(q&255);
                int diff=dr*dr+2*dg*dg+db*db;
                if(diff<best[i]){best[i]=diff;which[i]=j;}
                if(best[i]>far){far=best[i];next=i;}
            }
        }
        var image=new BufferedImage(b.getWidth(),b.getHeight(),BufferedImage.TYPE_BYTE_INDEXED,
            new java.awt.image.IndexColorModel(8,256,palette,0,false,-1,java.awt.image.DataBuffer.TYPE_BYTE));
        for(int i=0;i<colors.length;i++)counts.put(colors[i],which[i]);
        var data=((java.awt.image.DataBufferByte)image.getRaster().getDataBuffer()).getData();
        for(int i=0;i<pixels.length;i++)data[i]=counts.get(pixels[i]).byteValue();
        return image;
    }
    static void scope(Path index) throws IOException {
        var unique=new java.util.ArrayList<int[]>();
        var tiles=new java.util.HashMap<java.nio.IntBuffer,Integer>();
        StringBuilder map=new StringBuilder();
        for(int frame=0;frame<PHASES;frame++) {
            var f=field(frame);
            for(int y=0;y<17;y++) for(int x=0;x<7;x++) {
                int[] raw=f.getRGB(x*88,y*36,88,36,null,0,88);
                int tile=tiles.computeIfAbsent(java.nio.IntBuffer.wrap(raw),k->{unique.add(raw);return unique.size()-1;});
                map.append(tile).append(x==6?'\n':' ');
            }
        }
        int rows=(unique.size()+15)/16;
        var b=new BufferedImage(16*88,36*rows,BufferedImage.TYPE_INT_ARGB);
        String[] glyphs=new String[rows];
        for(int i=0;i<16*rows;i++){
            int u=i%16,v=i/16;
            if(u==0)glyphs[v]="";
            if(i<unique.size())b.setRGB(u*88,v*36,88,36,unique.get(i),0,88);
            glyphs[v]+=(char)(0xe300+i);
        }
        if(unique.size()>0x1100)throw new IOException("Tile count");
        System.out.println("Distinct radar tiles "+unique.size());
        Files.writeString(index,map);
        atlas("scope",indexed(b),glyphs);
    }
    static void side() throws IOException {
        var b=new BufferedImage(496,612,BufferedImage.TYPE_INT_ARGB);
        var g=ctx(b);g.scale(2,2);
        g.setColor(color(0x0b1c23));g.fillRect(0,0,248,306);
        g.setColor(color(0x102930));g.fillRect(0,0,248,24);
        g.setColor(color(0x0d232b));g.fillRect(0,228,248,78);
        g.setColor(color(0x214149));g.drawRect(0,0,247,305);
        for(int y:new int[]{24,228,258})line(g,0,y,248,y);
        g.dispose();
        String[] glyphs=new String[17];
        for(int i=0;i<17;i++){glyphs[i]="";for(int j=0;j<4;j++)glyphs[i]+=(char)(0xf400+i*4+j);}
        atlas("readout",b,glyphs);
    }
    static void marks() throws IOException {
        var b=new BufferedImage(44*19,36*4,BufferedImage.TYPE_INT_ARGB);
        String[] glyphs=new String[4];
        for(int type=0;type<4;type++){
            glyphs[type]="";
            for(int i=0;i<19;i++){
                int x=i*22,y=type*18;
                Graphics2D g=ctx(b);g.scale(2,2);
                g.setClip(x,y,22,18);
                g.translate(x+10,y+2*(i-5)+1);
                Polygon shape=type%2==0?new Polygon(new int[]{0,8,0,-8},new int[]{-9,7,4,7},4):
                    new Polygon(new int[]{0,8,0,-8},new int[]{-8,0,8,0},4);
                g.setStroke(new BasicStroke(3.2f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                g.setColor(color(0x020e14));g.draw(shape);
                g.setColor(color(type>=2?0xffde39:type==0?0xff972d:0xff484c));g.fill(shape);
                g.setStroke(new BasicStroke(1f));g.setColor(Color.WHITE);g.draw(shape);
                if(type>=2){g.setColor(color(0x172327));g.fillOval(-3,-3,6,6);}
                g.dispose();
                b.setRGB(x*2+43,y*2,0x01000000);
                glyphs[type]+=(char)(0xf500+type*19+i);
            }
        }
        atlas("marks",b,glyphs);
    }
    static void text() throws IOException {
        var names="АБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯабвгдеёжзийклмнопрстуфхцчшщъыьэюяABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789/.-[+−]•▲◆◎●○◀▶│";
        var b=new BufferedImage(20*16,36*((names.length()+15)/16),BufferedImage.TYPE_INT_ARGB);
        var glyphs=new String[b.getHeight()/36];
        var font=new Font("DejaVu Sans",Font.PLAIN,25);
        var fm=new java.awt.font.FontRenderContext(null,true,true);
        for(int i=0;i<glyphs.length*16;i++) {
            int u=i%16,v=i/16;
            if(u==0)glyphs[v]="";
            if(i>=names.length()){glyphs[v]+=(char)(0xf700+i);continue;}
            char ch=names.charAt(i);
            var stroke=font.createGlyphVector(fm,""+ch).getOutline();
            var bounds=stroke.getBounds2D();
            var g=ctx(b);
            g.setClip(20*u,36*v,20,36);
            g.translate(20*u+8,36*v+27);
            double scale=min(1.,16/max(1,bounds.getWidth()));
            g.scale(scale,1);
            g.translate(-bounds.getCenterX(),0);
            g.setColor(Color.WHITE);
            g.fill(stroke);
            g.dispose();
            b.setRGB(20*u+15,36*v,0x01000000);
            glyphs[v]+=ch;
        }
        atlas("type",b,glyphs);
    }
    public static void main(String[] args) throws Exception {
        try(var out=new ZipOutputStream(Files.newOutputStream(Path.of(args[0])))) {
            zip=out;
            meta("pack.mcmeta","{\"pack\":{\"description\":\"ArenaPVO • Радар HD\",\"min_format\":[97,1],\"max_format\":[97,1]}}");
            var moves=new StringJoiner(",","{\"type\":\"space\",\"advances\":{","}}");
            for(int i=-240;i<=240;i++)moves.add("\""+(char)(0xe100+i)+"\":"+i);
            moves.add("\" \":3");
            providers.add(moves.toString());
            file("DejaVu-notice.txt",Files.readAllBytes(Path.of("tools/DejaVu-notice.txt")));
            scope(Path.of(args[1]));side();marks();text();
            meta(NS+"font/console.json",providers.toString());
        }
    }
}
