create table support_tickets (
 id text primary key default gen_random_uuid()::text,
 order_id text not null references orders,
 category text not null check (category in ('LATE_ORDER','MISSING_ITEM','WRONG_ITEM','PAYMENT_ISSUE')),
 description text not null check (length(trim(description)) between 1 and 1000),
 status text not null default 'OPEN' check (status in ('OPEN','RESOLVED')),
 created_at timestamptz not null default clock_timestamp(),
 resolution text,
 resolved_by text references users,
 resolved_at timestamptz,
 check ((status='OPEN' and resolution is null and resolved_at is null and resolved_by is null)
     or (status='RESOLVED' and resolution is not null and length(trim(resolution)) between 1 and 1000
         and resolved_at is not null and resolved_by is not null))
);
create unique index open_issue on support_tickets(order_id,category) where status='OPEN';
create index ticket_history on support_tickets(order_id,created_at desc);
create index ticket_inbox on support_tickets(status,created_at desc);
