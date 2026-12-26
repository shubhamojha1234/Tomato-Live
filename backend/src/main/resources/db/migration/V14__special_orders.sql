alter table orders add column gift_recipient text,add column gift_note text;
create table rescue_listings(id text primary key default gen_random_uuid()::text,source_order text unique not null references orders, expires_at timestamptz not null, claimed_by text references customers);
create table train_previews(id text primary key default gen_random_uuid()::text,customer_id text references customers,item_id text references menu_items, coach text,seat int check(seat between 1 and 72),created_at timestamptz default now());
create table meal_accounts(customer_id text primary key references customers,department text not null, allowance int not null default 2000);
create table meal_expenses(order_id text primary key references orders, customer_id text references meal_accounts, purpose text not null,created_at timestamptz default now());
