create table if not exists plans (
 id uuid primary key, account_id bigint not null references accounts(id), first_day date not null,
 next_day date not null, amount numeric(18,2) not null, kind text not null, category text not null,
 state text not null default 'ACTIVE'
);
alter table plans add column if not exists frequency text not null default 'MONTHLY';
alter table plans add column if not exists last_day date;
create table if not exists receipts (
 entry_id uuid primary key references entries(id), image bytea not null, mime text not null
);
alter table plans add column if not exists last_error text;
