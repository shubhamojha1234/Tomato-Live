create table promotions(id text primary key default gen_random_uuid()::text,restaurant_id text references restaurants not null, code text unique not null,
amount int not null check(amount>0), minimum int not null, expires_at timestamptz not null, usage_limit int not null, per_customer int not null, active boolean default true);
create table passes(id text primary key default gen_random_uuid()::text,customer_id text references customers not null,until_at timestamptz not null, test_amount int not null default 99);
create table late_credits(order_id text primary key references orders,customer_id text not null references customers);
alter table orders add column promo_id text references promotions, add column pass_id text references passes,add column credit_id text references late_credits,
 add column discount numeric(10,2) not null default 0;
create index offer_use on orders(promo_id,customer_id) where status<>'CANCELLED';
create index pass_use on orders(pass_id) where status<>'CANCELLED';
create unique index spend_credit on orders(credit_id) where status<>'CANCELLED';
