package ru.arenapvp.shahed;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;

final class Flight implements AutoCloseable {
    static final String CONTROLS = "Мышь — курс   •   Пробел — ускорение   •   Shift — отмена";
    private static final String LOST = "Сигнал потерян. Дрон отключён без взрыва.";
    private final Player pilot;
    private final Location origin;
    private final Settings settings;
    private final CameraLink camera;
    private final BlastLimiter blasts;
    private final DroneModel model;
    private BlockDisplay seat;
    private FlightPath.Frame frame;
    private boolean connected;
    private boolean closed;
    private int waiting;
    private int ticks;
    private int afterImpact;
    private String impactMessage;

    Flight(Player pilot, Settings settings, CameraLink camera, BlastLimiter blasts, DroneModel model) {
        this.pilot = pilot;
        this.origin = pilot.getEyeLocation();
        this.settings = settings;
        this.camera = camera;
        this.blasts = blasts;
        this.model = model;
    }

    Player pilot() {
        return pilot;
    }

    boolean launch(Location start) {
        frame = new FlightPath.Frame(start);
        model.spawn(start, settings.modelInterval());
        // Vanilla sends look packets even with a remote camera while the player
        // is a passenger. A stationary, empty display keeps the body at launch.
        Location base = pilot.getLocation().add(0, pilot.getHeight() / 3, 0);
        seat = DroneModel.anchor(base);
        return seat.isValid() && seat.addPassenger(pilot);
    }

    // A non-null result ends this flight. Every exit goes through close().
    String tick() {
        if (closed || !pilot.isOnline() || pilot.isDead() || pilot.getWorld() != origin.getWorld()
            || pilot.getGameMode() == GameMode.SPECTATOR || !pilot.hasPermission("arenashahed.use")) {
            return "Полёт завершён.";
        }
        Input input = pilot.getCurrentInput();
        if (input.isSneak() || !seat.isValid() || !seat.equals(pilot.getVehicle())) {
            return "Управление отключено.";
        }
        if (!model.nose().isValid()) return LOST;
        if (!connected) {
            // Wait for the client to have both spawn packets before selecting its camera.
            if (++waiting > 30) return LOST;
            if (waiting < 2 || !model.nose().isTrackedBy(pilot) || !seat.isTrackedBy(pilot)) return null;
            camera.view(pilot, model.nose());
            connected = true;
            pilot.sendActionBar(Component.text(CONTROLS, NamedTextColor.GOLD));
            return null;
        }
        if (!model.nose().isTrackedBy(pilot)) return LOST;
        if (afterImpact > 0) return --afterImpact == 0 ? impactMessage : null;
        if (++ticks <= 12) return null;
        if (ticks > settings.duration() + 12) return "Время полёта истекло. Дрон отключён.";
        double speed = input.isJump() ? settings.boost() : settings.speed();
        Location next = FlightPath.steer(frame.nose(), pilot.getLocation(), settings.turn(), speed);
        double distance = origin.distance(next);
        FlightPath.Frame nextFrame = new FlightPath.Frame(next);
        if (distance > settings.range() || !nextFrame.inView(pilot) || !FlightPath.loadedAround(next, 4))
            return LOST;
        Location hit = FlightPath.collision(pilot, frame, nextFrame);
        if (hit != null) {
            // Reserve a loaded margin for vanilla explosion rays, without adding any chunk tickets.
            if (!FlightPath.loadedAround(hit, 9) || !model.impact(hit)) return LOST;
            boolean exploded = blasts.detonate(model.nose(), hit);
            impactMessage = exploded ? "Столкновение. Полёт завершён." : "Взрыв отменён сервером.";
            if (exploded) {
                hit.getWorld().spawnParticle(Particle.LARGE_SMOKE, hit, 26, .55, .4, .55, .08);
                pilot.sendActionBar(Component.text("СТОЛКНОВЕНИЕ", NamedTextColor.RED));
            }
            // Keep the camera for a few frames so the pilot sees the impact.
            afterImpact = 6;
            return null;
        }
        if (!model.move(next, ticks)) return LOST;
        frame = nextFrame;
        model.trail(next, ticks, input.isJump(), settings.sound());
        if (ticks % 4 == 0) {
            int seconds = (settings.duration() + 12 - ticks + 19) / 20;
            String hud = "◆  " + Math.round(distance) + " / " + Math.round(settings.range()) + " бл.   •   "
                + Math.round(speed * 20) + " бл/с   •   " + seconds + " с   •   Shift — отмена";
            boolean low = distance >= .85 * settings.range() || seconds <= 4;
            pilot.sendActionBar(Component.text(hud, low ? NamedTextColor.RED : NamedTextColor.AQUA));
        }
        return null;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        try {
            if (connected && pilot.isOnline()) {
                camera.view(pilot, pilot);
                pilot.sendActionBar(Component.empty());
            }
        } finally {
            try {
                if (seat != null) seat.remove();
            } finally {
                model.remove();
            }
        }
    }
}
