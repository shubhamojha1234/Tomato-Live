-- The server owns both the proposed action and the receipt for retries.
create table ask_reviews (
  id text primary key default gen_random_uuid()::text,
  customer_id text not null references customers,
  request text not null,
  snapshot text not null,
  expires_at timestamptz not null default (clock_timestamp() + interval '10 minutes'),
  result_id text
);
create index ask_customer_expiry on ask_reviews(customer_id, expires_at);
