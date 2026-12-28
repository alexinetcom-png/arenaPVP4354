package ru.arenapvp.pvo;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.Vector;

/** Shared transform for the viewer's ray, the canvas and the 24 frame anchors.
 * The origin is at the centre of the screen and f points from viewer to screen. */
record Panel(double x, double y, double z, int fx, int fz) {
    static final int COLS=6, ROWS=4, TILES=COLS*ROWS, W=COLS*128, H=ROWS*128;
    static final double OFFSET=1.0/128; // vanilla invisible frame map face
    record Pixel(int x, int y) {}

    static Panel at(double eyeX, double eyeY, double eyeZ, int fx, int fz, int lift) {
        double depth=Math.floor(eyeX*fx+eyeZ*fz)+4-OFFSET;
        double side=Math.rint(-eyeX*fz+eyeZ*fx);
        return new Panel(depth*fx-side*fz,Math.round(eyeY)+lift,depth*fz+side*fx,fx,fz);
    }

    Vector frame(int index) {
        double right=index%COLS-COLS*.5+.5, up=ROWS*.5-index/COLS-.5;
        return new Vector(x-right*fz-fx*(.5-OFFSET),y+up,z+right*fx-fz*(.5-OFFSET));
    }
    int facing() { return fz==1 ? 2 : fz==-1 ? 3 : fx==1 ? 4 : 5; } // north/south/west/east
    Vector center() { return new Vector(x,y,z); }

    Pixel aim(Vector eye, Vector direction) {
        double d=direction.getX()*fx+direction.getZ()*fz;
        if (d<.1) return null;
        double line=((x-eye.getX())*fx+(z-eye.getZ())*fz)/d;
        if (line<=0 || line>10) return null;
        double dx=eye.getX()+line*direction.getX()-x;
        double dz=eye.getZ()+line*direction.getZ()-z;
        int u=(int)Math.floor(W/2.0+(-dx*fz+dz*fx)*128);
        int v=(int)Math.floor(H/2.0+(y-eye.getY()-line*direction.getY())*128);
        return u<0 || u>=W || v<0 || v>=H ? null : new Pixel(u,v);
    }

    static Panel choose(Location eye) {
        // Prefer a clear wall of air, at eye level, without the launcher in the way.
        var view = eye.getDirection();
        var w=eye.getWorld();
        Panel best=null;
        double bestScore=Double.NEGATIVE_INFINITY;
        for (int[] axis:new int[][]{{0,1},{1,0},{0,-1},{-1,0}}) {
            double alignment=view.getX()*axis[0]+view.getZ()*axis[1];
            for (int lift=0;lift<=2;lift++) {
                Panel p=at(eye.getX(),eye.getY(),eye.getZ(),axis[0],axis[1],lift);
                if (p.y-2<w.getMinHeight() || p.y+2>w.getMaxHeight()) continue;
                int obstacles=p.blockedRays(w,eye.toVector());
                if (obstacles<0) continue;
                double score=alignment-1.35*lift-3*obstacles;
                if (score>bestScore) { best=p; bestScore=score; }
                if (obstacles==0) break;
            }
        }
        return bestScore < -20 ? null : best;
    }

    private int blockedRays(World w, Vector from) {
        int count=0;
        for (int i=0;i<TILES;i++) {
            Vector pos=frame(i);
            Vector step=pos.clone().subtract(from).multiply(.2);
            for (int j=0;j<5;j++) {
                if (!w.isChunkLoaded(pos.getBlockX()>>4,pos.getBlockZ()>>4)) return -1;
                if (!w.getBlockAt(pos.getBlockX(),pos.getBlockY(),pos.getBlockZ()).isPassable()) {
                    count++;
                    break;
                }
                pos.subtract(step);
            }
        }
        return count;
    }
}
