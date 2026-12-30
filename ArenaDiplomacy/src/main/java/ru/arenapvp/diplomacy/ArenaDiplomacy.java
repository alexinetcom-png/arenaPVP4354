package ru.arenapvp.diplomacy;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import java.util.*;
import java.util.logging.Level;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static ru.arenapvp.diplomacy.WorldState.*;

public final class ArenaDiplomacy extends JavaPlugin implements Listener {
    static final String CREATE="arenadiplomacy.create", ADMIN="arenadiplomacy.admin", USE="arenadiplomacy.use";
    Store store;
    Integrations hooks;
    Treasury treasury;
    final Map<UUID,Menu> menus=new HashMap<>();
    private final Map<UUID,Long> cooldown=new HashMap<>();

    @Override public void onEnable() {
        saveDefaultConfig();
        try { store=new Store(getDataFolder().toPath()); }
        catch(Exception e) {
            getLogger().log(Level.SEVERE,"Ошибка чтения countries.json. Исходный файл сохранён.",e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        connect();
        getServer().getPluginManager().registerEvents(this,this);
        if(store.read().pending!=null) getLogger().warning("Ожидает проверки платёж. Введи country status в консоли.");
    }
    private void connect() {
        hooks=new Integrations(this);
        treasury=new Treasury(store,hooks.economy);
        getLogger().info(hooks.status());
    }
    @Override public void onDisable() { closeMenus(); }
    private void closeMenus() {
        for(UUID id:List.copyOf(menus.keySet())) {
            Player p=Bukkit.getPlayer(id);
            if(p!=null) p.closeDialog();
        }
        menus.clear();
    }
    static Component message(String text) {
        return Component.text("Страны  ",GOLD).append(Component.text(text,WHITE));
    }
    @EventHandler public void quit(PlayerQuitEvent e) {
        menus.remove(e.getPlayer().getUniqueId());
    }
    @EventHandler public void join(PlayerJoinEvent e) {
        Player p=e.getPlayer();
        Bukkit.getScheduler().runTaskLater(this,()->{
            if(!p.isOnline() || !p.hasPermission(USE)) return;
            UUID id=p.getUniqueId();
            Nation n=store.read().of(id);
            if(n!=null && !n.member(id).nick().equals(p.getName())) {
                try {store.change(s->s.own(id).citizens.put(id,new Member(p.getName(),n.member(id).role())));}
                catch(Exception ex) {getLogger().log(Level.WARNING,"Не обновлён ник",ex);}
            }
            int count=incoming(id);
            if(count>0) p.sendMessage(message("Входящие • "+count+"   /country inbox").clickEvent(ClickEvent.runCommand("/country inbox")));
        },40);
    }
    int incoming(UUID id) {
        WorldState s=store.read();
        long now=System.currentTimeMillis();
        return (int)s.offers.values().stream().filter(o->!o.expired(now)&&s.incoming(o,id)).count();
    }
    void notify(Player actor,Event event) {
        if(event.news() && getConfig().getBoolean("public-news",true))
            Bukkit.broadcast(message(event.text()));
        if(event.recipient()==null || actor.getUniqueId().equals(event.recipient())) return;
        Player recipient=Bukkit.getPlayer(event.recipient());
        if(recipient==null) return;
        if(hooks.phone!=null) try {
            hooks.phone.deliver(actor,recipient,event.text());
            return;
        } catch(Exception|LinkageError err) {
            getLogger().log(Level.WARNING,"СМС не доставлено. Отправляю в игровой чат.",err);
        }
        recipient.sendMessage(message(event.text()+"  /country").clickEvent(ClickEvent.runCommand("/country")));
    }
    long expires() {
        return System.currentTimeMillis()+Math.clamp(getConfig().getInt("offer-hours",72),1,720)*3600000L;
    }
    long limit() {return Math.clamp(getConfig().getLong("max-payment",1000000),1,1000000000);}
    Event offer(UUID id,Function<WorldState,Event> fn) throws Exception {
        long now=System.currentTimeMillis();
        cooldown.values().removeIf(t->t<=now);
        require(!cooldown.containsKey(id),"Подожди несколько секунд перед следующим предложением.");
        Event event=store.change(fn);
        cooldown.put(id,now+Math.clamp(getConfig().getInt("offer-cooldown",5),0,300)*1000L);
        return event;
    }

    private void run(Player p, Menu.Task task) {
        try {
            require(p.hasPermission(USE),"Нет права "+USE);
            task.run();
        } catch(Denied e) {
            if(p.hasPermission(USE)) new Menu(this,p).error(e.getMessage());
            else {p.closeDialog();p.sendMessage(message(e.getMessage()));}
        } catch(Exception|LinkageError ex) {
            getLogger().log(Level.WARNING,"Ошибка действия /country",ex);
            String text=store.read().pending==null?"Проверь /country status и журнал сервера.":
                "Незавершённый платёж. Не повторяй операцию, обратись к администратору.";
            menus.remove(p.getUniqueId());
            p.closeDialog();
            p.sendMessage(message(text));
        }
    }
    @EventHandler public void clicked(PlayerCustomClickEvent e) {
        if(!"arenadiplomacy".equals(e.getIdentifier().namespace()) ||
            !(e.getCommonConnection() instanceof PlayerGameConnection c)) return;
        Player p=c.getPlayer();
        Menu menu=menus.get(p.getUniqueId());
        String action=e.getIdentifier().value();
        if(menu==null || !menu.has(action)) return;
        menus.remove(p.getUniqueId());
        run(p,()->menu.execute(action,e.getDialogResponseView()));
    }

    @Override public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args) {
        String sub=args.length==0?"":args[0].toLowerCase(Locale.ROOT);
        if(sub.equals("status") || sub.equals("reload")) {
            if(!sender.hasPermission(sub.equals("reload")?ADMIN:USE)) {sender.sendMessage(message("Нет права.")); return true;}
            if(sub.equals("reload")) {closeMenus();reloadConfig();connect();}
            sender.sendMessage(message("ArenaDiplomacy "+getPluginMeta().getVersion()+" • Стран "+store.read().nations.size()));
            sender.sendMessage(message(hooks.status()));
            if(store.read().pending!=null && sender.hasPermission(ADMIN))
                sender.sendMessage(message("Требуется сверка • "+store.read().pending));
            return true;
        }
        if(sub.equals("resolve") && sender instanceof ConsoleCommandSender && sender.hasPermission(ADMIN)) {
            try {
                require(args.length==3 && List.of("applied","cancel").contains(args[2]),"country resolve <ID> applied|cancel");
                sender.sendMessage(message(Treasury.resolve(store,UUID.fromString(args[1]),args[2].equals("applied")).text()));
            } catch(Exception e) {sender.sendMessage(message("Сверка не завершена. "+e.getMessage()));}
            return true;
        }
        if(!(sender instanceof Player p)) {sender.sendMessage(message("Меню открывается в игре. Проверка — country status"));return true;}
        menus.remove(p.getUniqueId());
        run(p,()->{
            Menu menu=new Menu(this,p);
            switch(sub) {
                case "create" -> {
                    require(p.hasPermission(CREATE),"Создание страны доступно с правом "+CREATE);
                    String name=String.join(" ",Arrays.copyOfRange(args,1,args.length));
                    menu.profile(name);
                }
                case "invite" -> {
                    if(args.length==2) menu.invite(args[1]);
                    else menu.inviteForm();
                }
                case "inbox" -> menu.mail(false,0);
                case "bank" -> menu.bank();
                case "passport" -> menu.passport();
                default -> menu.home(null);
            }
        });
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender sender,Command cmd,String label,String[] args) {
        if(args.length!=1) return List.of();
        List<String> list=new ArrayList<>(List.of("inbox","invite","bank","passport","status"));
        if(sender.hasPermission(CREATE)) list.add("create");
        if(sender.hasPermission(ADMIN)) list.add("reload");
        return list.stream().filter(s->s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
    }
}
