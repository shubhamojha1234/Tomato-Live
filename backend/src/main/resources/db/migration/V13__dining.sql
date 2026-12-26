create table dining_slots(id text primary key default gen_random_uuid()::text,restaurant_id text not null references restaurants,
 starts_at timestamptz not null, seats int not null check(seats between 1 and 500),deal text, unique(restaurant_id,starts_at));
create table reservations(id text primary key default gen_random_uuid()::text, customer_id text not null references customers,slot_id text not null references dining_slots,party int not null check(party>0),cancelled boolean default false);
create unique index one_table on reservations(slot_id,customer_id) where not cancelled;
