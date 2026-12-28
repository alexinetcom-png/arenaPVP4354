package ru.arenapvp.shahed;

import org.bukkit.Chunk;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

final class FlightPath {
    private FlightPath() {}

    // Bukkit yaw crosses the -180/180 seam. Always take the short turn.
    static Location steer(Location nose, Location look, float turn, double distance) {
        float yawDelta = Location.normalizeYaw(look.getYaw() - nose.getYaw());
        float pitchDelta = look.getPitch() - nose.getPitch();
        Location next = nose.clone();
        next.setYaw(Location.normalizeYaw(nose.getYaw() + Math.clamp(yawDelta, -turn, turn)));
        next.setPitch(Math.clamp(nose.getPitch() + Math.clamp(pitchDelta, -turn, turn), -89f, 89f));
        return next.add(next.getDirection().multiply(distance));
    }

    // Cache the two wing probes. The end of this tick is the start of the next one.
    record Frame(Location nose, Location left, Location right) {
        Frame(Location nose) {
            this(nose, wing(nose, -1), wing(nose, 1));
        }

        boolean inView(Player pilot) {
            return visible(pilot, nose) && visible(pilot, left) && visible(pilot, right);
        }
    }

    private static Location wing(Location nose, int side) {
        double yaw = Math.toRadians(nose.getYaw());
        return nose.clone().subtract(nose.getDirection().multiply(1.75))
            .add(1.30 * side * Math.cos(yaw), 0, 1.30 * side * Math.sin(yaw));
    }

    static boolean loadedAround(Location at, int margin) {
        int x = at.getBlockX(), z = at.getBlockZ();
        World world = at.getWorld();
        for (int cx = (x - margin) >> 4; cx <= (x + margin) >> 4; cx++) {
            for (int cz = (z - margin) >> 4; cz <= (z + margin) >> 4; cz++) {
                if (!world.isChunkLoaded(cx, cz)) return false;
            }
        }
        return true;
    }

    private static boolean visible(Player pilot, Location p) {
        World world = p.getWorld();
        return p.getY() >= world.getMinHeight() && p.getY() < world.getMaxHeight()
            && world.getWorldBorder().isInside(p)
            && world.isChunkLoaded(p.getBlockX() >> 4, p.getBlockZ() >> 4)
            && pilot.isChunkSent(Chunk.getChunkKey(p));
    }

    static Location launchPoint(Player pilot) {
        Location eye = pilot.getEyeLocation();
        Location nose = eye.clone().add(eye.getDirection().multiply(3.2));
        if (!loadedAround(nose, 4) || !visible(pilot, nose) || trace(pilot, eye, nose) != null) return null;
        for (int side : new int[]{-1, 1}) {
            Location tip = wing(nose, side);
            if (!visible(pilot, tip) || trace(pilot, eye, tip) != null || trace(pilot, tip, nose) != null)
                return null;
        }
        return nose;
    }

    // Sweep each probe over the entire tick, including when boost skips over a thin wall.
    static Location collision(Player pilot, Frame from, Frame to) {
        Location hit = trace(pilot, from.nose, to.nose);
        if (hit == null) hit = trace(pilot, from.left, to.left);
        if (hit == null) hit = trace(pilot, from.right, to.right);
        return hit;
    }

    private static Location trace(Player pilot, Location from, Location to) {
        Vector segment = to.toVector().subtract(from.toVector());
        double length = segment.length();
        if (length < 1e-6) return null;
        Vector direction = segment.multiply(1 / length);
        RayTraceResult ray = from.getWorld().rayTrace(from, direction, length, FluidCollisionMode.ALWAYS,
            true, .14, entity -> target(pilot, entity));
        if (ray == null) return null;
        // Set the origin just outside the surface so the facing layer absorbs the blast.
        return ray.getHitPosition().subtract(direction.multiply(.025)).toLocation(from.getWorld(),
            to.getYaw(), to.getPitch());
    }

    private static boolean target(Player pilot, Entity entity) {
        return entity instanceof LivingEntity && !entity.equals(pilot) && !entity.isDead()
            && !(entity instanceof ArmorStand stand && stand.isMarker())
            && (!(entity instanceof Player p) || (p.getGameMode() != GameMode.SPECTATOR && pilot.canSee(p)));
    }
}
