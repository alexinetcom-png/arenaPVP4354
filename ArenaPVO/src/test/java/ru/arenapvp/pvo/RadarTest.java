package ru.arenapvp.pvo;

import java.util.UUID;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RadarTest {
    @Test void mapUsesTheWholeCircleAndKeepsNorthAtTheTop() {
        assertEquals(22,Grid.slot(0,0,512));
        assertEquals(4,Grid.slot(0,-512,512));
        assertEquals(40,Grid.slot(0,512,512));
        assertEquals(20,Grid.slot(-512,0,512));
        assertEquals(24,Grid.slot(512,0,512));
        assertEquals(-1,Grid.slot(512,.01,512));
        assertEquals(-1,Grid.slot(400,400,512));
        assertEquals("СВ",Grid.direction(7,-7));
        assertEquals("ЮЗ",Grid.direction(-7,7));
        assertEquals("Ю",Grid.direction(0,6));
        assertEquals("Центр",Grid.direction(0,0));
    }

    @Test void zoomKeepsContactsOffTheControls() {
        for(int level=0;level<=6;level++) {
            int r=Grid.zoom(512,level);
            for (int x=-r;x<=r;x+=7) for (int z=-r;z<=r;z+=7) {
                int slot=Grid.slot(x,z,r);
                if (x*x+z*z>r*r) assertEquals(-1,slot);
                else assertTrue(slot>=0 && slot<45 && slot%9>=2 && slot%9<=6);
            }
        }
        assertEquals(16,Grid.zoom(512,6));
    }

    @Test void fourIndependentReloadsAndNoDoubleLaunch() {
        Magazine m=new Magazine();
        Settings s=Settings.read(new YamlConfiguration());
        assertEquals(512,s.radius());
        assertEquals(4,m.count(0));
        for(int i=0;i<4;i++) {
            long t=i*40L;
            assertEquals(i,m.choose(t,j->true));
            m.spend(i,t,s);
            assertEquals(-1,m.choose(t,j->true));
            assertEquals(-1,m.choose(t+39,j->true));
        }
        assertEquals(-1,m.choose(100,j->true));
        assertEquals(0,m.count(299));
        assertEquals(1,m.count(300));
        assertEquals(0,m.choose(300,j->true));
        assertEquals(2,m.count(340));
        assertTrue(m.idle(420));
    }

    @Test void oldSettingsApplyNewBalanceAndClassicModeRestoresTheOriginalRate() {
        var config=new YamlConfiguration();
        config.set("launch-delay-ticks",25);
        config.set("speed",4.5);
        var duel=Settings.read(config);
        assertTrue(duel.duelBalance());
        assertEquals(4.05,duel.interceptorSpeed(),1e-8);
        assertEquals(40,duel.launchDelay());
        config.set("duel-balance",false);
        var classic=Settings.read(config);
        assertEquals(4.5,classic.interceptorSpeed());
        assertEquals(25,classic.launchDelay());
        // Four contacts during the first four seconds at 20 TPS.
        assertEquals(2,launchesInFourSeconds(duel));
        assertEquals(4,launchesInFourSeconds(classic));
    }

    private int launchesInFourSeconds(Settings s) {
        Magazine m=new Magazine();
        for (int tick=0;tick<80;tick++) {
            int tube=m.choose(tick,i->true);
            if (tube>=0) m.spend(tube,tick,s);
        }
        return 4-m.count(80);
    }

    @Test void blockedTubesAreSkippedWithoutSpendingACharge() {
        Magazine m=new Magazine();
        assertEquals(-1,m.choose(10,i->false));
        assertEquals(3,m.choose(10,i->i==3));
        assertEquals(4,m.count(10));
    }

    @Test void settingsRejectUnreasonableValues() {
        var config=new YamlConfiguration();
        config.set("max-active",-1);
        config.set("speed",Double.NaN);
        config.set("refresh-ticks",0);
        config.set("radius-chunks",100000);
        config.set("reload-seconds",-5);
        var s=Settings.read(config);
        assertEquals(1,s.maxActive());
        assertEquals(4.5,s.speed());
        assertEquals(2,s.interval());
        assertEquals(1024,s.radius());
        assertEquals(20,s.recharge());
    }

    @Test void stationAtNegativeChunkEdgeDoesNotLoadNeighbors() {
        World w=mock(World.class);
        UUID id=UUID.randomUUID();
        when(w.getUID()).thenReturn(id);
        when(w.getMinHeight()).thenReturn(-64);
        when(w.getMaxHeight()).thenReturn(320);
        when(w.isChunkLoaded(-1,-1)).thenReturn(true);
        Station s=new Station(id,-1,65,-1);
        assertNotNull(s.problem(w));
        assertNull(s.launchPoint(w,3));
        verify(w,never()).getBlockAt(anyInt(),anyInt(),anyInt());
        verify(w,never()).getChunkAt(anyInt(),anyInt());
    }
}
