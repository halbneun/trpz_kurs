create table if not exists plans (
 id uuid primary key, account_id bigint not null references accounts(id), first_day date not null,
 next_day date not null, amount numeric(18,2) not null, kind text not null, category text not null,
 state text not null default 'ACTIVE'
);
create table if not exists receipts (
 entry_id uuid primary key references entries(id), image bytea not null, mime text not null
);
