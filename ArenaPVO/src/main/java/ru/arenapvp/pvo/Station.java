package ru.arenapvp.pvo;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.LightningRod;

// The upper lodestone is the anchor, also when a seed lodestone remains in the base.
record Station(UUID world, int x, int y, int z) {
    static int dx(int tube) { return (tube & 1) == 0 ? -1 : 1; }
    static int dz(int tube) { return (tube & 2) == 0 ? -1 : 1; }

    static Station find(Block clicked) {
        var type = clicked.getType();
        World w = clicked.getWorld();
        int y = clicked.getY();
        int range = 0;
        if (type == Material.IRON_BLOCK) { y++; range = 1; }
        else if (type == Material.BLACK_CONCRETE) range = 1;
        else if (type == Material.END_ROD) { y--; range = 1; }
        else if (type == Material.LODESTONE) {
            if (y+1 < w.getMaxHeight() && w.getBlockAt(clicked.getX(),y+1,clicked.getZ()).getType()==Material.LODESTONE) y++;
        } else {
            if (!type.name().endsWith("LIGHTNING_ROD")) return null;
            y--;
        }
        if (y <= w.getMinHeight() || y + 1 >= w.getMaxHeight()) return null;
        for (int i = -range; i <= range; i++) for (int j = -range; j <= range; j++) {
            // Concrete and end rods belong to the corners only.
            if (range == 1 && type != Material.IRON_BLOCK && (i == 0 || j == 0)) continue;
            int x = clicked.getX() + i, z = clicked.getZ() + j;
            if (!w.isChunkLoaded(x >> 4, z >> 4) || w.getBlockAt(x, y, z).getType() != Material.LODESTONE)
                continue;
            Station s = new Station(w.getUID(), x, y, z);
            if (s.problem(w) == null) return s;
        }
        return null;
    }

    String problem(World w) {
        if (w == null || !world.equals(w.getUID()) || y <= w.getMinHeight() || y + 1 >= w.getMaxHeight())
            return "Проверь мир и высоту установки.";
        for (int i = 0; i < 4; i++)
            if (!w.isChunkLoaded((x + dx(i)) >> 4, (z + dz(i)) >> 4)) return "Часть установки не загружена.";
        if (w.getBlockAt(x,y,z).getType() != Material.LODESTONE) return "В центре нужен магнетит.";
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
            Material base = w.getBlockAt(x+a,y-1,z+b).getType();
            if (base != Material.IRON_BLOCK && !(a==0 && b==0 && base==Material.LODESTONE))
                return "Нужен железный блок в точке " + coords(x+a,y-1,z+b);
        }
        for (int i=0; i<4; i++) {
            int a = x+dx(i), b = z+dz(i);
            if (w.getBlockAt(a,y,b).getType() != Material.BLACK_CONCRETE)
                return "Нужен чёрный бетон в точке " + coords(a,y,b);
            var rod = w.getBlockAt(a,y+1,b);
            if (rod.getType() != Material.END_ROD || ((Directional)rod.getBlockData()).getFacing() != BlockFace.UP)
                return "Поставь стержень Энда сверху на бетон в точке " + coords(a,y,b);
        }
        if (!(w.getBlockAt(x,y+1,z).getBlockData() instanceof LightningRod r) || r.getFacing()!=BlockFace.UP)
            return "Поставь громоотвод сверху на магнетит.";
        return null;
    }

    static String coords(int x, int y, int z) { return x + " " + y + " " + z; }

    boolean nearby(Location p) {
        return world.equals(p.getWorld().getUID()) && distance2(p) + Math.pow(p.getY() - y - .5,2) <= 64;
    }

    double distance2(Location p) {
        double a = p.getX()-x-.5, b = p.getZ()-z-.5;
        return a*a + b*b;
    }

    boolean within(Location p, int radius) {
        return p != null && p.isWorldLoaded() && world.equals(p.getWorld().getUID())
            && distance2(p) <= (double)radius * radius;
    }

    Location launchPoint(World w, int tube) {
        int a=x+dx(tube), b=z+dz(tube);
        if (y+6 >= w.getMaxHeight() || !w.isChunkLoaded(a>>4,b>>4)) return null;
        for (int v=y+2; v<=y+6; v++) if (!w.getBlockAt(a,v,b).isPassable()) return null;
        return new Location(w,a+.5,y+3.9,b+.5,0,-90);
    }
}
