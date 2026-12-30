package ru.arenapvp.diplomacy;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import static ru.arenapvp.diplomacy.WorldState.*;

final class Treasury {
    interface Economy {
        BigDecimal balance(UUID account) throws Exception;
        void set(UUID account, BigDecimal balance) throws Exception;
    }
    enum Flow {
        DEPOSIT("Взнос"), PAYOUT("Выплата"), TAX("Налог"), AID("Перевод казне");
        final String label;
        Flow(String label) {this.label=label;}
    }
    record Payment(UUID id,UUID country,UUID account,long delta,BigDecimal before,BigDecimal after,
                   Flow type,String day,String description) {}
    static String fmt(long cents) {return BigDecimal.valueOf(cents,2).stripTrailingZeros().toPlainString();}
    static long amount(String input,long limit,boolean zero) {
        String s=input==null?"":input.strip().replace(',','.');
        require(s.matches("[0-9]{1,10}(\\.[0-9]{1,2})?"),"Введи сумму с точностью до двух знаков.");
        long cents=new BigDecimal(s).movePointRight(2).longValueExact();
        require(cents<=(limit*100) && (zero || cents>0),"Проверь сумму. Максимум за раз — "+limit+".");
        return cents;
    }
    private static long plus(long current,long delta) {
        require(delta>=-current && delta<=Long.MAX_VALUE-current,"Недостаточно денег в казне или превышен лимит.");
        return current+delta;
    }
    static Event aid(WorldState s,UUID actor, UUID other,long amount) {
        Nation a=s.own(actor), b=s.nation(other); a.chief(actor);
        require(amount>0 && s.pending==null,"Проверь сумму и статус платежей.");
        require(!s.blocked(a,b) && s.relation(a.id,b.id).status()!=Status.WAR,"Война или санкции блокируют перевод.");
        a.funds=plus(a.funds,-amount); b.funds=plus(b.funds,amount);
        String text=a.name+" → "+b.name+" • "+fmt(amount);
        log(a.ledger,"− "+text); log(b.ledger,"+ "+text);
        return new Event(b.leader,"Перевод • "+text);
    }
    private final Store store;
    private final Economy api;
    private boolean busy;
    Treasury(Store store,Economy api) {this.store=store;this.api=api;}

    // Persist intent before touching the second plugin. Never retry a disputed payment automatically.
    Event pay(UUID actor, UUID account, Flow type, long cents) throws Exception {
        require(type!=null && type!=Flow.AID,"Для перевода между странами выбери страну.");
        require(api!=null,"EssentialsX недоступен.");
        require(!busy && store.read().pending==null,"Платежи временно закрыты. Администратору нужно проверить /country status.");
        require(cents>0,"Нужна положительная сумма.");
        busy=true;
        try {
            Nation n=store.read().own(actor);
            if(type==Flow.PAYOUT) n.chief(actor);
            else require(actor.equals(account),"Нельзя списать с другого игрока.");
            String nick=n.member(account).nick();
            String date=LocalDate.now().toString();
            if(type==Flow.TAX) {
                require(cents==n.tax,"Сумма налога изменилась.");
                require(!date.equals(n.paid.get(actor)),"Сегодня налог уже уплачен.");
            }
            long delta=type==Flow.PAYOUT?-cents:cents;
            plus(n.funds,delta);
            BigDecimal before=api.balance(account);
            BigDecimal after=before.subtract(BigDecimal.valueOf(delta,2));
            require(delta<0 || after.signum()>=0,"Недостаточно денег на счёте EssentialsX.");
            String text=n.name+" • "+type.label+" • "+nick+" • "+fmt(cents)+" "+n.profile.currency();
            Payment p=new Payment(UUID.randomUUID(),n.id,account,delta,before,after,type,date,text);
            store.change(s->s.pending=p);
            Exception failure=null;
            try {api.set(account,after);}
            catch(Exception e) {failure=e;}
            BigDecimal seen=api.balance(account);
            if(seen.compareTo(after)==0) return resolve(store,p.id,true);
            if(seen.compareTo(before)==0) {
                resolve(store,p.id,false);
                if(failure!=null) throw failure;
                throw new Denied("EssentialsX отклонил платёж. Баланс не изменён.");
            }
            throw new IOException("Спорный платёж "+p.id+". Проверь /country status.");
        } finally {busy=false;}
    }
    static Event resolve(Store store,UUID id,boolean applied) throws IOException {
        return store.change(s->{
            Payment p=s.pending;
            require(p!=null && p.id.equals(id),"Незавершённый платёж с таким номером не найден.");
            Nation n=s.nation(p.country);
            if(applied) {
                n.funds=plus(n.funds,p.delta);
                if(p.type==Flow.TAX) n.paid.put(p.account,p.day);
                log(n.ledger,(p.delta>0?"+ ":"− ")+p.description);
            } else log(n.ledger,"Отменено • "+p.description);
            s.pending=null;
            return new Event(p.account,(applied?"":"Отменено • ")+p.description);
        });
    }
}
