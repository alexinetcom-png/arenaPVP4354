package ru.arenapvp.diplomacy;

import java.lang.reflect.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import static ru.arenapvp.diplomacy.WorldState.require;

/** Optional bindings, resolved once per enable or /country reload. No copies of third party code. */
final class Integrations {
    private final ArenaDiplomacy owner;
    final Money economy;
    final Phone phone;
    final Passports documents;
    private final List<String> info=new ArrayList<>();

    Integrations(ArenaDiplomacy owner) {
        this.owner=owner;
        economy=bind("Essentials","essentials",Money::new);
        phone=bind("GrossiaPhone","grossia-phone",Phone::new);
        documents=bind("RPDocuments","rp-documents",Passports::new);
    }
    private interface Factory<T> {T create(Plugin p) throws ReflectiveOperationException;}
    private <T> T bind(String name,String setting,Factory<T> factory) {
        Plugin p=Bukkit.getPluginManager().getPlugin(name);
        if(!owner.getConfig().getBoolean("integrations."+setting,true)) info.add(name+" выключен");
        else if(p==null || !p.isEnabled()) info.add(name+" недоступен");
        else try {
            T bridge=factory.create(p);
            info.add(name+" "+p.getPluginMeta().getVersion()+" ✓");
            return bridge;
        } catch(ReflectiveOperationException|RuntimeException|LinkageError err) {
            info.add(name+" несовместим");
            owner.getLogger().log(Level.WARNING,"Не подключён "+name,err);
        }
        return null;
    }
    String status() {return String.join("  •  ",info);}
    private static Field access(Class<?> type,String field) throws ReflectiveOperationException {
        Field f=type.getDeclaredField(field); f.setAccessible(true);return f;
    }
    private static Method method(Class<?> type,String name,Class<?>... types) throws ReflectiveOperationException {
        Method m=type.getDeclaredMethod(name,types);m.setAccessible(true);return m;
    }

    static final class Money implements Treasury.Economy {
        private final Plugin plugin;
        private final Method get,set;
        Money(Plugin p) throws ReflectiveOperationException {
            plugin=p;
            Class<?> type=Class.forName("com.earth2me.essentials.api.Economy",false,p.getClass().getClassLoader());
            get=type.getMethod("getMoneyExact",UUID.class);
            set=type.getMethod("setMoney",UUID.class,BigDecimal.class);
        }
        public BigDecimal balance(UUID account) throws ReflectiveOperationException {
            require(plugin.isEnabled(),"EssentialsX отключён.");
            return (BigDecimal)get.invoke(null,account);
        }
        public void set(UUID account,BigDecimal balance) throws ReflectiveOperationException {
            require(plugin.isEnabled(),"EssentialsX отключён.");
            set.invoke(null,account,balance);
        }
    }
    static final class Phone {
        private final Plugin plugin;
        private final Object sms;
        private final Method send;
        Phone(Plugin p) throws ReflectiveOperationException {
            plugin=p;
            sms=Objects.requireNonNull(access(p.getClass(),"smsManager").get(p));
            send=sms.getClass().getMethod("sendSms",Player.class,String.class,String.class);
        }
        void deliver(Player sender,Player recipient,String text) throws ReflectiveOperationException {
            require(plugin.isEnabled(),"Телефон недоступен.");
            send.invoke(sms,sender,recipient.getName(),"[Страны] "+text+" • /country");
        }
    }
    record Passport(int number,int revision,String name,String citizenship) {}
    static final class Passports {
        private final Plugin plugin;
        private final Object db;
        private final Field records,fields,number,revision;
        private final Method save,copy,full;
        private final int citizenship;
        Passports(Plugin p) throws ReflectiveOperationException {
            plugin=p;
            db=Objects.requireNonNull(access(p.getClass(),"db").get(p));
            Class<?> reg=db.getClass(), doc=Class.forName("rp.Registry$Doc",false,p.getClass().getClassLoader());
            records=access(reg,"all"); fields=access(doc,"data");
            number=access(doc,"number"); revision=access(doc,"revision");
            String[] keys=(String[])access(reg,"KEYS").get(null);
            citizenship=Arrays.asList(keys).indexOf("citizenship");
            if(citizenship<0) throw new NoSuchFieldException("citizenship");
            copy=method(doc,"copy");full=method(doc,"full");save=method(reg,"save",doc,String.class);
        }
        private Object find(UUID id) throws ReflectiveOperationException {
            require(plugin.isEnabled(),"RPDocuments отключён.");
            return ((Map<?,?>)records.get(db)).get(id);
        }
        Passport read(UUID id) throws ReflectiveOperationException {
            Object d=find(id);
            if(d==null) return null;
            return new Passport(number.getInt(d),revision.getInt(d),(String)full.invoke(d),
                ((String[])fields.get(d))[citizenship]);
        }
        void update(UUID owner,Passport previous,String country) throws ReflectiveOperationException {
            require(previous!=null && previous.equals(read(owner)),"Паспорт изменился. Открой его заново.");
            Object original=find(owner);
            Object draft=copy.invoke(original);
            String[] values=(String[])fields.get(draft);
            require(values!=fields.get(original),"Несовместимая версия RPDocuments.");
            values[citizenship]=country;
            save.invoke(db,draft,"ArenaDiplomacy");
        }
    }
}
