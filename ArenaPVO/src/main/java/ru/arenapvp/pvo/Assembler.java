package ru.arenapvp.pvo;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.LightningRod;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockCanBuildEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.BoundingBox;

/** Single main-thread transaction. All edits are from air to one of the station blocks. */
final class Assembler {
    record Result(Station station, String error) {
        static Result reject(String error) { return new Result(null, error); }
    }
    record Part(int x, int y, int z, Material type) {
        String coords() { return Station.coords(x,y,z); }
    }
    private record Edit(Block block, BlockData data) {}

    static List<Part> shape(Station s) {
        List<Part> parts = new ArrayList<>(19);
        for (int a=-1; a<=1; a++) for (int b=-1; b<=1; b++)
            parts.add(new Part(s.x()+a, s.y()-1, s.z()+b, Material.IRON_BLOCK));
        parts.add(new Part(s.x(),s.y(),s.z(),Material.LODESTONE));
        for (int i=0; i<4; i++)
            parts.add(new Part(s.x()+Station.dx(i),s.y(),s.z()+Station.dz(i),Material.BLACK_CONCRETE));
        for (int i=0; i<4; i++)
            parts.add(new Part(s.x()+Station.dx(i),s.y()+1,s.z()+Station.dz(i),Material.END_ROD));
        parts.add(new Part(s.x(),s.y()+1,s.z(),Material.LIGHTNING_ROD));
        return parts;
    }

    // A lone lodestone sits at ground level. Preserve it as the centre of the base
    // and add the radar on top. Never dig through the original surface.
    static int centerY(int targetY, boolean lodestone, boolean baseBelow) {
        return targetY + (lodestone ? (baseBelow ? 0 : 1) : 2);
    }

    static Result build(Player p, Block target) {
        World w=target.getWorld();
        int x=target.getX(), y=target.getY(), z=target.getZ();
        boolean stone = target.getType()==Material.LODESTONE;
        if (!stone && !target.isSolid()) return Result.reject("Наведи прицел на твёрдую поверхность или магнетит.");
        boolean baseBelow=false;
        if (stone && y>w.getMinHeight()) {
            Material below=w.getBlockAt(x,y-1,z).getType();
            baseBelow=below==Material.IRON_BLOCK || below==Material.LODESTONE;
        }
        Station s=new Station(w.getUID(),x,centerY(y,stone,baseBelow),z);
        if (s.y()<=w.getMinHeight() || s.y()+6>=w.getMaxHeight() || !s.nearby(p.getLocation()))
            return Result.reject("Подойди ближе или выбери место ниже.");
        for (int i=0;i<4;i++) {
            if (!w.isChunkLoaded((x+Station.dx(i))>>4,(z+Station.dz(i))>>4))
                return Result.reject("Край площадки ещё не загружен.");
        }
        var changes = new ArrayList<Edit>(19);
        for (Part part : shape(s)) {
            Block block=w.getBlockAt(part.x,part.y,part.z);
            if (!w.getWorldBorder().isInside(block.getLocation().add(.5,.5,.5)))
                return Result.reject("Установка выходит за границу мира.");
            if (!block.getType().isAir()) {
                if (matches(block,part,s)) continue;
                return Result.reject("Место занято в точке " + part.coords() + ". Освободи площадку 3×3 или выбери другую.");
            }
            BlockData data=part.type.createBlockData();
            if (data instanceof Directional dir) dir.setFacing(BlockFace.UP);
            changes.add(new Edit(block,data));
        }
        if (changes.isEmpty()) return new Result(s,null);
        var bounds=new BoundingBox(x-1,s.y()-1,z-1,x+2,s.y()+2,z+2);
        for (var ent:w.getNearbyEntities(bounds)) {
            if (!(ent instanceof LivingEntity) || ent instanceof Player player && player.getGameMode()==GameMode.SPECTATOR) continue;
            for (Edit edit:changes) if (ent.getBoundingBox().overlaps(BoundingBox.of(edit.block))) {
                return Result.reject(ent.equals(p) ? "Отойди на два блока от центра и повтори."
                    : "На площадке кто-то стоит. Освободи квадрат 3×3.");
            }
        }
        boolean clear=false;
        for (int i=0;i<4;i++) if (s.launchPoint(w,i)!=null) { clear=true; break; }
        if (!clear) return Result.reject("Над площадкой мало места. Оставь над стержнями пять блоков воздуха.");
        return place(p,target,s,changes);
    }

    private static boolean matches(Block b, Part part, Station s) {
        if (part.y==s.y()-1 && part.x==s.x() && part.z==s.z() && b.getType()==Material.LODESTONE) return true;
        if (part.type==Material.LIGHTNING_ROD)
            return b.getBlockData() instanceof LightningRod r && r.getFacing()==BlockFace.UP;
        if (b.getType()!=part.type) return false;
        return part.type!=Material.END_ROD || ((Directional)b.getBlockData()).getFacing()==BlockFace.UP;
    }

    private static Result place(Player player, Block target, Station station, List<Edit> changes) {
        for (Edit edit:changes) {
            var can = new BlockCanBuildEvent(edit.block,player,edit.data,true,EquipmentSlot.HAND);
            can.callEvent();
            if (!can.isBuildable()) return Result.reject("Сервер запрещает строительство в этом месте.");
        }
        List<BlockState> before=new ArrayList<>(changes.size());
        boolean accepted=false;
        try {
            for (Edit edit:changes) {
                if (!edit.block.getType().isAir()) return Result.reject("Площадка изменилась. Попробуй ещё раз.");
                before.add(edit.block.getState());
                edit.block.setBlockData(edit.data,false);
            }
            var event=new BlockMultiPlaceEvent(before,target,player.getInventory().getItemInMainHand().clone(),
                player,true,EquipmentSlot.HAND);
            if (!event.callEvent() || !event.canBuild()) return Result.reject("Сервер отменил сборку на этой площадке.");
            String issue=station.problem(target.getWorld());
            if (issue!=null) return Result.reject("Сборка отменена. " + issue);
            accepted=true;
            return new Result(station,null);
        } finally {
            if (!accepted) {
                for (int i=before.size()-1;i>=0;i--)
                    if (changes.get(i).block.getType()==changes.get(i).data.getMaterial())
                        before.get(i).update(true,false);
            }
        }
    }
}
