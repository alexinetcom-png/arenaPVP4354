package io.github.arenapvp.boatgp;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;

final class BoatLabels {
    private final Map<UUID, TextDisplay> displays = new HashMap<>();

    private final BoatPaint paint;

    BoatLabels(BoatPaint paint) {
        this.paint = paint;
    }

    void update(Roster roster) {
        for (var player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            Roster.Member member = roster.members().get(id);
            if (member == null || member.boat() == null
                    || !(player.getVehicle() instanceof Boat boat)
                    || !boat.getType().getKey().equals(member.boat().getKey())) {
                remove(id);
                paint.remove(id);
                continue;
            }

            var passengers = boat.getPassengers();
            if (passengers.isEmpty() || !passengers.getFirst().equals(player)) {
                remove(id);
                paint.remove(id);
                continue;
            }

            Roster.Team team = roster.teams().get(member.team());
            paint.update(id, boat, team.livery());
            if (member.number() == null) {
                remove(id);
                continue;
            }

            Location position = boat.getLocation().add(0.0, 2.35, 0.0);
            position.setYaw(0);
            position.setPitch(0);
            Component text = Component.text("#" + member.number() + " " + player.getName(),
                    team.color());
            TextDisplay display = displays.get(id);
            if (display == null || !display.isValid() || display.getWorld() != position.getWorld()) {
                remove(id);
                displays.put(id, position.getWorld().spawn(position, TextDisplay.class, entity -> {
                    entity.setPersistent(false);
                    entity.setGravity(false);
                    entity.setInvulnerable(true);
                    entity.setBillboard(Display.Billboard.CENTER);
                    entity.setShadowed(true);
                    entity.setTeleportDuration(1);
                    entity.text(text);
                }));
                continue;
            }

            if (!text.equals(display.text())) {
                display.text(text);
            }
            if (!position.equals(display.getLocation())) {
                display.teleport(position);
            }
        }
        displays.entrySet().removeIf(entry -> {
            if (Bukkit.getPlayer(entry.getKey()) != null) {
                return false;
            }
            entry.getValue().remove();
            return true;
        });
    }

    private void remove(UUID id) {
        TextDisplay display = displays.remove(id);
        if (display != null) {
            display.remove();
        }
    }

    void clear() {
        displays.values().forEach(Entity::remove);
        displays.clear();
    }
}
