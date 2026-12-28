package ru.arenapvp.pvo;

import java.util.UUID;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AssemblerTest {
    @Test void firstLayerStaysAboveTheGrass() {
        assertEquals(64,Assembler.centerY(62,false,false));
        assertEquals(64,Assembler.centerY(63,true,false));
        assertEquals(64,Assembler.centerY(64,true,true));
    }

    @Test void plannedBlocksMatchTheOriginalStationAndLeaveItsNeighborsAlone() {
        var s=new Station(UUID.randomUUID(),752,64,-85);
        var parts=Assembler.shape(s);
        assertEquals(19,parts.size());
        assertEquals(19,parts.stream().map(Assembler.Part::coords).distinct().count());
        for(var part:parts) {
            assertTrue(Math.abs(part.x()-s.x())<=1 && Math.abs(part.z()-s.z())<=1);
            assertTrue(part.y()>=63 && part.y()<=65);
        }
        assertEquals(9,parts.stream().filter(p->p.y()==63 && p.type()==Material.IRON_BLOCK).count());
        assertTrue(parts.contains(new Assembler.Part(752,64,-85,Material.LODESTONE)));
        assertTrue(parts.contains(new Assembler.Part(752,65,-85,Material.LIGHTNING_ROD)));
        for(int i=0;i<4;i++) {
            int a=s.x()+Station.dx(i), b=s.z()+Station.dz(i);
            assertTrue(parts.contains(new Assembler.Part(a,64,b,Material.BLACK_CONCRETE)));
            assertTrue(parts.contains(new Assembler.Part(a,65,b,Material.END_ROD)));
        }
    }
}
