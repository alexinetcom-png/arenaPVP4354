package ru.arenapvp.pvo;

import java.util.List;
import static java.lang.Math.*;

/** The only information used by the painter. No worlds, players or Bukkit calls. */
record Scope(long time, int radius, int maxRadius, int homeX, int homeZ, int page,
             List<Contact> contacts, int[] ammo, int pause, byte[] map, int hover, int hoverButton) {
    static final int CX=233,CY=253,R=180,SIDE=461,ROWS=5,TOP=76,STEP=60;
    static final int CLOSE=-1, IN=-2, OUT=-3, PREV=-4, NEXT=-5, RESET=-6;
    record Dot(double x, double z) {}
    record Contact(int id,String name,boolean rocket,boolean locked,double dx,double dz,int y,List<Dot> trail) {
        int range() { return (int)round(hypot(dx,dz)); }
    }
    int x(double dx) { return CX+(int)round(dx*R/radius); }
    int y(double dz) { return CY+(int)round(dz*R/radius); }
    int pages() { return max(1,(contacts.size()+ROWS-1)/ROWS); }
    boolean visible(Contact c) { return c.dx*c.dx+c.dz*c.dz <= (double)radius*radius; }

    int hit(Panel.Pixel p) {
        if (p==null) return 0;
        int px=p.x(),py=p.y();
        if (px>=711 && py<66) return CLOSE;
        if (py>=458 && px<SIDE) {
            if (px<76) return OUT;
            if (px>391) return IN;
            return RESET;
        }
        if (px>=477 && px<=750) {
            if(py>=TOP && py<TOP+STEP*ROWS) {
                int n=page*ROWS+(py-TOP)/STEP;
                return n<contacts.size()?contacts.get(n).id:0;
            }
            if (py>=TOP+STEP*ROWS && py<414 && pages()>1) {
                if(px<570) return PREV;
                if(px>652) return NEXT;
            }
        }
        int closest=0; double dist=17*17;
        for(var c:contacts) if(visible(c)) {
            int a=x(c.dx)-px,b=y(c.dz)-py;
            if (a*a+b*b<dist) { dist=a*a+b*b; closest=c.id; }
        }
        return closest;
    }

    Scope pointing(Panel.Pixel p) {
        int pick=hit(p);
        return new Scope(time,radius,maxRadius,homeX,homeZ,page,contacts,ammo,pause,map,
            max(pick,0),min(pick,0));
    }
}
