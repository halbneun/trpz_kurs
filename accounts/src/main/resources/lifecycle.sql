alter table entries add column if not exists status text not null default 'POSTED';
alter table entries add column if not exists description text not null default '';
alter table entries add column if not exists tags text not null default '';
create table if not exists entry_events(seq bigint generated always as identity primary key,entry_id uuid references entries(id),previous text,current text not null,at_time timestamp with time zone not null default now());
create or replace function log_entry_state() returns trigger language plpgsql as '
begin
    if TG_OP = ''INSERT'' then
        insert into entry_events(entry_id,previous,current) values(new.id,null,new.status);
    elsif old.status <> new.status then
        insert into entry_events(entry_id,previous,current) values(new.id,old.status,new.status);
    end if;
    return new;
end';
drop trigger if exists entry_event on entries;
create trigger entry_event after insert or update of status on entries for each row execute function log_entry_state();

alter table receipts add column if not exists original_pdf bytea;
