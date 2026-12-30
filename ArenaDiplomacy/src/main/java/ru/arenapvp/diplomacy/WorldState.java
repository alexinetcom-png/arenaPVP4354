package ru.arenapvp.diplomacy;

import java.text.Normalizer;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Server-owned state. Mutate only a draft in Store.change, never a menu's snapshot. */
final class WorldState {
    int schema = 1;
    final Map<UUID, Nation> nations = new LinkedHashMap<>();
    final Map<UUID, Offer> offers = new LinkedHashMap<>();
    final Map<String, Treaty> relations = new LinkedHashMap<>();
    Treasury.Payment pending;

    static final class Denied extends RuntimeException {
        Denied(String reason) { super(reason); }
    }
    static void require(boolean ok, String reason) { if (!ok) throw new Denied(reason); }

    static String clean(String s, int max) {
        String value=Normalizer.normalize(s==null?"":s, Normalizer.Form.NFC).strip().replaceAll(" +"," ");
        require(value.length()<=max && !value.matches("(?s).*[§\\p{C}\\p{Zl}\\p{Zp}].*"),
            "Проверь текст. Допустимо до "+max+" символов без кодов цвета и переносов.");
        return value;
    }
    static String name(String raw) {
        String s=clean(raw,32);
        require(s.matches("[\\p{L}][\\p{L}0-9 .’'\\-]{1,31}") && !s.equalsIgnoreCase("Без гражданства"),
            "Название от 2 до 32 символов. Начни с буквы.");
        return s;
    }
    enum Role {
        LEADER("Глава"), MINISTER("Министр иностранных дел"), GENERAL("Генерал"), SOLDIER("Военнослужащий"), CITIZEN("Гражданин");
        final String label;
        Role(String label) { this.label=label; }
    }
    enum Status {
        NEUTRAL("Нейтралитет"), PACT("Пакт о ненападении"), ALLIANCE("Союз"), WAR("Война"), TRUCE("Перемирие");
        final String label;
        Status(String label) { this.label=label; }
    }
    enum Kind {
        INVITE("Приглашение"), APPLY("Заявка на гражданство"), PACT("Пакт о ненападении"),
        ALLIANCE("Союз"), TRUCE("Перемирие"), PEACE("Мирный договор"), EMBASSY("Посольство");
        final String label;
        Kind(String label) { this.label=label; }
        boolean domestic() {return this==INVITE || this==APPLY;}
    }
    record Member(String nick, Role role) {}
    record Profile(String capital, String government, String currency, String flag) {
        static final List<String> FORMS=List.of("Республика","Монархия","Федерация","Империя","Диктатура");
        static final List<String> COLORS=List.of("Бирюза","Рубин","Лазурь","Золото","Изумруд","Аметист","Серебро");
        static Profile of(String capital,String government,String currency,String flag) {
            require(FORMS.contains(government) && COLORS.contains(flag),"Выбери форму правления и флаг.");
            String unit=clean(currency,16);
            return new Profile(clean(capital,32),government,unit.isEmpty()?"монет":unit,flag);
        }
    }
    static final class Nation {
        UUID id=UUID.randomUUID();
        String name;
        UUID leader;
        Profile profile;
        Map<UUID,Member> citizens=new LinkedHashMap<>();
        Map<UUID,String> laws=new LinkedHashMap<>();
        Set<UUID> sanctions=new HashSet<>();
        // Host country -> delegate. An embassy may have no delegate yet.
        Set<UUID> embassies=new HashSet<>();
        Map<UUID,UUID> delegates=new HashMap<>();
        List<String> ledger=new ArrayList<>(), history=new ArrayList<>();
        long funds, tax;
        Map<UUID,String> paid=new HashMap<>();

        boolean leads(UUID p) { return leader.equals(p); }
        boolean diplomat(UUID p) {return leads(p) || citizens.containsKey(p) && citizens.get(p).role()==Role.MINISTER;}
        void chief(UUID p) { require(leads(p),"Только глава государства может это сделать."); }
        Member member(UUID p) {
            Member m=citizens.get(p);
            require(m!=null,"Игрок не состоит в этой стране.");
            return m;
        }
        void note(String text) { log(history,text); }
        void closeEmbassy(UUID host) {embassies.remove(host);delegates.remove(host);}
    }
    static void log(List<String> list,String text) {
        list.addFirst(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM HH:mm"))+"  "+text);
        if(list.size()>50) list.removeLast();
    }
    record Treaty(Status status,String terms) {}
    record Offer(UUID id, Kind kind, UUID from, UUID to, UUID author, UUID player, String nick, String note, long until) {
        boolean expired(long now) {return until<=now;}
        boolean involves(UUID id) {return id.equals(from) || id.equals(to);}
    }
    record Event(UUID recipient, String text, boolean news) {
        Event(UUID recipient,String text) {this(recipient,text,false);}
        static Event done(String text) {return new Event(null,text);}
    }

    Nation nation(UUID id) {
        Nation n=nations.get(id);
        require(n!=null,"Государство больше не существует.");
        return n;
    }
    Nation of(UUID player) {
        for(Nation n:nations.values()) if(n.citizens.containsKey(player)) return n;
        return null;
    }
    Nation own(UUID p) {
        Nation n=of(p);
        require(n!=null,"У тебя пока нет гражданства.");
        return n;
    }
    static String pair(UUID a, UUID b) {
        require(!a.equals(b),"Выбери другую страну.");
        return a.compareTo(b)<0?a+"/"+b:b+"/"+a;
    }
    Treaty relation(UUID a, UUID b) {return relations.getOrDefault(pair(a,b),new Treaty(Status.NEUTRAL,""));}
    boolean blocked(Nation a,Nation b) {return a.sanctions.contains(b.id)||b.sanctions.contains(a.id);}
    private void join(Nation n, UUID player, String nick, Role role) {
        require(of(player)==null,"Игрок уже имеет гражданство.");
        n.citizens.put(player,new Member(nick,role));
        offers.values().removeIf(o->player.equals(o.player()));
        n.note(nick+" получил гражданство.");
    }
    Event create(UUID actor, String nick, String raw, Profile profile) {
        String name=name(raw);
        require(nations.values().stream().noneMatch(n->n.name.equalsIgnoreCase(name)),"Это название уже занято.");
        Nation n=new Nation();
        n.name=name; n.leader=actor; n.profile=profile;
        join(n,actor,nick,Role.LEADER);
        nations.put(n.id,n);
        return Event.done("Основано государство «"+name+"». Ты глава страны.");
    }
    Event appoint(UUID actor,UUID who, Role role) {
        Nation n=own(actor); n.chief(actor);
        require(!n.leads(who),"Для смены главы выбери другого гражданина.");
        String nick=n.member(who).nick();
        if(role==Role.LEADER) {
            n.citizens.put(actor,new Member(n.member(actor).nick(),Role.CITIZEN));
            n.leader=who;
            offers.values().removeIf(o->n.id.equals(o.from()));
        }
        n.citizens.put(who,new Member(nick,role));
        if(!n.diplomat(who)) offers.values().removeIf(o->o.author().equals(who));
        String text=n.name+" • "+nick+" — "+role.label;
        n.note(text);
        return new Event(who,text);
    }
    Event leave(UUID actor, UUID who) {
        Nation n=own(actor);
        if(!actor.equals(who)) n.chief(actor);
        require(!n.leads(who),"Сначала передай полномочия главы.");
        Member m=n.member(who);
        n.citizens.remove(who);
        n.delegates.values().removeIf(who::equals);
        offers.values().removeIf(o->o.author().equals(who));
        String text=m.nick()+" больше не гражданин страны «"+n.name+"».";
        n.note(text);
        return new Event(actor.equals(who)?n.leader:who,text);
    }
    Event dissolve(UUID actor) {
        Nation n=own(actor); n.chief(actor);
        require(n.citizens.size()==1 && n.funds==0,"Выйти должны все остальные граждане, казна должна быть пустой.");
        require(pending==null || !pending.country().equals(n.id),"Сначала проверь незавершённый платёж.");
        for(Nation b:nations.values()) if(b!=n) {
            Status s=relation(n.id,b.id).status();
            require(s!=Status.WAR && s!=Status.TRUCE,"Сначала заключи мир.");
            relations.remove(pair(n.id,b.id)); b.sanctions.remove(n.id); b.closeEmbassy(n.id);
        }
        offers.values().removeIf(o->o.involves(n.id));
        nations.remove(n.id);
        return Event.done("Государство «"+n.name+"» распущено.");
    }

    Event citizenship(UUID actor,UUID country,UUID who,String nick,boolean invite,long until) {
        Nation n=nation(country);
        require(invite?n.diplomat(actor):actor.equals(who),"Нет полномочий.");
        require(of(who)==null,"У игрока уже есть гражданство.");
        require(offers.values().stream().noneMatch(o->who.equals(o.player())&&o.involves(n.id)),"Заявка или приглашение уже есть.");
        Offer o=new Offer(UUID.randomUUID(),invite?Kind.INVITE:Kind.APPLY,invite?n.id:null,invite?null:n.id,
            actor,who,nick,"",until);
        offers.put(o.id(),o);
        return new Event(invite?who:n.leader,invite?"Приглашение в «"+n.name+"» для "+nick:"Заявка в «"+n.name+"» от "+nick);
    }
    boolean possible(Nation a,Nation b,Kind kind) {
        Status s=relation(a.id,b.id).status();
        return switch(kind) {
            case ALLIANCE -> !blocked(a,b) && (s==Status.NEUTRAL || s==Status.PACT);
            case PACT -> !blocked(a,b) && s==Status.NEUTRAL;
            case TRUCE -> s==Status.WAR;
            case PEACE -> s==Status.WAR || s==Status.TRUCE;
            case EMBASSY -> !blocked(a,b) && s!=Status.WAR && !a.embassies.contains(b.id);
            default -> false;
        };
    }
    Event propose(UUID actor,UUID to,Kind k,String note,long until) {
        Nation a=own(actor), b=nation(to);
        require(a.diplomat(actor) || actor.equals(a.delegates.get(to)),"Нет полномочий для переговоров.");
        require(possible(a,b,k),"Отношения изменились. Обнови меню.");
        require(offers.values().stream().noneMatch(o->o.kind()==k && o.involves(a.id) && o.involves(to)
            && (k!=Kind.EMBASSY || a.id.equals(o.from()))),"Предложение уже есть. Проверь входящие.");
        Offer o=new Offer(UUID.randomUUID(),k,a.id,to,actor,null,"",clean(note,160),until);
        offers.put(o.id(),o);
        a.note("Отправлено • "+k.label+" → "+b.name);
        return new Event(b.leader,a.name+" → "+b.name+" • "+k.label);
    }
    boolean incoming(Offer o, UUID actor) {
        if(o.kind()==Kind.INVITE) return actor.equals(o.player());
        Nation n=nation(o.to());
        return o.kind()==Kind.APPLY?n.diplomat(actor):n.leads(actor);
    }
    boolean outgoing(Offer o,UUID actor) {
        return actor.equals(o.author()) || o.from()!=null && nation(o.from()).leads(actor);
    }
    Event decide(UUID actor,UUID key,boolean accept,boolean cancel,long now) {
        Offer o=offers.get(key);
        require(o!=null && !o.expired(now),"Предложение устарело или ответ уже дан.");
        require(cancel?outgoing(o,actor):incoming(o,actor),"Нет права отвечать на это предложение.");
        offers.remove(key);
        Kind k=o.kind();
        UUID dest=cancel?(k==Kind.INVITE?o.player():nation(o.to()).leader):o.author();
        if(k.domestic()) {
            Nation n=nation(k==Kind.INVITE?o.from():o.to());
            if(accept && !cancel) join(n,o.player(),o.nick(),Role.CITIZEN);
            return new Event(dest,n.name+" • "+o.nick()+" • "+(cancel?"отозвано":accept?"гражданство получено":"отклонено"));
        }
        Nation a=nation(o.from()), b=nation(o.to());
        String title=a.name+" и "+b.name+" • "+k.label;
        if(!accept || cancel) return shared(a,b,dest,title+(cancel?" • отозвано":" • отказ"),false);
        require(possible(a,b,k),"Предложение больше не действует.");
        if(k==Kind.EMBASSY) a.embassies.add(b.id);
        else changeRelation(a,b,switch(k) {
            case ALLIANCE -> Status.ALLIANCE;
            case PACT -> Status.PACT;
            case TRUCE -> Status.TRUCE;
            case PEACE -> Status.NEUTRAL;
            default -> throw new IllegalStateException();
        },o.note());
        return shared(a,b,dest,title+" • принято"+(o.note().isEmpty()?"":" • "+o.note()),k==Kind.TRUCE || k==Kind.PEACE);
    }
    private Event shared(Nation a,Nation b,UUID to,String text,boolean news) {
        a.note(text); b.note(text);
        return new Event(to,text,news);
    }
    private void changeRelation(Nation a,Nation b,Status s,String note) {
        relations.put(pair(a.id,b.id),new Treaty(s,note));
        offers.values().removeIf(o->o.involves(a.id) && o.involves(b.id)
            && (s==Status.WAR || o.kind()!=Kind.EMBASSY));
        if(s==Status.WAR) {a.closeEmbassy(b.id);b.closeEmbassy(a.id);}
    }
    Event unilateral(UUID actor, UUID other, Status expected, Status next) {
        Nation a=own(actor), b=nation(other); a.chief(actor);
        require(relation(a.id,other).status()==expected,"Статус изменился. Открой карточку заново.");
        boolean war=next==Status.WAR;
        require(war?(expected==Status.NEUTRAL || expected==Status.TRUCE):
            next==Status.NEUTRAL && (expected==Status.ALLIANCE||expected==Status.PACT),"Сначала измени договор.");
        changeRelation(a,b,next,"");
        return shared(a,b,b.leader,(war?"Объявлена война • ":"Договор расторгнут • ")+a.name+" → "+b.name,war);
    }
    Event sanction(UUID actor,UUID other,boolean enable) {
        Nation a=own(actor),b=nation(other); a.chief(actor);
        require(!enable || relation(a.id,other).status()!=Status.ALLIANCE,"Сначала расторгни союз.");
        require(a.sanctions.contains(other)!=enable,"Решение уже принято.");
        if(enable) {
            a.sanctions.add(other);
            offers.values().removeIf(o->o.involves(a.id)&&o.involves(other)&&!possible(a,b,o.kind()));
        } else a.sanctions.remove(other);
        return shared(a,b,b.leader,a.name+(enable?" вводит санкции • ":" снимает санкции • ")+b.name,false);
    }
    Event embassy(UUID actor,UUID owner,UUID host,UUID who) {
        Nation a=nation(owner),b=nation(host);
        require(a.embassies.contains(host),"Посольство уже закрыто.");
        if(who==null) {
            require(a.leads(actor)||b.leads(actor),"Нет полномочий.");
            a.closeEmbassy(host);
            offers.values().removeIf(o->owner.equals(o.from()) && host.equals(o.to()) && !a.diplomat(o.author()));
            return shared(a,b,a.leads(actor)?b.leader:a.leader,"Закрыто посольство • "+a.name+" → "+b.name,false);
        }
        a.chief(actor);
        String nick=a.member(who).nick();
        a.delegates.put(host,who);
        offers.values().removeIf(o->owner.equals(o.from()) && host.equals(o.to()) && !a.diplomat(o.author()) && !o.author().equals(who));
        return shared(a,b,who,"Посол • "+nick+" • "+a.name+" → "+b.name,false);
    }
}
