package ru.arenapvp.pvo;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;

final class Interceptor {
    enum Result {
        FLYING(""), SUCCESS("Цель сбита"), LOST("Сигнал потерян"), MISSED("Промах"),
        WALL("Перехватчик встретил препятствие"), TIMEOUT("Время полёта истекло");
        final String text;
        Result(String text) { this.text = text; }
    }

    private record Part(Material material, Matrix4f matrix) {
        Part(Material m, float z, float w, float h, float len) {
            this(m, new Matrix4f().translation(0,0,z).scale(w,h,len).translate(-.5f,-.5f,-.5f));
        }
    }
    private static final List<Part> PARTS = List.of(
        new Part(Material.ORANGE_CONCRETE, -.18f,.18f,.18f,.36f),
        new Part(Material.QUARTZ_BLOCK, -.86f,.29f,.29f,1.04f),
        new Part(Material.CYAN_CONCRETE, -.52f,.30f,.30f,.14f),
        new Part(Material.POLISHED_DEEPSLATE, -1.53f,.31f,.31f,.30f),
        new Part(Material.LIGHT_GRAY_CONCRETE, -1.41f,.84f,.07f,.36f),
        new Part(Material.LIGHT_GRAY_CONCRETE, -1.41f,.07f,.84f,.36f));

    final UUID operator;
    final Flights.Track target;
    final Station station;
    private final Settings options;
    private final Location tip;
    private final double turnCos, turnSin;
    private Vector heading;
    private final List<BlockDisplay> parts = new ArrayList<>();
    private int age;

    Interceptor(UUID operator, Flights.Track target, Station station, Settings options, Location start) {
        this.operator = operator;
        this.target = target;
        this.station = station;
        this.options = options;
        this.tip = start;
        double turn = Math.toRadians(target.rocket() ? 10 : 5.5);
        this.turnCos = Math.cos(turn);
        this.turnSin = Math.sin(turn);
    }

    void launch() {
        draw();
        World w = tip.getWorld();
        w.spawnParticle(Particle.CLOUD, tip.clone().subtract(0,1.7,0), 16,.35,.13,.35,.04);
        if (options.sounds()) w.playSound(tip, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1.8f, .72f);
    }

    Result tick() {
        if (++age > options.life()) return Result.TIMEOUT;
        Location point = target.position();
        if (!station.within(point, options.radius()) || !tip.isWorldLoaded()) return Result.LOST;
        double distance = point.distance(tip);
        double reach = target.rocket() ? 2.4 : 1.45;
        if (distance <= reach) return hit(point);

        // A short vertical departure clears the other three rods before turning.
        Vector direction = age <= 3 ? new Vector(0,1,0) : point.toVector().subtract(tip.toVector()).normalize();
        if (age > 3 && options.duelBalance()) {
            // First aim is free after clearing the station. A flyby ends the shot.
            if (heading != null) {
                double dot = heading.dot(direction);
                if (dot < 0) return Result.MISSED;
                if (dot < turnCos) {
                    Vector sideways = direction.subtract(heading.clone().multiply(dot)).normalize();
                    direction = heading.multiply(turnCos).add(sideways.multiply(turnSin));
                }
            }
            heading = direction.clone();
        }
        double step = age <= 3 ? .85 : Math.min(distance, Math.min(options.interceptorSpeed(), 1.2 + (age-3)*.65));
        Vector move = direction.clone().multiply(step);
        tip.setDirection(direction);
        World w = tip.getWorld();
        int n = (int)Math.ceil(step * 3);
        move.multiply(1.0 / n);
        for (int i=0; i<n; i++) {
            tip.add(move);
            if (loaded(tip) && !w.getBlockAt(tip).isPassable()) {
                w.spawnParticle(Particle.SMOKE,tip,8,.2,.2,.2,.03);
                return Result.WALL;
            }
            if (tip.distanceSquared(point) <= reach*reach && (i == n-1 || age <= 3))
                return hit(point);
        }
        // Unloaded gaps do not receive entities, block reads, particles or chunk tickets.
        if (!loaded(tip)) { remove(); return Result.FLYING; }
        if (parts.isEmpty() || age % 2 == 0) draw();
        Location exhaust = tip.clone().subtract(direction.multiply(1.8));
        if (loaded(exhaust)) {
            w.spawnParticle(Particle.SMOKE,exhaust,3,.07,.07,.07,.012);
            w.spawnParticle(Particle.FLAME,exhaust,1,.04,.04,.04,.008);
        }
        return Result.FLYING;
    }

    private Result hit(Location at) {
        if (!target.intercept()) return Result.LOST;
        if (loaded(at)) {
            World w = at.getWorld();
            w.spawnParticle(Particle.EXPLOSION,at,2,.3,.3,.3,0);
            w.spawnParticle(Particle.FIREWORK,at,25,.4,.4,.4,.2);
            w.spawnParticle(Particle.LARGE_SMOKE,at,22,.55,.55,.55,.065);
            if (options.sounds()) w.playSound(at,Sound.ENTITY_GENERIC_EXPLODE,2.4f,1.2f);
        }
        return Result.SUCCESS;
    }

    static boolean loaded(Location at) {
        World w = at.getWorld();
        return at.getY() >= w.getMinHeight() && at.getY() < w.getMaxHeight()
            && w.isChunkLoaded(at.getBlockX() >> 4,at.getBlockZ() >> 4);
    }

    private void draw() {
        if (!loaded(tip)) return;
        if (!parts.isEmpty()) {
            for (var part : parts) {
                if (!part.isValid() || !part.teleport(tip)) { remove(); break; }
            }
            if (!parts.isEmpty()) return;
        }
        for (Part part : PARTS) {
            BlockDisplay item = tip.getWorld().spawn(tip, BlockDisplay.class, b -> {
                b.setPersistent(false);
                b.setGravity(false);
                b.setInvulnerable(true);
                b.setBlock(part.material.createBlockData());
                b.setTransformationMatrix(part.matrix);
                b.setTeleportDuration(2);
                b.setViewRange(1.25f);
            });
            parts.add(item);
            if (!item.isValid()) {
                remove();
                throw new IllegalStateException("Сервер отклонил BlockDisplay перехватчика");
            }
        }
    }

    void remove() {
        parts.forEach(Entity::remove);
        parts.clear();
    }
}
