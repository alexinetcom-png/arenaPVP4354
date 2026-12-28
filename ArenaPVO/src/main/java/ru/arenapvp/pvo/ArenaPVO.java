package ru.arenapvp.pvo;

import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.destroystokyo.paper.event.player.PlayerUseUnknownEntityEvent;
import io.papermc.paper.event.player.PlayerArmSwingEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;
import static net.kyori.adventure.text.format.NamedTextColor.*;

public final class ArenaPVO extends JavaPlugin implements Listener {
    private static final String BUILD = "arenapvo.build";
    private static final String USE = "arenapvo.use", FIRE = "arenapvo.fire", ADMIN = "arenapvo.admin";
    private static final Component PREFIX = Component.text("ПВО ",AQUA).append(Component.text("› ",DARK_GRAY));
    private final Map<Station,Magazine> magazines = new HashMap<>();
    private final Map<UUID,Radar> screens = new HashMap<>();
    private final Map<Object,Interceptor> active = new IdentityHashMap<>();
    final Flights flights = new Flights(this);
    Settings settings;
    private long clock;
    private final Map<UUID,Monitor> panels=new HashMap<>();
    private ExecutorService paintQueue;
    private MapLink link;

    @Override public void onEnable() {
        saveDefaultConfig();
        paintQueue=Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("ArenaPVO-render").factory());
        try {
            link=new MapLink();
            getLogger().info("Графический радар 768×512 готов.");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            getLogger().log(Level.WARNING,"Не удалось подключить карты Paper. Доступно резервное меню.",e);
        }
        settings = Settings.read(getConfig());
        flights.bind();
        Bukkit.getPluginManager().registerEvents(this,this);
        Bukkit.getScheduler().runTaskTimer(this,this::tick,1L,1L);
    }

    @Override public void onDisable() {
        for (Radar r : List.copyOf(screens.values())) close(r);
        screens.clear();
        for(Monitor m:List.copyOf(panels.values())) dismiss(m,true);
        if(paintQueue!=null)paintQueue.shutdownNow();
        for (Interceptor shot : active.values()) shot.remove();
        active.clear();
        magazines.clear();
    }

    @EventHandler public void providerOn(PluginEnableEvent event) {
        if (Flights.PROVIDERS.contains(event.getPlugin().getName())) flights.bind();
    }
    @EventHandler public void providerOff(PluginDisableEvent event) {
        if (Flights.PROVIDERS.contains(event.getPlugin().getName()) && isEnabled())
            Bukkit.getScheduler().runTask(this, flights::bind);
    }

    private static void send(CommandSender p, String message, NamedTextColor color) {
        p.sendMessage(PREFIX.append(Component.text(message,color)));
    }
    void note(Player p, String message, NamedTextColor color) {
        p.sendActionBar(PREFIX.append(Component.text(message,color)));
        send(p,message,color);
    }

    private boolean allowed(Player p) {
        return p.isOnline() && !p.isDead() && p.getGameMode()!=GameMode.SPECTATOR && p.hasPermission(USE);
    }
    private boolean valid(Radar r, Player p) {
        return p!=null && allowed(p) && r.owner.equals(p.getUniqueId())
            && p.getOpenInventory().getTopInventory().getHolder(false)==r
            && r.station.nearby(p.getLocation()) && r.station.problem(p.getWorld())==null;
    }

    @EventHandler(priority=EventPriority.HIGH,ignoreCancelled=true)
    public void interact(PlayerInteractEvent e) {
        if (e.getHand()!=EquipmentSlot.HAND || e.getAction()!=Action.RIGHT_CLICK_BLOCK || e.getPlayer().isSneaking()) return;
        Block clicked=e.getClickedBlock();
        if (clicked==null) return;
        Station station = Station.find(clicked);
        Player p=e.getPlayer();
        if (station==null) {
            if (clicked.getType()!=Material.LODESTONE || e.getMaterial()==Material.COMPASS || !p.hasPermission(BUILD))
                return;
            e.setCancelled(true);
            assemble(p,clicked);
            return;
        }
        e.setCancelled(true);
        open(p,station);
    }

    private void assemble(Player p, Block target) {
        if (!p.hasPermission(BUILD)) { send(p,"Для автосборки нужно право " + BUILD + ".",RED); return; }
        if (!allowed(p) || p.getGameMode()==GameMode.ADVENTURE) {
            send(p,"Для сборки нужны право " + USE + " и режим выживания или творчества.",RED); return;
        }
        if (target==null) { send(p,"Наведи прицел на землю в 2–6 блоках от себя или на магнетит.",YELLOW); return; }
        Station existing=Station.find(target);
        if (existing!=null) { open(p,existing); return; }
        Assembler.Result result=Assembler.build(p,target);
        if (result.error()!=null) { send(p,result.error(),RED); return; }
        send(p,"Установка собрана. ПКМ по любой детали открывает радар.",GREEN);
        open(p,result.station());
    }

    private void open(Player p, Station station) {
        if(p.isInsideVehicle()) { send(p,"Сначала выйди из транспорта.",YELLOW); return; }
        if (!allowed(p)) { send(p,"Для радара нужно право " + USE + " и игровой режим вне наблюдения.",RED); return; }
        if (!station.nearby(p.getLocation())) return;
        Panel board=Panel.choose(p.getEyeLocation());
        if (link==null || board==null) {
            send(p,link==null?"Графический радар недоступен. Открываю список.":"Рядом мало места для экрана. Открываю список.",YELLOW);
            openList(p,station);
            return;
        }
        dismiss(panels.get(p.getUniqueId()),false);
        var monitor=new Monitor(this,p,station,board,link,clock);
        panels.put(p.getUniqueId(),monitor);
        p.sendActionBar(Component.text("ЛКМ или F — выбрать   •   Shift — выход",AQUA));
        if(settings.sounds())p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_PLING,.45f,1.35f);
    }

    private void openList(Player p,Station station) {
        if(!allowed(p) || !station.nearby(p.getLocation()) || station.problem(p.getWorld())!=null) return;
        Radar radar = new Radar(this,station,p);
        radar.render(flights.snapshot(settings.training()),clock);
        if (p.openInventory(radar.getInventory())!=null) {
            screens.put(p.getUniqueId(),radar);
            if (settings.sounds()) p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_PLING,.45f,1.35f);
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST)
    public void click(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Radar r)) return;
        boolean denied=e.isCancelled();
        e.setCancelled(true);
        if (denied || e.getRawSlot()<0 || e.getRawSlot()>=54 ||
            (e.getClick()!=ClickType.LEFT && e.getClick()!=ClickType.RIGHT)) return;
        if (!(e.getWhoClicked() instanceof Player p) || screens.get(p.getUniqueId())!=r) return;
        if (valid(r,p)) r.click(p,e.getRawSlot(),clock);
        else Bukkit.getScheduler().runTask(this, () -> close(r));
    }
    @EventHandler public void drag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Radar) e.setCancelled(true);
    }
    @EventHandler public void closed(InventoryCloseEvent e) {
        if (e.getInventory().getHolder(false) instanceof Radar r) screens.remove(r.owner,r);
    }
    @EventHandler public void quit(PlayerQuitEvent e) {
        screens.remove(e.getPlayer().getUniqueId());
        dismiss(panels.get(e.getPlayer().getUniqueId()),false);
    }

    private void dismiss(Monitor m, boolean restore) {
        if(m==null || !panels.remove(m.owner,m))return;
        try { m.hide(Bukkit.getPlayer(m.owner),restore); }
        catch(ReflectiveOperationException | RuntimeException e) {
            getLogger().log(Level.WARNING,"Не удалось закрыть экран",e);
        }
    }

    private void press(Player p) {
        Monitor m=panels.get(p.getUniqueId());
        if(m==null)return;
        if(!m.here(p)||!allowed(p)||m.station.problem(p.getWorld())!=null||m.press(p,clock))dismiss(m,true);
    }
    @EventHandler(priority=EventPriority.LOWEST) public void hold(PlayerInteractEvent e) {
        if (panels.containsKey(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }
    @EventHandler public void arm(PlayerArmSwingEvent e) {
        if(e.getHand()==EquipmentSlot.HAND && panels.containsKey(e.getPlayer().getUniqueId())) {
            e.setCancelled(true);
            press(e.getPlayer());
        }
    }
    @EventHandler public void frame(PlayerUseUnknownEntityEvent e) {
        if(MapLink.owns(e.getEntityId()) && e.isAttack()) press(e.getPlayer());
    }
    @EventHandler public void swap(PlayerSwapHandItemsEvent e) {
        if(panels.containsKey(e.getPlayer().getUniqueId())) { e.setCancelled(true); press(e.getPlayer()); }
    }
    @EventHandler public void onBreak(BlockBreakEvent e) {
        if(panels.containsKey(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }
    @EventHandler public void attack(PrePlayerAttackEntityEvent e) {
        if(panels.containsKey(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }
    @EventHandler public void entityClick(PlayerInteractEntityEvent e) {
        if(panels.containsKey(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }
    @EventHandler public void sneak(PlayerToggleSneakEvent e) {
        if(e.isSneaking())dismiss(panels.get(e.getPlayer().getUniqueId()),true);
    }
    @EventHandler public void otherScreen(InventoryOpenEvent e) {
        dismiss(panels.get(e.getPlayer().getUniqueId()),true);
    }
    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true) public void teleport(PlayerTeleportEvent e) {
        dismiss(panels.get(e.getPlayer().getUniqueId()),false);
    }

    private void updatePanels() {
        List<Flights.Echo> dots=null;
        for(var monitor:List.copyOf(panels.values())) {
            Player p=Bukkit.getPlayer(monitor.owner);
            if(!monitor.here(p)||!allowed(p)||p.isSneaking()||p.isInsideVehicle()
                ||(clock%5==0 && monitor.station.problem(p.getWorld())!=null)) {
                dismiss(monitor,false);continue;
            }
            try {
                monitor.flush(p);
                if(monitor.ready(clock)) {
                    if(dots==null)dots=flights.snapshot(settings.training());
                    monitor.update(p,clock,dots,paintQueue);
                }
            } catch(ReflectiveOperationException | LinkageError | RuntimeException ex) {
                getLogger().log(Level.WARNING,"Ошибка отображения радара",ex);
                dismiss(monitor,true);
                send(p,"Ошибка экрана. Доступно резервное меню.",YELLOW);
                openList(p,monitor.station);
            }
        }
    }

    private void close(Radar r) {
        screens.remove(r.owner,r);
        Player p=Bukkit.getPlayer(r.owner);
        if (p!=null && p.getOpenInventory().getTopInventory().getHolder(false)==r) p.closeInventory();
    }

    Magazine ammo(Station s) { return magazines.computeIfAbsent(s,key -> new Magazine()); }
    boolean engaged(Flights.Track t) { return active.containsKey(t.id()); }

    void fire(Player p, Station s, Flights.Track t) {
        if (!p.hasPermission(FIRE)) { note(p,"Нет права " + FIRE + ".",RED); return; }
        if (!s.within(t.position(),settings.radius()) || t.training() && !settings.training()) {
            note(p,"Цель больше не видна.",YELLOW); return;
        }
        if (engaged(t)) { note(p,"По этой цели уже запущен перехватчик.",YELLOW); return; }
        Magazine mag=ammo(s);
        if (mag.delay(clock)>0) { note(p,"До запуска " + ((mag.delay(clock)+19)/20) + " с.",YELLOW); return; }
        if (mag.count(clock)==0) { note(p,"Все четыре блока перезаряжаются.",YELLOW); return; }
        if (active.size()>=settings.maxActive()) { note(p,"Достигнут лимит перехватчиков сервера.",YELLOW); return; }
        int tube=mag.choose(clock,i -> s.launchPoint(p.getWorld(),i)!=null);
        if (tube<0) { note(p,"Освободи пять блоков над стержнями Энда.",RED); return; }
        Interceptor shot = new Interceptor(p.getUniqueId(), t,s,settings,s.launchPoint(p.getWorld(),tube));
        try {
            shot.launch();
        } catch (RuntimeException ex) {
            shot.remove();
            getLogger().log(Level.WARNING,"Не удалось создать перехватчик",ex);
            note(p,"Сервер отклонил запуск. Заряд сохранён.",RED);
            return;
        }
        active.put(t.id(), shot);
        mag.spend(tube,clock,settings);
        note(p,"Пуск • " + t.label() + " • осталось " + mag.count(clock) + "/4",AQUA);
    }

    private void tick() {
        clock++;
        if (clock%200==0) magazines.values().removeIf(m -> m.idle(clock));
        if (!active.isEmpty()) for (Interceptor shot : List.copyOf(active.values())) {
            Interceptor.Result result;
            try { result=shot.tick(); }
            catch (RuntimeException ex) {
                result=Interceptor.Result.LOST;
                getLogger().log(Level.WARNING,"Полёт перехватчика остановлен",ex);
            }
            if (result==Interceptor.Result.FLYING) continue;
            shot.remove();
            active.remove(shot.target.id());
            Player p=Bukkit.getPlayer(shot.operator);
            if (p!=null) {
                boolean ok=result==Interceptor.Result.SUCCESS;
                note(p,result.text+" • "+shot.target.label(), ok ? GREEN : YELLOW);
                if (ok && settings.sounds()) p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_PLING,.7f,1.8f);
            }
        }
        if(!panels.isEmpty()) updatePanels();
        if (screens.isEmpty() || clock % settings.interval()!=0) return;
        var snapshot=flights.snapshot(settings.training());
        for (Radar r : List.copyOf(screens.values())) {
            Player p=Bukkit.getPlayer(r.owner);
            if (!valid(r,p)) { close(r); continue; }
            r.render(snapshot,clock);
        }
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String sub = args.length==0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "close" -> {
                if(sender instanceof Player p) {
                    dismiss(panels.get(p.getUniqueId()),true);
                    var r=screens.get(p.getUniqueId());
                    if(r!=null)close(r);
                }
            }
            case "list" -> {
                if(sender instanceof Player p && allowed(p)) {
                    Monitor current=panels.get(p.getUniqueId());
                    Block b=p.getTargetBlockExact(7);
                    Station s=current!=null ? current.station : b==null ? null : Station.find(b);
                    if(s!=null) openList(p,s);
                    else send(p,"Наведи прицел на готовую ПВО.",YELLOW);
                }
            }
            case "build" -> {
                if (sender instanceof Player p) assemble(p,p.getTargetBlockExact(7));
                else send(sender,"Зайди в игру и наведи прицел на площадку.",YELLOW);
            }
            case "status" -> {
                send(sender,flights.status(),AQUA);
                send(sender,link==null ? "Режим списка. Проверь журнал сервера." : "Графический радар • 768×512",link==null ? YELLOW : GREEN);
                send(sender,"Радиус " + settings.radius() + " бл. • в полёте " + active.size()
                    + "/" + settings.maxActive() + " • радар " + yes(sender.hasPermission(USE))
                    + " • пуск " + yes(sender.hasPermission(FIRE))
                    + " • автосборка " + (sender.hasPermission(BUILD) ? "доступна" : "запрещена"),WHITE);
            }
            case "check" -> {
                if (!(sender instanceof Player p)) { send(sender,"Проверяй установку в игре.",YELLOW); break; }
                Block b=p.getTargetBlockExact(7);
                if (b==null) { send(p,"Наведи прицел на магнетит.",YELLOW); break; }
                Station s=Station.find(b);
                if (s==null) {
                    if (b.getType()!=Material.LODESTONE) { send(p,"Для диагностики наведи прицел на магнетит.",YELLOW); break; }
                    s = new Station(b.getWorld().getUID(),b.getX(),b.getY(),b.getZ());
                    String problem=s.problem(b.getWorld());
                    if (problem!=null) {
                        send(p,problem,RED);
                        if (p.hasPermission(BUILD)) send(p,"ПКМ по магнетиту или /pvo build — собрать автоматически.",AQUA);
                        break;
                    }
                }
                int clear=0;
                for(int i=0;i<4;i++) if(s.launchPoint(p.getWorld(),i)!=null) clear++;
                send(p,"Сборка верна • свободных пусковых блоков " + clear + "/4 • ПКМ для радара",clear==4?GREEN:YELLOW);
            }
            case "reload" -> {
                if (!sender.hasPermission(ADMIN)) { send(sender,"Нет права " + ADMIN + ".",RED); break; }
                reloadConfig();
                settings=Settings.read(getConfig());
                flights.bind();
                for (Radar r:List.copyOf(screens.values())) close(r);
                for (Monitor m:List.copyOf(panels.values())) dismiss(m,true);
                send(sender,"Настройки загружены. " + flights.status(),GREEN);
            }
            default -> {
                send(sender,"ПКМ — радар • ЛКМ или F по цели — пуск • Shift — выход",AQUA);
                send(sender,"/pvo close — закрыть радар    /pvo list — резервный список",GRAY);
                if (sender.hasPermission(BUILD)) {
                    send(sender,"/pvo build — наведи прицел на землю в трёх блоках от себя.",AQUA);
                    send(sender,"Или нажми ПКМ по одиночному магнетиту. Радар откроется сразу.",GREEN);
                }
                send(sender,"Сборка вручную",AQUA);
                send(sender,"1. Собери квадрат 3×3 из железных блоков.",WHITE);
                send(sender,"2. На него поставь магнетит в центр и чёрный бетон по углам.",WHITE);
                send(sender,"3. На магнетит поставь громоотвод, на каждый бетон — стержень Энда.",WHITE);
                send(sender,"4. Нажми ПКМ по установке и наведи прицел на метку.",WHITE);
                send(sender,"/pvo check • проверить сборку     /pvo status • подключение и права",YELLOW);
            }
        }
        return true;
    }
    private String yes(boolean yes) { return yes ? "доступен" : "запрещён"; }

    @Override public List<String> onTabComplete(CommandSender sender, Command c, String label, String[] args) {
        if (args.length!=1) return List.of();
        var list=new ArrayList<>(List.of("help","check","status","close","list"));
        if (sender.hasPermission(BUILD)) list.add("build");
        if (sender.hasPermission(ADMIN)) list.add("reload");
        return list.stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
    }
}
