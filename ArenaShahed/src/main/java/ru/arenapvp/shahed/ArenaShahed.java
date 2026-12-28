package ru.arenapvp.shahed;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class ArenaShahed extends JavaPlugin implements Listener {
    private final Map<UUID, Flight> flights = new HashMap<>();
    private final Map<UUID, Long> readyAt = new HashMap<>();
    private Settings settings;
    private BlastLimiter blasts;
    private CameraLink camera;

    @Override public void onEnable() {
        saveDefaultConfig();
        settings = Settings.read(getConfig());
        try {
            camera = new CameraLink();
        } catch (ReflectiveOperationException | LinkageError error) {
            getLogger().log(Level.SEVERE, "Камера несовместима с этой сборкой. Требуется Paper 26.3.", error);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        blasts = new BlastLimiter(settings);
        getServer().getPluginManager().registerEvents(blasts, this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::update, 1, 1);
    }

    @Override public void onDisable() {
        for (Flight flight : List.copyOf(flights.values())) finish(flight.pilot(), null);
        readyAt.clear();
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Команда доступна только в игре.");
        } else if (args.length == 1 && args[0].equalsIgnoreCase("stop")) {
            if (active(p)) finish(p, "Полёт прерван.");
            else tell(p, "У вас нет активного дрона.");
        } else if (args.length != 0) {
            tell(p, "/shahed — запуск. /shahed stop — отмена. " + Flight.CONTROLS);
        } else if (!p.hasPermission("arenashahed.use")) {
            tell(p, "Нет права на запуск дрона.");
        } else if (active(p)) {
            tell(p, "Дрон уже в полёте. " + Flight.CONTROLS);
        } else if (flights.size() >= settings.maxActive()) {
            tell(p, "Все каналы заняты. Повторите запуск позже.");
        } else if (!settings.worlds().isEmpty() && !settings.worlds().contains(p.getWorld().getName())) {
            tell(p, "В этом мире полёты отключены.");
        } else if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR || p.isInsideVehicle()
            || p.isSleeping() || p.isGliding() || p.isSwimming() || p.getCurrentInput().isSneak()
            || p.hasActiveItem() || (!p.isFlying() && Math.abs(p.getVelocity().getY()) > .1)) {
            tell(p, "Встаньте на ровную площадку, отпустите Shift и завершите использование предмета.");
        } else {
            launch(p);
        }
        return true;
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return List.of();
        String prefix = args[0].toLowerCase(Locale.ROOT);
        return List.of("help", "stop").stream().filter(s -> s.startsWith(prefix)).toList();
    }

    private void launch(Player p) {
        long now = System.currentTimeMillis();
        readyAt.values().removeIf(t -> t <= now);
        Long ready = readyAt.get(p.getUniqueId());
        if (ready != null) {
            tell(p, "До следующего запуска " + ((ready - now + 999) / 1000) + " с.");
            return;
        }
        Location start = FlightPath.launchPoint(p);
        if (start == null) {
            tell(p, "Мало места. Направьте взгляд чуть вверх и освободите 4 блока впереди.");
            return;
        }
        Flight flight = new Flight(p, settings, camera, blasts, new DroneModel());
        try {
            if (!flight.launch(start)) {
                tell(p, "Не удалось занять место пилота.");
                return;
            }
            flights.put(p.getUniqueId(), flight);
            readyAt.put(p.getUniqueId(), now + settings.cooldown() * 1000L);
            tell(p, Flight.CONTROLS);
        } catch (RuntimeException error) {
            getLogger().log(Level.WARNING, "Сбой запуска дрона " + p.getName(), error);
            tell(p, "Ошибка запуска. Подробности в журнале сервера.");
        } finally {
            if (!active(p)) flight.close();
        }
    }

    private void update() {
        if (flights.isEmpty()) return;
        for (Flight flight : List.copyOf(flights.values())) {
            Player p = flight.pilot();
            try {
                String result = flight.tick();
                if (result != null) finish(p, result);
            } catch (RuntimeException error) {
                getLogger().log(Level.SEVERE, "Сбой полёта " + p.getName(), error);
                finish(p, "Дрон отключён из-за ошибки.");
            }
        }
    }

    private void finish(Player p, String message) {
        Flight flight = flights.remove(p.getUniqueId());
        if (flight == null) return;
        try {
            flight.close();
        } catch (RuntimeException error) {
            getLogger().log(Level.SEVERE, "Ошибка при завершении полёта " + p.getName(), error);
        }
        if (message != null && p.isOnline()) tell(p, message);
    }

    private boolean active(Player p) {
        return flights.containsKey(p.getUniqueId());
    }

    private static void tell(Player p, String text) {
        p.sendMessage(Component.text("[АренаПВП4354] ", NamedTextColor.GOLD)
            .append(Component.text(text, NamedTextColor.WHITE)));
    }

    @EventHandler public void quit(PlayerQuitEvent event) { finish(event.getPlayer(), null); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(PlayerDeathEvent event) { finish(event.getEntity(), null); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent event) { finish(event.getPlayer(), "Полёт прерван телепортацией."); }

    // Do not let remote crosshair clicks operate the body at the launch site.
    @EventHandler public void use(PlayerInteractEvent event) {
        if (active(event.getPlayer()) && event.getAction() != Action.PHYSICAL) event.setCancelled(true);
    }
    @EventHandler public void useEntity(PlayerInteractAtEntityEvent event) {
        if (active(event.getPlayer())) event.setCancelled(true);
    }
    @EventHandler public void attack(PrePlayerAttackEntityEvent event) {
        if (active(event.getPlayer())) event.setCancelled(true);
    }
}
