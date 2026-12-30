package ru.arenapvp.pvo;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static ru.arenapvp.pvo.Interceptor.Result.*;

class InterceptorTest {
    private final UUID worldId = UUID.randomUUID();
    private final World world = mock(World.class);
    private final Flights.Track target = mock(Flights.Track.class);
    private final Block space = mock(Block.class);
    private final Station station = new Station(worldId,0,66,0);
    private final Settings options = testOptions(true);

    private static Settings testOptions(boolean duel) {
        var config=new YamlConfiguration();
        config.set("sounds",false); // Unit tests have no server sound registry.
        config.set("duel-balance",duel);
        return Settings.read(config);
    }

    private final List<BlockDisplay> displays = new ArrayList<>();
    private MockedStatic<Bukkit> bukkit;
    private Interceptor shot;
    private Location at;

    @BeforeEach void setup() {
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
        when(world.getUID()).thenReturn(worldId);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.isChunkLoaded(anyInt(),anyInt())).thenReturn(true);
        when(space.isPassable()).thenReturn(true);
        when(world.getBlockAt(any(Location.class))).thenReturn(space);
        when(world.spawn(any(),eq(BlockDisplay.class),org.mockito.ArgumentMatchers.<Consumer<BlockDisplay>>any()))
            .thenAnswer(inv -> {
                BlockDisplay d=mock(BlockDisplay.class);
                when(d.isValid()).thenReturn(true);
                when(d.teleport(any(Location.class))).thenReturn(true);
                displays.add(d);
                return d;
            });
        at=new Location(world,75,79,10);
        when(target.position()).thenReturn(at);
        when(target.intercept()).thenReturn(true);
        shot = new Interceptor(UUID.randomUUID(),target,station,options,new Location(world,1.5,69.9,1.5,0,-90));
    }

    @AfterEach void teardown() { bukkit.close(); }

    @Test void followsMovingFlightAndCleansUpEveryDisplay() {
        shot.launch();
        for (int tick=0;tick<100;tick++) {
            at.add(.65,.2,1.2);
            var result=shot.tick();
            if (result==FLYING) continue;
            assertEquals(SUCCESS,result);
            verify(target).intercept();
            shot.remove();
            assertEquals(6,displays.size());
            displays.forEach(d -> verify(d).remove());
            return;
        }
        fail("No interception");
    }

    @Test void droneCanBreakAwayButStraightApproachIsStillIntercepted() {
        checkPaths(false,1.13,14,5.5);
    }

    @Test void rocketCanBreakAwayButStraightApproachIsStillIntercepted() {
        checkPaths(true,2.425,26,8);
    }

    private void checkPaths(boolean rocket, double speed, int turnTick, double degrees) {
        when(target.rocket()).thenReturn(rocket);
        assertEquals(MISSED,runFlight(options,speed,turnTick,degrees));
        verify(target,never()).intercept();
        assertEquals(SUCCESS,runFlight(options,speed,turnTick,0));
        assertEquals(SUCCESS,runFlight(testOptions(false),speed,turnTick,degrees));
        verify(target,times(2)).intercept();
    }

    private Interceptor.Result runFlight(Settings settings, double speed, int turnTick, double degrees) {
        at=new Location(world,201.5,72.45,1.5);
        when(target.position()).thenReturn(at);
        var interceptor=new Interceptor(UUID.randomUUID(),target,station,settings,
            new Location(world,1.5,69.9,1.5,0,-90));
        for (int t=1;t<=settings.life();t++) {
            double angle=Math.toRadians(180-degrees*Math.clamp(t-turnTick,0,12));
            at.add(speed*Math.cos(angle),0,speed*Math.sin(angle));
            var result=interceptor.tick();
            if (result!=FLYING) {
                interceptor.remove();
                return result;
            }
        }
        return FLYING;
    }

    @Test void crossingUnloadedGapDoesNotReadBlocksOrCreateEntities() {
        when(world.isChunkLoaded(anyInt(),anyInt())).thenReturn(false);
        for (int tick=0;tick<8;tick++) assertEquals(FLYING,shot.tick());
        verify(world,never()).getBlockAt(any(Location.class));
        verify(world,never()).getChunkAt(anyInt(),anyInt());
        assertTrue(displays.isEmpty());
        when(world.isChunkLoaded(anyInt(),anyInt())).thenReturn(true);
        assertEquals(FLYING,shot.tick());
        assertEquals(6,displays.size());
    }

    @Test void wallsStopTheInterceptor() {
        Block wall=mock(Block.class);
        when(world.getBlockAt(any(Location.class))).thenAnswer(i -> i.getArgument(0,Location.class).getBlockX()==8 ? wall : space);
        var result=FLYING;
        for (int i=0;i<20 && result==FLYING;i++) result=shot.tick();
        assertEquals(WALL,result);
        verify(target,never()).intercept();
    }

    @Test void rejectsTargetOutsideTheCircle() {
        at.setX(512.6);
        at.setZ(.5);
        assertEquals(LOST,shot.tick());
        verify(target,never()).intercept();
    }

    @Test void cannotSwitchToReplacementFlight() {
        assertEquals(FLYING,shot.tick());
        when(target.position()).thenReturn(null);
        assertEquals(LOST,shot.tick());
        verify(target,never()).intercept();
    }
}
