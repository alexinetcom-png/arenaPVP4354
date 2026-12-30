package ru.arenapvp.diplomacy;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.*;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput.OptionEntry;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.*;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static ru.arenapvp.diplomacy.WorldState.*;
import static ru.arenapvp.diplomacy.Treasury.*;

final class Menu {
    interface Task {void run() throws Exception;}
    private final ArenaDiplomacy plugin;
    private final Player p;
    private final UUID me;
    private final Map<String,Task> buttons=new HashMap<>();
    private DialogResponseView response;
    private long expires;
    private UUID country;
    private Role role;
    private static final TextColor SKY=TextColor.color(0x89e1ff), MINT=TextColor.color(0x79f5c2),
        SUN=TextColor.color(0xffd686), PALE=TextColor.color(0xc5cddb), WARN=TextColor.color(0xff9085);
    private static final int[] FLAG={0x39d9c7,0xf2576b,0x52a4ff,0xffc15e,0x45ce6e,0xc393ff,0xdbe1e6};

    Menu(ArenaDiplomacy plugin,Player p) {this.plugin=plugin;this.p=p;this.me=p.getUniqueId();}
    private WorldState s() {return plugin.store.read();}
    private Nation own() {return s().own(me);}
    private static String shortText(String s,int max) {
        return s.codePointCount(0,s.length())<=max?s:s.substring(0,s.offsetByCodePoints(0,max-1))+"…";
    }
    private static TextColor color(Nation n) {
        return TextColor.color(FLAG[Math.max(0,Profile.COLORS.indexOf(n.profile.flag()))]);
    }
    private static Component flag(Nation n) {
        return Component.text("▌",color(n)).append(Component.text("▌",WHITE))
            .append(Component.text("▌  ",color(n))).append(Component.text(n.name,WHITE,TextDecoration.BOLD));
    }
    private String value(String key) {
        String text=response==null?null:response.getText(key);
        return text==null?"":text;
    }
    boolean has(String key) {return buttons.containsKey(key);}
    void execute(String key,DialogResponseView data) throws Exception {
        Task task=buttons.get(key);
        buttons.clear();
        if(key.endsWith("/exit")) {task.run();return;}
        Nation n=s().of(me);
        require(System.nanoTime()-expires<0 && Objects.equals(country,n==null?null:n.id)
            && role==(n==null?null:n.member(me).role()),"Меню устарело. Открой раздел заново.");
        response=data;
        try {task.run();} finally {response=null;}
    }
    private final class Page {
        final String prefix="screen/"+UUID.randomUUID()+"/";
        final List<ActionButton> actions=new ArrayList<>();
        final List<DialogBody> body=new ArrayList<>();
        final List<DialogInput> inputs=new ArrayList<>();
        final Component title;
        int columns=2;
        Page(String name) {
            title=Component.text("◆  ",SUN).append(Component.text(name,WHITE,TextDecoration.BOLD));
        }
        Page line(String text, TextColor color) {return line(Component.text(text,color));}
        Page line(Component text) {body.add(DialogBody.plainMessage(text,300));return this;}
        Page field(String key,String label,String initial,int max) {
            inputs.add(DialogInput.text(key,284,Component.text(label,PALE),true,initial,max,null));
            return this;
        }
        Page select(String key,String label,List<String> options,String initial) {
            var entries=options.stream().map(t->OptionEntry.create(t,Component.text(t,WHITE),t.equals(initial))).toList();
            inputs.add(DialogInput.singleOption(key,284,entries,Component.text(label,PALE),true));
            return this;
        }
        private ActionButton button(String id,String text,TextColor color,String tip,int width,Task action) {
            String key=prefix+id;
            if(buttons.putIfAbsent(key,action)!=null) throw new IllegalStateException("Дублирование кнопки "+id);
            return ActionButton.create(Component.text(shortText(text,width>160?42:21),color),Component.text(tip),width,
                DialogAction.customClick(Key.key("arenadiplomacy",key),null));
        }
        Page add(String id,String text,TextColor color,String tip,Task action) {
            actions.add(button(id,text,color,tip,columns==1?280:140,action));
            return this;
        }
        Page add(String id,String text,TextColor color,Task action) {return add(id,text,color,text,action);}
        void show() {
            if(actions.isEmpty()) add("home","В главное меню",SKY,()->home(null));
            var exit=button("exit","Закрыть   [Esc]",GRAY,"Вернуться в игру",140,p::closeDialog);
            var base=DialogBase.builder(title).pause(false).canCloseWithEscape(true)
                .afterAction(DialogBase.DialogAfterAction.NONE).body(body).inputs(inputs).build();
            var dialog=Dialog.create(factory->factory.empty().base(base).type(DialogType.multiAction(actions,exit,columns)));
            Nation n=s().of(me);
            country=n==null?null:n.id;
            role=n==null?null:n.member(me).role();
            expires=System.nanoTime()+180_000_000_000L;
            plugin.menus.put(me,Menu.this);
            p.showDialog(dialog);
        }
        void back(Task action) {add("back","← Назад",PALE,action);show();}
        void main() {back(()->home(null));}
        void pages(int page, int total, int size, IntConsumer change) {
            if(total<=size) return;
            line((page+1)+" / "+((total+size-1)/size),GRAY);
            if(page>0) add("prev","← Ранее",SKY,()->change.accept(page-1));
            if((page+1)*size<total) add("next","Далее →",SKY,()->change.accept(page+1));
        }
    }
    void error(String text) {
        buttons.clear();
        new Page("Действие недоступно").line(text,WARN).main();
    }
    private void confirm(String caption,String message,Task action,Task back) {
        new Page(caption).line(message,WHITE).add("yes","Подтвердить",SUN,action).add("no","Отмена",PALE,back).show();
    }
    private void done(Event event) {
        plugin.notify(p,event);
        if(!event.news() || !plugin.getConfig().getBoolean("public-news",true))
            p.sendMessage(ArenaDiplomacy.message(event.text()));
        home(event.text());
    }
    private void save(Function<WorldState,Event> fn) throws Exception {done(plugin.store.change(fn));}
    private void offer(Function<WorldState,Event> fn) throws Exception {done(plugin.offer(me,fn));}
    private static <T> List<T> slice(List<T> list,int page,int size) {
        int start=Math.min(page*size,list.size());
        return list.subList(start,Math.min(start+size,list.size()));
    }
    void home(String notice) {
        Nation n=s().of(me);
        Page page=new Page("Государства");
        if(notice!=null) page.line(notice,MINT);
        if(n==null) {
            if(s().nations.isEmpty()) page.line(p.hasPermission(ArenaDiplomacy.CREATE)
                ?"Основать первую страну можно прямо здесь.":"Пока нет государств. Попроси администратора основать страну.",PALE);
            else page.line("Выбери страну и подай заявку. Приглашения появятся во входящих.",PALE);
            if(p.hasPermission(ArenaDiplomacy.CREATE))
                page.add("create","Основать страну",SUN,()->profile(""));
        } else {
            page.line(flag(n)).line(n.member(me).role().label+"   •   Граждан "+n.citizens.size()+"   •   "+n.profile.government(),PALE);
        }
        int count=plugin.incoming(me);
        page.add("countries",n==null?"Список стран":"Дипломатия",SKY,()->countries(0))
            .add("inbox","Входящие  "+count,count>0?SUN:WHITE,()->mail(false,0))
            .add("passport","Мой паспорт",WHITE,this::passport);
        if(n!=null) {
            page.add("people","Граждане и роли",SKY,()->members(0,null))
                .add("bank","Казна",MINT,this::bank)
                .add("laws","Законы",WHITE,()->laws(n.id,0))
                .add("history","Хроника",WHITE,()->history(false,0))
                .add("country","Моя страна",color(n),this::country);
            if(n.diplomat(me)) page.add("invite","Пригласить",MINT,this::inviteForm);
            if(n.leads(me)) page.add("settings","Управление",SUN,()->profile(null));
        }
        page.show();
    }
    void profile(String seed) {
        boolean create=seed!=null;
        if(create) require(p.hasPermission(ArenaDiplomacy.CREATE) && s().of(me)==null,"Создать страну может основатель без гражданства.");
        else own().chief(me);
        Profile old=create?Profile.of("","Республика","монет","Бирюза"):own().profile;
        Page page=new Page(create?"Основание страны":"Управление");
        if(create) page.field("name","Название",clean(seed,32),32);
        page.field("capital","Столица",old.capital(),32)
            .select("government","Правление",Profile.FORMS,old.government())
            .select("flag","Флаг",Profile.COLORS,old.flag())
            .field("currency","Валюта",old.currency(),16)
            .line("Название валюты используется в меню. Курс к EssentialsX равен 1 к 1.",PALE)
            .add("save",create?"Основать":"Сохранить",MINT,()->{
                Profile profile=Profile.of(value("capital"),value("government"),value("currency"),value("flag"));
                if(create) {
                    require(p.hasPermission(ArenaDiplomacy.CREATE),"Нет права на создание.");
                    save(w->w.create(me,p.getName(),value("name"),profile));
                } else save(w->{
                    Nation n=w.own(me);n.chief(me);n.profile=profile;
                    return Event.done("Параметры государства обновлены.");
                });
            }).main();
    }
    private Page info(Nation n) {
        return new Page("Государство").line(flag(n)).line(n.profile.government()+"   •   "+n.citizens.size()+" чел.",PALE)
            .line("Глава • "+n.member(n.leader).nick(),WHITE)
            .line("Столица • "+(n.profile.capital().isBlank()?"не указана":n.profile.capital()),PALE)
            .line("Валюта • "+n.profile.currency(),PALE);
    }
    private void country() {
        Nation n=own();
        Page page=info(n);
        if(n.leads(me)) {
            page.add("edit","Изменить",SUN,()->profile(null));
            page.add("dissolve","Распустить",WARN,()->confirm("Роспуск","Удалить страну «"+n.name+"» и её договоры? Действие необратимо.",
                ()->save(w->w.dissolve(me)),this::country));
        } else page.add("leave","Выйти из страны",WARN,()->confirm("Выход","Отказаться от гражданства «"+n.name+"»? В паспорте это меняется отдельно.",
            ()->save(w->w.leave(me,me)),this::country));
        page.main();
    }
    void passport() throws Exception {
        Nation n=s().of(me);
        Page page=new Page("Мой паспорт");
        if(n==null) page.line("В реестре стран ты без гражданства.",PALE);
        else page.line(flag(n)).line(n.member(me).role().label,SKY);
        var docs=plugin.hooks.documents;
        if(docs==null) page.line("RPDocuments недоступен.",WARN);
        else {
            var doc=docs.read(me);
            if(doc==null) page.line("Паспорт ещё не выдан. Запроси его в RPDocuments через /passport.",PALE);
            else {
                String wanted=n==null?"Без гражданства":n.name;
                page.line(doc.name()+"   •   № "+doc.number(),WHITE).line("В паспорте • "+doc.citizenship(),SUN);
                if(doc.citizenship().equals(wanted)) page.line("Гражданство совпадает.",MINT);
                else if(plugin.getConfig().getBoolean("passport-write",true)) {
                    page.add("sync","Изменить паспорт",SUN,()->confirm("Запись в паспорт",
                        "Гражданство в RPDocuments изменится с «"+doc.citizenship()+"» на «"+wanted+"». Остальные поля сохранятся.",
                        ()->{
                            require(plugin.hooks.documents==docs && plugin.getConfig().getBoolean("passport-write",true),"Запись отключена.");
                            docs.update(me,doc,wanted);
                            done(Event.done("Паспорт обновлён • "+wanted));
                        },this::passport));
                } else page.line("Обратись в паспортную службу.",PALE);
            }
        }
        page.main();
    }
    void inviteForm() {
        require(own().diplomat(me),"Приглашает глава или министр.");
        new Page("Приглашение").field("nick","Ник в сети","",16)
            .add("send","Пригласить",MINT,()->invite(value("nick"))).main();
    }
    void invite(String nick) throws Exception {
        Player target=Bukkit.getPlayerExact(clean(nick,16));
        require(target!=null && p.canSee(target),"Игрок не в сети.");
        offer(w->w.citizenship(me,w.own(me).id,target.getUniqueId(),target.getName(),true,plugin.expires()));
    }
    private void members(int index,UUID host) {
        Nation n=own();
        var all=new ArrayList<>(n.citizens.entrySet());
        all.sort(Comparator.comparing(e->e.getValue().role()));
        Page page=new Page(host==null?"Граждане":"Назначить посла");
        page.columns=1;
        if(host!=null) page.line("Посольство в стране «"+s().nation(host).name+"»",PALE);
        for(var e:slice(all,index,6)) {
            UUID id=e.getKey();
            Member m=e.getValue();
            String label=m.nick()+"  •  "+m.role().label;
            page.add("person/"+id,label,n.leads(id)?SUN:WHITE,()->{
                if(host==null) person(id);
                else confirm("Назначение",m.nick()+" будет представлять страну в переговорах с «"+s().nation(host).name+"».",
                    ()->save(w->w.embassy(me,n.id,host,id)),()->members(index,host));
            });
        }
        page.pages(index,all.size(),6,i->members(i,host));
        if(host==null) page.main(); else page.back(()->foreign(host));
    }
    private void person(UUID id) throws Exception {
        Nation n=own(); Member m=n.member(id);
        Page page=new Page(m.nick()).line(m.role().label,SUN);
        if(plugin.hooks.documents!=null) {
            var doc=plugin.hooks.documents.read(id);
            if(doc!=null) page.line(doc.name(),PALE);
        }
        for(var e:n.delegates.entrySet()) if(e.getValue().equals(id))
            page.line("Посол • "+s().nation(e.getKey()).name,SKY);
        if(n.leads(me)) {
            if(!me.equals(id)) {
                for(Role role:Role.values()) if(role!=m.role()) {
                    String label=role==Role.LEADER?"Передать власть":role==Role.MINISTER?"Глава МИД":role.label;
                    String explanation=role==Role.LEADER?"Ты станешь обычным гражданином. ":"";
                    page.add("role/"+role.ordinal(),label,role==Role.LEADER?WARN:SKY,()->confirm("Назначение",
                        explanation+m.nick()+" → "+role.label,()->save(w->w.appoint(me,id,role)),()->person(id)));
                }
                page.add("expel","Исключить",WARN,()->confirm("Исключение","Лишить гражданства игрока "+m.nick()+"?",
                    ()->save(w->w.leave(me,id)),()->person(id)));
            }
            if(plugin.hooks.economy!=null) page.add("pay","Выплатить",MINT,()->money(Flow.PAYOUT,id));
        }
        page.back(()->members(0,null));
    }
    private void laws(UUID country,int index) {
        Nation n=s().nation(country);
        Page page=new Page("Законы").line(flag(n));
        var all=new ArrayList<>(n.laws.entrySet());
        if(all.isEmpty()) page.line("Опубликованных законов пока нет.",PALE);
        int start=index*4;
        for(var e:slice(all,index,4)) {
            int number=++start;
            page.line(number+". "+e.getValue(),WHITE);
            if(n.leads(me)) page.add("delete/"+e.getKey(),"Отменить № "+number,WARN,()->confirm("Отмена закона",e.getValue(),
                ()->save(w->{
                    Nation a=w.own(me);a.chief(me);
                    require(a.laws.remove(e.getKey())!=null,"Закон уже отменён.");
                    a.note("Отменён закон • "+e.getValue());
                    return Event.done("Закон отменён.");
                }),()->laws(country,index)));
        }
        page.pages(index,all.size(),4,i->laws(country,i));
        if(n.leads(me)) page.add("new","Новый закон",MINT,()->new Page("Новый закон")
            .field("law","Текст","",160)
            .add("publish","Опубликовать",MINT,()->save(w->{
                Nation a=w.own(me);a.chief(me);String law=clean(value("law"),160);
                require(!law.isEmpty() && a.laws.size()<64,"Нужен текст. В стране может быть до 64 законов.");
                a.laws.put(UUID.randomUUID(),law);a.note("Закон • "+law);
                return Event.done("Закон опубликован.");
            })).back(()->laws(country,index)));
        if(n==s().of(me)) page.main();else page.back(()->foreign(country));
    }
    private void history(boolean ledger,int index) {
        var all=ledger?own().ledger:own().history;
        Page page=new Page(ledger?"Операции казны":"Хроника страны");
        if(all.isEmpty()) page.line("Пока нет записей.",PALE);
        for(String line:slice(all,index,5)) page.line(line,WHITE);
        page.pages(index,all.size(),5,i->history(ledger,i));
        if(ledger) page.back(this::bank); else page.main();
    }
    private void countries(int index) {
        Nation a=s().of(me);
        List<Nation> all=s().nations.values().stream().filter(n->n!=a)
            .sorted(Comparator.comparing(n->n.name)).toList();
        Page page=new Page("Государства мира");
        page.columns=1;
        if(all.isEmpty()) page.line("Других государств пока нет.",PALE);
        for(Nation b:slice(all,index,6)) {
            String label=b.name+(a==null?"":" • "+s().relation(a.id,b.id).status().label);
            page.add("view/"+b.id,label,color(b),"Глава • "+b.member(b.leader).nick()+"   |   "+label,()->foreign(b.id));
        }
        page.pages(index,all.size(),6,this::countries);
        page.main();
    }
    private void foreign(UUID id) {
        Nation a=s().of(me), b=s().nation(id);
        Page page=info(b).add("laws","Законы",WHITE,()->laws(id,0));
        if(a==null) {
            page.add("apply","Подать заявку",MINT,()->offer(w->w.citizenship(me,id,me,p.getName(),false,plugin.expires())));
        } else {
            Treaty treaty=s().relation(a.id,id);
            Status status=treaty.status();
            page.line(status.label,status==Status.WAR?WARN:MINT);
            if(!treaty.terms().isEmpty()) page.line("Условия • "+treaty.terms(),PALE);
            if(a.sanctions.contains(id)) page.line("Ваша страна ввела санкции",WARN);
            if(b.sanctions.contains(a.id)) page.line("Против вас введены санкции",WARN);
            if(a.embassies.contains(id)) {
                UUID rep=a.delegates.get(id);
                page.line("Наше посольство • "+(rep==null?"нет посла":a.member(rep).nick()),SKY);
            }
            if(b.embassies.contains(a.id)) page.line("В стране есть посольство «"+b.name+"»",SKY);
            if(a.diplomat(me)||me.equals(a.delegates.get(id))) {
                for(Kind kind:Kind.values()) if(s().possible(a,b,kind)) {
                    String title=kind==Kind.PACT?"Ненападение":kind.label;
                    page.add("offer/"+kind.name().toLowerCase(Locale.ROOT),title,SKY,"Предложить • "+kind.label,()->propose(id,kind));
                }
            }
            if(a.leads(me)) {
                if(status==Status.ALLIANCE || status==Status.PACT)
                    page.add("break","Расторгнуть",WARN,()->confirm("Расторжение",treaty.status().label+" • "+b.name,
                        ()->save(w->w.unilateral(me,id,status,Status.NEUTRAL)),()->foreign(id)));
                if(status==Status.NEUTRAL || status==Status.TRUCE)
                    page.add("war",status==Status.TRUCE?"Возобновить войну":"Объявить войну",WARN,()->confirm("Объявление войны",
                        a.name+" → "+b.name+". Посольства закроются, переводы будут заблокированы.",
                        ()->save(w->w.unilateral(me,id,status,Status.WAR)),()->foreign(id)));
                if(status!=Status.ALLIANCE) {
                    boolean enable=!a.sanctions.contains(id);
                    String label=enable?"Ввести санкции":"Снять санкции";
                    page.add("sanctions",label,SUN,()->confirm(label,b.name+". Санкции блокируют переводы казны, новые союзы, пакты и посольства.",
                        ()->save(w->w.sanction(me,id,enable)),()->foreign(id)));
                }
                if(!s().blocked(a,b) && status!=Status.WAR)
                    page.add("aid","Перевод казне",MINT,()->money(Flow.AID,id));
                if(a.embassies.contains(id)) {
                    page.add("ambassador","Назначить посла",SKY,()->members(0,id));
                    page.add("recall","Отозвать миссию",WARN,()->closeEmbassy(a,b,id));
                }
                if(b.embassies.contains(a.id))
                    page.add("closemission","Закрыть посольство",WARN,()->closeEmbassy(b,a,id));
            }
        }
        page.back(()->countries(0));
    }
    private void closeEmbassy(Nation owner,Nation host,UUID id) {
        confirm("Закрытие посольства",owner.name+" → "+host.name,
            ()->save(w->w.embassy(me,owner.id,host.id,null)),()->foreign(id));
    }
    private void propose(UUID to,Kind k) {
        new Page(k.label).line(flag(s().nation(to))).line("Условия для РП. Списание денег и передача имущества не происходят.",PALE)
            .field("terms","Условия, если нужны","",160)
            .add("send","Предложить",MINT,()->offer(w->w.propose(me,to,k,value("terms"),plugin.expires())))
            .back(()->foreign(to));
    }
    private String parties(Offer o) {
        String from=o.from()==null?o.nick():s().nation(o.from()).name;
        String to=o.to()==null?o.nick():s().nation(o.to()).name;
        return from+" → "+to;
    }
    void mail(boolean out,int index) {
        long now=System.currentTimeMillis();
        List<Offer> all=s().offers.values().stream().filter(o->!o.expired(now) && (out?s().outgoing(o,me):s().incoming(o,me))).toList().reversed();
        Page page=new Page(out?"Исходящие":"Входящие");
        page.columns=1;
        if(all.isEmpty()) page.line("Активных предложений нет.",PALE);
        for(Offer o:slice(all,index,6)) {
            String label=o.kind().label+"  •  "+parties(o);
            page.add("read/"+o.id(),label,SKY,()->read(o.id(),out));
        }
        page.pages(index,all.size(),6,i->mail(out,i));
        page.add("switch",out?"Входящие":"Исходящие",SUN,()->mail(!out,0));
        page.main();
    }
    private void read(UUID id,boolean out) {
        Offer o=s().offers.get(id);
        require(o!=null && !o.expired(System.currentTimeMillis()),"Предложение уже закрыто.");
        Page page=new Page(o.kind().label).line(parties(o),SUN);
        if(!o.note().isEmpty()) page.line(o.note(),WHITE);
        if(o.kind().domestic()) page.line("Паспорт обновляется отдельно в меню «Мой паспорт».",PALE);
        page.line("До "+DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(o.until()))+" по времени сервера",GRAY);
        if(out) page.add("cancel","Отозвать",WARN,()->save(w->w.decide(me,id,false,true,System.currentTimeMillis())));
        else page.add("accept","Принять",MINT,()->save(w->w.decide(me,id,true,false,System.currentTimeMillis())))
            .add("reject","Отклонить",WARN,()->save(w->w.decide(me,id,false,false,System.currentTimeMillis())));
        page.back(()->mail(out,0));
    }
    void bank() throws Exception {
        Nation n=own();
        Page page=new Page("Казна").line(flag(n)).line(fmt(n.funds)+" "+n.profile.currency(),MINT);
        if(n.tax>0) page.line("Налог в день • "+fmt(n.tax)+"   /   "+(LocalDate.now().toString().equals(n.paid.get(me))?"уплачен":"вручную"),SUN);
        if(s().pending!=null) page.line("Операции приостановлены до сверки администратором.",WARN);
        else if(plugin.hooks.economy==null) page.line("Личные переводы требуют EssentialsX.",WARN);
        else {
            page.line("Личный счёт • "+plugin.hooks.economy.balance(me).stripTrailingZeros().toPlainString(),PALE);
            page.add("deposit","Внести в казну",MINT,()->money(Flow.DEPOSIT,me));
            if(n.leads(me)) page.add("withdraw","Снять себе",SUN,()->money(Flow.PAYOUT,me));
            if(n.tax>0 && !LocalDate.now().toString().equals(n.paid.get(me)))
                page.add("tax","Уплатить налог",SUN,()->verifyPayment(Flow.TAX,me,n.tax));
        }
        if(n.leads(me)) {
            page.add("rate","Размер налога",SKY,()->new Page("Налог").line("Гражданин сам подтверждает уплату. Ноль отключает сбор.",PALE)
                .field("amount","За день",fmt(n.tax),14)
                .add("save","Сохранить",MINT,()->save(w->{
                    Nation next=w.own(me);next.chief(me);
                    next.tax=amount(value("amount"),plugin.limit(),true);
                    next.note("Налог в день • "+fmt(next.tax));
                    return Event.done("Налог в день • "+fmt(next.tax));
                })).back(this::bank));
            page.line("Выплаты другим игрокам доступны в разделе «Граждане и роли».",GRAY);
        }
        page.add("ledger","Операции",WHITE,()->history(true,0)).main();
    }
    private void money(Flow type,UUID target) {
        Nation n=own();
        String account=type==Flow.AID?s().nation(target).name:n.member(target).nick();
        new Page(type.label).line(account,SKY)
            .line("В казне • "+fmt(n.funds)+" "+n.profile.currency(),MINT)
            .field("amount","Сумма","",14)
            .add("review","Проверить",SUN,()->verifyPayment(type,target,amount(value("amount"),plugin.limit(),false)))
            .back(()->{if(type==Flow.AID) foreign(target);else bank();});
    }
    private void verifyPayment(Flow type,UUID target,long cents) {
        Nation n=own();
        String wallet="Казна «"+n.name+"»";
        String route=type==Flow.AID?wallet+" → "+s().nation(target).name:
            type==Flow.PAYOUT?wallet+" → "+n.member(target).nick():p.getName()+" → "+wallet;
        require(cents>0 && cents<=plugin.limit()*100,"Сумма превышает лимит.");
        confirm("Подтверждение платежа",route+"\n"+fmt(cents)+" "+n.profile.currency(),()->{
            if(type==Flow.AID) save(w->Treasury.aid(w,me,target,cents));
            else {
                require(Bukkit.getPlayer(target)!=null,"Для выплаты игрок должен быть в сети.");
                done(plugin.treasury.pay(me,target,type,cents));
            }
        },this::bank);
    }
}
