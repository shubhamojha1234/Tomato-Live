-- Existing payment, webhook and order records remain unchanged.
create table payment_attempts (
 id text primary key default gen_random_uuid()::text,
 order_id text not null references orders,
 provider text not null check(provider in ('STRIPE_TEST','LOCAL_TEST')),
 test_card text not null check (test_card in ('SUCCESS','DECLINE')),
 intent_id text unique,
 state text not null default 'PROCESSING' check(state in ('PROCESSING','FAILED','SUCCEEDED')),
 created_at timestamptz not null default clock_timestamp()
);
create unique index one_current_payment on payment_attempts(order_id) where state <> 'FAILED';
create index attempt_history on payment_attempts(order_id,created_at desc);
create table order_refunds (
 order_id text primary key references orders,
 attempt_id text not null unique references payment_attempts,
 refund_id text unique,
 state text not null default 'PENDING' check (state in ('PENDING','SUCCEEDED','FAILED')),
 retry_at timestamptz not null default clock_timestamp(),
 updated_at timestamptz not null default clock_timestamp()
);
create index refund_due on order_refunds(retry_at) where state='PENDING' and refund_id is null;
create table stripe_notifications (
 event_id text primary key, order_id text not null references orders,
 kind text not null, received_at timestamptz not null default clock_timestamp()
);
