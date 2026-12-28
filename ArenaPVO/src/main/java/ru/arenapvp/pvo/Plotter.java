package ru.arenapvp.pvo;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import static java.lang.Math.*;
import static ru.arenapvp.pvo.Scope.*;

/** Rasterises a contiguous chart first. Tiling happens only after the chart is complete. */
final class Plotter {
    private static final Color BG=c(0x0d0d0d), PANE=c(0x151515), BOX=c(0x282828), EDGE=c(0x3d4040);
    private static final Color INK=c(0xfffcf5), GRAY=c(0xa4a8b8), FAINT=c(0x757575);
    private static final Color GREEN=c(0x14b485), MINT=c(0x5cdbd5), DARK=c(0x0b4246);
    private static final Color ALERT=c(0xff0000), CORAL=c(0xf27fa5), AMBER=c(0xfaee4d);
    private static final Color[] HEIGHT={c(0x151515),c(0x0b4246),c(0x36431b),c(0x151515),c(0x2e3030),c(0x43584f)};
    private final ScreenPixels diff=new ScreenPixels();
    private final BufferedImage surface=image(),base=image();
    private byte[] lastMap;
    private int lastRadius;
    private static BufferedImage image() {return new BufferedImage(Panel.W,Panel.H,BufferedImage.TYPE_INT_RGB);}
    private static Color c(int rgb) { return new Color(rgb); }
    private static final Ellipse2D CIRCLE=new Ellipse2D.Double(CX-R,CY-R,2*R,2*R);
    private static final Font SMALL=font(12,true),BODY=font(14,false),NUM=font(14,true),
        NAME=font(16,true),TITLE=font(21,true);
    private static Font font(int size,boolean bold) {
        return new Font(Font.SANS_SERIF,bold?Font.BOLD:Font.PLAIN,size);
    }
    private static Graphics2D graphics(BufferedImage img) {
        Graphics2D g=img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g;
    }
    private static void box(Graphics2D g,int x,int y,int w,int h,int r,Color color) {
        g.setColor(color);g.fillRoundRect(x,y,w,h,r,r);
    }
    private static void text(Graphics2D g,String s,int x,int y,Font font,Color color) {
        g.setColor(color);g.setFont(font);g.drawString(s,x,y);
    }
    private static void centered(Graphics2D g,String s,int x,int y,Font font,Color color) {
        text(g,s,x-g.getFontMetrics(font).stringWidth(s)/2,y,font,color);
    }
    private static void end(Graphics2D g,String s,int x,int y,Font font,Color color) {
        text(g,s,x-g.getFontMetrics(font).stringWidth(s),y,font,color);
    }
    private static void line(Graphics2D g,int a,int b,int x,int y,Color color,float width) {
        g.setColor(color);g.setStroke(new BasicStroke(width));g.drawLine(a,b,x,y);
    }
    private static void ring(Graphics2D g,int x,int y,int r,Color color,float width) {
        g.setColor(color);g.setStroke(new BasicStroke(width));g.drawOval(x-r,y-r,2*r,2*r);
    }
    private static void disc(Graphics2D g,int x,int y,int r,Color color) {
        g.setColor(color);g.fillOval(x-r,y-r,2*r,2*r);
    }
    private static int rx(double a,int r) {return CX+(int)round(cos(a)*r);}
    private static int ry(double a,int r) {return CY+(int)round(sin(a)*r);}
    private static String two(int id) {return id<10 ? "0"+id : Integer.toString(id);}

    private void background(Scope s) {
        Graphics2D g=graphics(base);
        g.setColor(BG);g.fillRect(0,0,Panel.W,Panel.H);
        box(g,SIDE,0,Panel.W-SIDE,Panel.H,0,PANE);
        line(g,SIDE,0,SIDE,512,EDGE,1);
        // North-up terrain. Data is restricted to chunks the server already has loaded.
        g.setClip(CIRCLE);
        int n=GroundMap.N;
        for(int v=0;v<n;v++) for(int u=0;u<n;u++) {
            g.setColor(HEIGHT[s.map()[v*n+u]]);
            g.fillRect(CX-R+u*2*R/n,CY-R+v*2*R/n,5,5);
        }
        g.setClip(null);
        ring(g,32,28,12,GREEN,2);
        ring(g,32,28,6,GREEN,1.4f);
        line(g,32,28,43,17,MINT,2);
        disc(g,32,28,2,MINT);
        text(g,"РАДАР",55,35,TITLE,INK);
        text(g,"ПВО",149,34,NUM,GREEN);
        end(g,"X "+s.homeX()+"    Z "+s.homeZ(),439,33,NUM,GRAY);

        for (int i=0;i<24;i++) {
            double a=PI*i/12;
            line(g,CX,CY,rx(a,R),ry(a,R),i%6==0 ? c(0x327a78) : c(0x1e4b4a),1);
        }
        for (int i=1;i<=4;i++) ring(g,CX,CY,R*i/4,i==4?GREEN:c(0x3a8e8c),i==4?1.8f:1.15f);
        for (int i=0;i<120;i++) {
            double a=PI*i/60;
            int k=i%15==0?12:i%5==0?8:4;
            line(g,rx(a,R+4),ry(a,R+4),rx(a,R+4+k),ry(a,R+4+k),i%5==0?GREEN:c(0x307370),1);
        }
        for(int i=1;i<=3;i++) {
            int y=CY-R*i/4;
            String value=String.valueOf(s.radius()*i/4);
            box(g,CX+5,y-8,6+value.length()*9,16,5,PANE);
            text(g,value,CX+8,y+5,SMALL,GRAY);
        }
        centered(g,"С",CX,CY-200,NAME,MINT);
        centered(g,"Ю",CX,CY+211,NAME,GRAY);
        centered(g,"З",CX-208,CY+6,NAME,GRAY);
        centered(g,"В",CX+208,CY+6,NAME,GRAY);
        int[] angles={45,135,225,315};
        for(int angle:angles) {
            double a=toRadians(angle-90);
            centered(g,angle+"°",rx(a,212),ry(a,212)+4,SMALL,FAINT);
        }
        g.dispose();
    }

    private void sweep(Graphics2D g,Scope s) {
        // A short phosphor fan, with a bright line at the leading edge.
        double theta=2*PI*(s.time()%120)/120-PI/2;
        g.setClip(CIRCLE);
        Polygon fan=new Polygon();
        fan.addPoint(CX,CY);
        for(int i=0;i<=37;i++) {
            double a=theta-toRadians(i);
            fan.addPoint(rx(a,R+2),ry(a,R+2));
        }
        float x=(float)sin(theta), y=(float)-cos(theta);
        g.setPaint(new GradientPaint(CX,CY,new Color(20,180,133,145),
            CX+x*104,CY+y*104,new Color(5,120,99,0)));
        g.fill(fan);
        line(g,CX,CY,rx(theta,R),ry(theta,R),MINT,2);
        g.setClip(null);
        disc(g,rx(theta,R),ry(theta,R),3,MINT);
        disc(g,CX,CY,7,BG); ring(g,CX,CY,7,MINT,1.6f);disc(g,CX,CY,3,INK);
    }

    private static Color signal(Contact b) { return b.locked()?AMBER:b.rocket()?ALERT:c(0xd87f33); }

    private static void symbol(Graphics2D g,int x,int y,Contact b,boolean selected) {
        Color color=signal(b);
        disc(g,x,y,10,BG);
        if (b.rocket()) {
            g.setColor(color);
            g.fillPolygon(new int[]{x-8,x,x+8,x},new int[]{y,y-9,y,y+9},4);
            disc(g,x,y,2,INK);
        } else {
            g.setColor(color);
            g.fillPolygon(new int[]{x-9,x,x+9,x},new int[]{y+7,y-9,y+7,y+3},4);
        }
        if (b.locked()||selected) {
            for(int i:new int[]{-1,1}) for(int j:new int[]{-1,1}) {
                Color col=selected?INK:AMBER;
                line(g,x+13*i,y+13*j,x+7*i,y+13*j,col,2);
                line(g,x+13*i,y+13*j,x+13*i,y+7*j,col,2);
            }
        }
    }

    private void echoes(Graphics2D g,Scope s) {
        List<Rectangle> labels=new ArrayList<>();
        g.setClip(CIRCLE);
        for(Contact b:s.contacts()) if(s.visible(b)) {
            int x=s.x(b.dx()),y=s.y(b.dz()),n=0;
            for (Dot previous:b.trail()) {
                int a=s.x(previous.x()),v=s.y(previous.z());
                Color trail=b.locked()?AMBER:b.rocket()?CORAL:c(0xd87f33);
                line(g,x,y,a,v,new Color(trail.getRed(),trail.getGreen(),trail.getBlue(),max(45,180-n*18)),2);
                if(n%2==0)disc(g,a,v,1,trail);
                x=a;y=v;n++;
            }
        }
        g.setClip(null);
        for(Contact b:s.contacts()) if(s.visible(b)) {
            int x=s.x(b.dx()),y=s.y(b.dz());
            boolean selected=s.hover()==b.id();
            symbol(g,x,y,b,selected);
            int w=two(b.id()).length()*9+8;
            int lx=(x>CX+R-35)?x-w-10:x+11,ly=y<CY-R+20?y+4:y-22;
            Rectangle area=new Rectangle(lx,ly,w,18);
            if(!selected && labels.stream().anyMatch(a->a.intersects(area))) continue;
            labels.add(area);
            box(g,lx,ly,w,18,5,selected?MINT:BG);
            centered(g,two(b.id()),lx+w/2,ly+14,NUM,selected?BG:INK);
        }
    }

    private static void controls(Graphics2D g, Scope s) {
        boolean near=s.radius()<=16, far=s.radius()>=s.maxRadius();
        box(g,18,463,56,36,9,s.hoverButton()==OUT?DARK:BOX);
        box(g,392,463,56,36,9,s.hoverButton()==IN?DARK:BOX);
        line(g,37,481,55,481,far?FAINT:INK,2);
        line(g,411,481,429,481,near?FAINT:INK,2);
        line(g,420,472,420,490,near?FAINT:INK,2);
        centered(g,"Радиус  "+s.radius()+" бл.",CX,489,NAME,s.hoverButton()==RESET?MINT:INK);
        text(g,"Цели",484,43,TITLE,INK);
        box(g,555,20,45,29,12,DARK);
        centered(g,two(s.contacts().size()),578,40,NAME,MINT);
        box(g,711,15,40,38,10,s.hoverButton()==CLOSE?c(0x842c2c):BOX);
        line(g,724,27,738,41,INK,2);
        line(g,738,27,724,41,INK,2);
        line(g,482,64,747,64,EDGE,1);
        if(s.contacts().isEmpty()) {
            ring(g,613,188,28,DARK,1.5f);
            ring(g,613,188,17,GREEN,1.5f);
            line(g,613,188,635,166,GREEN,2);disc(g,613,188,3,MINT);
            centered(g,"Целей нет",613,251,TITLE,INK);
            centered(g,"Идёт сканирование",613,276,BODY,GRAY);
        }
        for (int row=0;row<ROWS;row++) {
            int index=s.page()*ROWS+row;
            if(index>=s.contacts().size())break;
            Contact b=s.contacts().get(index);
            int y=TOP+row*STEP;
            boolean selected=b.id()==s.hover();
            box(g,477,y,274,54,10,selected?DARK:c(0x191919));
            if(selected)box(g,477,y+7,3,40,2,MINT);
            symbol(g,498,y+25,b,false);
            text(g,two(b.id()),516,y+31,NUM,b.locked()?AMBER:GRAY);
            String name=b.name().replace("Баллистическая ракета","Баллистическая").replace("Шахед • учебный","Учебный дрон");
            text(g,name,548,y+22,NAME,INK);
            String sub=b.locked()?"Перехватчик в пути":b.range()+" бл.   "+Grid.direction(b.dx(),b.dz())+"    Y "+b.y();
            text(g,sub,548,y+43,BODY,b.locked()?AMBER:selected?MINT:GRAY);
        }
        if (s.pages()>1) {
            centered(g,(s.page()+1)+" / "+s.pages(),614,401,NUM,INK);
            centered(g,"←",516,403,TITLE,s.page()>0?MINT:FAINT);
            centered(g,"→",712,403,TITLE,s.page()+1<s.pages()?MINT:FAINT);
        } else centered(g,"ЛКМ по цели   •   Shift для выхода",614,400,BODY,GRAY);
        line(g,482,414,747,414,EDGE,1);
        int ready=0;
        for(int wait:s.ammo()) if(wait<=0) ready++;
        text(g,"Перехватчики",482,444,NAME,INK);
        end(g,s.pause()>0?"Пауза "+s.pause()+" с":ready+" / 4",746,444,NAME,s.pause()>0?AMBER:MINT);
        for(int i=0;i<4;i++) {
            int x=482+i*68,wait=s.ammo()[i];
            box(g,x,457,60,37,9,wait>0?BOX:DARK);
            if(wait>0) centered(g,wait+" с",x+30,481,NUM,GRAY);
            else {
                g.setColor(MINT);
                g.fillPolygon(new int[]{x+30,x+37,x+30,x+23},new int[]{466,480,477,480},4);
                line(g,x+26,484,x+34,484,MINT,2);
            }
        }
    }

    List<ScreenPixels.Patch> paint(Scope s) {
        if(lastMap!=s.map() || lastRadius!=s.radius()) {
            background(s);lastMap=s.map();lastRadius=s.radius();
        }
        var g=graphics(surface);
        g.drawImage(base,0,0,null);
        sweep(g,s); echoes(g,s); controls(g,s);
        g.dispose();
        return diff.diff(surface);
    }

    BufferedImage preview() { return diff.preview(); }
}
