package ru.arenapvp.shahed;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FlightTest {
    private final World world = mock(World.class);
    private final CameraLink camera = mock(CameraLink.class);
    private final BlastLimiter blasts = mock(BlastLimiter.class);
    private final List<BlockDisplay> displays = new ArrayList<>();
    private Settings settings;

    @BeforeEach void setup() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("flight.engine-sound", false);  // Unit tests have no server sound registry.
        settings = Settings.read(config);
        WorldBorder border = mock(WorldBorder.class);
        when(world.getWorldBorder()).thenReturn(border);
        when(border.isInside(any())).thenReturn(true);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(world.spawn(any(), eq(BlockDisplay.class), org.mockito.ArgumentMatchers.<Consumer<BlockDisplay>>any())).thenAnswer(inv -> {
            BlockDisplay d = mock(BlockDisplay.class);
            when(d.getEntityId()).thenReturn(displays.size());
            when(d.isValid()).thenReturn(true);
            when(d.isTrackedBy(any())).thenReturn(true);
            when(d.addPassenger(any())).thenReturn(true);
            when(d.teleport(any(Location.class))).thenReturn(true);
            displays.add(d);
            return d;
        });
    }

    private Player player() {
        Player p = mock(Player.class);
        Input input = mock(Input.class);
        when(p.getCurrentInput()).thenReturn(input);
        when(p.getWorld()).thenReturn(world);
        when(p.isOnline()).thenReturn(true);
        when(p.hasPermission("arenashahed.use")).thenReturn(true);
        when(p.isChunkSent(anyLong())).thenReturn(true);
        when(p.getEyeLocation()).thenReturn(new Location(world, 0, 70, 0));
        when(p.getLocation()).thenAnswer(inv -> new Location(world, 0, 68.38, 0));
        return p;
    }

    private Flight start(Player p) {
        Flight f = new Flight(p, settings, camera, blasts, new DroneModel());
        assertTrue(f.launch(FlightPath.launchPoint(p)));
        when(p.getVehicle()).thenReturn(displays.getLast());
        for (int tick = 0; tick < 14; tick++) assertNull(f.tick());
        verify(camera).view(p, displays.get(displays.size() - 11));
        return f;
    }

    @Test void fourPilotsKeepFullCameraRateAndHalveVisualMoves() {
        List<Flight> flights = new ArrayList<>();
        for (int i = 0; i < 4; i++) flights.add(start(player()));
        assertEquals(44, displays.size());
        for (int i = 0; i < 100; i++) {
            for (Flight f : flights) assertNull(f.tick());
        }
        for (int i = 0; i < displays.size(); i += 11) {
            verify(displays.get(i), times(100)).teleport(any(Location.class));
            for (int j = 1; j <= 9; j++)
                verify(displays.get(i + j), times(50)).teleport(any(Location.class));
            verify(displays.get(i + 10), never()).teleport(any(Location.class));
        }
        for (Flight f : flights) {
            f.close();
            f.close();
            verify(camera).view(f.pilot(), f.pilot());
        }
        for (BlockDisplay display : displays) verify(display, times(1)).remove();
        verifyNoInteractions(blasts);
    }

    @Test void shiftStopsBeforeImpact() {
        Player p = player();
        try (Flight f = start(p)) {
            when(p.getCurrentInput().isSneak()).thenReturn(true);
            assertNotNull(f.tick());
        }
        verifyNoInteractions(blasts);
        verify(camera).view(p, p);
    }

    @Test void unloadedChunkDoesNotTriggerRayOrExplosion() {
        Player p = player();
        try (Flight f = start(p)) {
            when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(false);
            clearInvocations(world);
            assertNotNull(f.tick());
            verify(world, never()).rayTrace(any(Location.class), any(), anyDouble(), any(), anyBoolean(), anyDouble(), any());
        }
        verifyNoInteractions(blasts);
    }

    @Test void hitWithBoostDetonatesOnceAndRestoresCamera() {
        Player p = player();
        try (Flight f = start(p)) {
            when(p.getCurrentInput().isJump()).thenReturn(true);
            // Vector lengths need not have the same last bit on every JVM.
            when(world.rayTrace(any(Location.class), any(), doubleThat(v -> Math.abs(v - .9) < 1e-8),
                    eq(FluidCollisionMode.ALWAYS), eq(true), anyDouble(), any()))
                .thenReturn(new RayTraceResult(new Vector(0, 70, 3.6)));
            when(blasts.detonate(any(), any())).thenReturn(true);
            for (int tick = 0; tick < 6; tick++) assertNull(f.tick());
            assertNotNull(f.tick());
            verify(blasts, times(1)).detonate(eq(displays.getFirst()),
                argThat(hit -> Math.abs(hit.getZ() - 3.575) < 1e-6));
        }
        for (BlockDisplay display : displays) verify(display).remove();
        verify(camera).view(p, p);
    }

    @Test void mouseUsesShortestTurnAndPreservesStepLength() {
        Location from = new Location(world, 0, 65, 0, 179, 0);
        Location look = new Location(world, 0, 65, 0, -176, -52);
        Location next = FlightPath.steer(from, look, 9, .55);
        assertEquals(-176, next.getYaw(), .001);
        assertEquals(-9, next.getPitch(), .001);
        assertEquals(.55, from.distance(next), .00001);
        assertTrue(next.getY() > from.getY());
        assertEquals(179, from.getYaw());
    }

    @Test void refusesLaunchThroughWall() {
        Player p = player();
        when(world.rayTrace(any(Location.class), any(), anyDouble(), any(), anyBoolean(), anyDouble(), any()))
            .thenReturn(new RayTraceResult(new Vector(0, 70, 2)));
        assertNull(FlightPath.launchPoint(p));
        assertTrue(displays.isEmpty());
        verifyNoInteractions(blasts);
    }

    @Test void wingCanHitEvenWhenNoseIsClear() {
        Player p = player();
        try (Flight f = start(p)) {
            when(world.rayTrace(any(Location.class), any(), anyDouble(), any(), anyBoolean(), anyDouble(), any()))
                .thenReturn(null, new RayTraceResult(new Vector(-1.3, 70, 1.8)));
            assertNull(f.tick());
            verify(blasts).detonate(eq(displays.getFirst()), argThat(hit -> hit.getX() == -1.3));
        }
    }

    @Test void losingCameraTrackingStopsWithoutBlast() {
        Player p = player();
        try (Flight f = start(p)) {
            when(displays.getFirst().isTrackedBy(p)).thenReturn(false);
            assertNotNull(f.tick());
        }
        verify(camera).view(p, p);
        verifyNoInteractions(blasts);
    }

    @Test void dismountCannotLeaveActiveDrone() {
        Player p = player();
        try (Flight f = start(p)) {
            when(p.getVehicle()).thenReturn(null);
            assertNotNull(f.tick());
        }
        verify(camera).view(p, p);
        verifyNoInteractions(blasts);
        for (BlockDisplay display : displays) verify(display).remove();
    }
}
