package ru.arenapvp.pvo;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

// These releases expose no public flight API. Resolve only known layouts, once at bind time.
// Every call is on the primary server thread. A stopped flight can never become a new target.
final class Flights {
    static final List<String> PROVIDERS = List.of("Grossia136", "SkyRockets", "ArenaShahed");
    private static final String DOWN = "ПВО перехватила твой дрон.";
    private final ArenaPVO owner;
    private final List<Bridge> bridges = new ArrayList<>();
    private final List<String> unavailable = new ArrayList<>();

    Flights(ArenaPVO owner) { this.owner = owner; }

    void bind() {
        bridges.clear();
        unavailable.clear();
        for (String name : PROVIDERS) {
            Plugin p = Bukkit.getPluginManager().getPlugin(name);
            if (p == null || !p.isEnabled()) continue;
            try {
                Bridge b = switch (p.getClass().getName()) {
                    case "sky.SkyRockets" -> new Sky(p);
                    case "ru.grossia.s136.Grossia136" -> new Gross(p);
                    case "ru.arenapvp.shahed.ArenaShahed" -> new Arena(p);
                    default -> throw new ReflectiveOperationException("Неизвестный класс " + p.getClass().getName());
                };
                bridges.add(b);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                unavailable.add(name);
                owner.getLogger().log(Level.WARNING, "Не подключён " + name + ". Проверь версию.", e);
            }
        }
        owner.getLogger().info(status());
    }

    String status() {
        List<String> names = new ArrayList<>();
        for (Bridge b : bridges)
            if (b.enabled()) names.add(b.provider.getName() + " " + b.provider.getPluginMeta().getVersion());
        String result = names.isEmpty() ? "Нет подключённых источников целей." : "Цели от " + String.join(", ", names);
        return unavailable.isEmpty() ? result : result + " • Ошибка подключения " + String.join(", ", unavailable);
    }

    record Track(Bridge source, Object key, Object id, String label, boolean rocket, boolean training) {
        Location position() {
            if (!source.current(key, id)) return null;
            try {
                Location p = source.read(id);
                return p == null ? null : p.clone();
            } catch (ReflectiveOperationException | RuntimeException e) {
                source.fail(e);
                return null;
            }
        }

        boolean intercept() {
            if (position() == null) return false;
            try {
                source.stop(id);
                return source.table.get(key) != id;
            } catch (ReflectiveOperationException | RuntimeException e) {
                source.fail(e);
                return false;
            }
        }
    }

    record Echo(Track track, Location point) {}

    List<Echo> snapshot(boolean training) {
        List<Echo> out = new ArrayList<>();
        for (Bridge b : bridges) {
            if (!b.enabled()) continue;
            try {
                for (var entry : b.table.entrySet()) {
                    Track t = b.track(entry.getKey(), entry.getValue());
                    if (t.training && !training) continue;
                    Location pos = t.position();
                    if (pos != null && pos.isWorldLoaded()) out.add(new Echo(t,pos));
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                b.fail(e);
            }
        }
        return out;
    }

    private static Field field(Class<?> c, String name) throws ReflectiveOperationException {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    private static Method method(Class<?> c, String name, Class<?>... types) throws ReflectiveOperationException {
        Method m = c.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m;
    }

    abstract class Bridge {
        final Plugin provider;
        final Map<?,?> table;
        final Class<?> session;
        private boolean failed;

        Bridge(Plugin p, String map, String type) throws ReflectiveOperationException {
            provider = p;
            table = (Map<?,?>)field(p.getClass(), map).get(p);
            if (table == null) throw new ReflectiveOperationException("Нет таблицы полётов");
            session = Class.forName(type, false, p.getClass().getClassLoader());
        }

        boolean enabled() { return !failed && provider.isEnabled(); }
        boolean current(Object key, Object id) { return enabled() && table.get(key) == id; }
        void fail(Exception ex) {
            if (failed) return;
            failed = true;
            unavailable.add(provider.getName());
            owner.getLogger().log(Level.WARNING, "Отключено чтение полётов " + provider.getName(), ex);
        }
        abstract Track track(Object key, Object id) throws ReflectiveOperationException;
        abstract Location read(Object id) throws ReflectiveOperationException;
        abstract void stop(Object id) throws ReflectiveOperationException;
    }

    private final class Gross extends Bridge {
        final Field pos, live, impact;
        final Method finish;

        Gross(Plugin p) throws ReflectiveOperationException {
            super(p, "flights", "ru.grossia.s136.Grossia136$Session");
            pos = field(session,"pos");
            live = field(session,"live");
            Field timer;
            try { timer = field(session,"impactTicks"); }
            catch (NoSuchFieldException originalRelease) { timer = null; }
            impact = timer;
            finish = method(session, "finish", String.class, boolean.class);
        }
        Track track(Object key, Object id) throws IllegalAccessException {
            boolean training = !live.getBoolean(id);
            return new Track(this,key,id,training ? "Шахед • учебный" : "Шахед-136",false,training);
        }
        Location read(Object f) throws IllegalAccessException {
            return impact != null && impact.getInt(f) > 0 ? null : (Location)pos.get(f);
        }
        void stop(Object f) throws ReflectiveOperationException {
            finish.invoke(f, DOWN, true); // restore the pilot
        }
    }

    private final class Sky extends Bridge {
        final Field pos, air, kind;
        final Method end;
        Sky(Plugin p) throws ReflectiveOperationException {
            super(p,"active","sky.SkyRockets$Flight");
            pos = field(session,"pos");
            air = field(session,"air");
            kind = field(session,"kind");
            end = method(session,"end",boolean.class);
        }
        Track track(Object key, Object id) throws IllegalAccessException {
            String name = switch (kind.getInt(id)) {
                case 2 -> "Баллистическая ракета";
                case 3 -> "Ядерная ракета";
                default -> "Ракета";
            };
            return new Track(this,key,id,name,true,false);
        }
        Location read(Object f) throws IllegalAccessException {
            return air.getBoolean(f) ? (Location)pos.get(f) : null;
        }
        void stop(Object f) throws ReflectiveOperationException {
            end.invoke(f, false); // never detonate SkyRockets payload
        }
    }

    private final class Arena extends Bridge {
        final Field frame, impact, pilot;
        final Method nose, finish;

        Arena(Plugin p) throws ReflectiveOperationException {
            super(p,"flights","ru.arenapvp.shahed.Flight");
            frame = field(session,"frame");
            impact = field(session,"afterImpact");
            pilot = field(session,"pilot");
            nose = method(frame.getType(),"nose");
            finish = method(p.getClass(),"finish",Player.class,String.class);
        }
        Track track(Object key, Object id) { return new Track(this,key,id,"Шахед • Arena",false,false); }
        Location read(Object f) throws ReflectiveOperationException {
            Object value = frame.get(f);
            return impact.getInt(f) > 0 || value == null ? null : (Location)nose.invoke(value);
        }
        void stop(Object f) throws ReflectiveOperationException {
            finish.invoke(provider,pilot.get(f),DOWN);
        }
    }
}
