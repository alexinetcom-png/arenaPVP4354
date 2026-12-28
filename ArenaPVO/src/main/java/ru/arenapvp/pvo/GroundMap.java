package ru.arenapvp.pvo;

import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.World;

/** Low-contrast geography. Sample outward from the centre, in small batches on
 * the server thread. Unloaded columns are skipped, never requested from disk. */
final class GroundMap {
    static final int N=96;
    private static final int[] ORDER=java.util.stream.IntStream.range(0,N*N).boxed()
        .sorted(java.util.Comparator.comparingDouble(i->Math.hypot(i%N-47.5,i/N-47.5)))
        .mapToInt(Integer::intValue).toArray();
    private final byte[] land=new byte[N*N];
    private int index;
    private byte[] published=new byte[N*N];

    byte[] image() { return published; }
    boolean done() { return index>=ORDER.length; }

    void advance(World world,Station station,int radius) {
        if (done()) return;
        int previous=index,budget=72;
        while (index<ORDER.length && budget>0 && index<previous+256) {
            int cell=ORDER[index++];
            double dx=(cell%N+.5)*2/N-1,dz=(cell/N+.5)*2/N-1;
            if (dx*dx+dz*dz>1) {index=ORDER.length; break;}
            int x=station.x()+(int)Math.round(dx*radius),z=station.z()+(int)Math.round(dz*radius);
            if (!world.isChunkLoaded(x>>4,z>>4)) continue;
            int y=world.getHighestBlockYAt(x,z,HeightMap.WORLD_SURFACE);
            if (y<world.getMinHeight() || y>=world.getMaxHeight()) continue;
            Material m=world.getBlockAt(x,y,z).getType();
            land[cell]=(byte)(m==Material.WATER ? 1 : m.name().endsWith("_LEAVES") ? 2 :
                y>station.y()+14 ? 5 : y>station.y()+4 ? 4 : 3);
            budget--;
        }
        if (done() || previous/512!=index/512) published=land.clone();
    }
}
