-- Existing orders keep the delivery path. A slot's time and restaurant are immutable.
create table pickup_slots (
 id text primary key default gen_random_uuid()::text,
 restaurant_id text not null references restaurants,
 starts_at timestamptz not null,
 capacity integer not null check(capacity between 1 and 500),
 unique(restaurant_id,starts_at),
 unique(restaurant_id,id)
);
alter table orders add column pickup_slot_id text;
alter table orders add constraint pickup_at_own_restaurant foreign key (restaurant_id,pickup_slot_id)
 references pickup_slots(restaurant_id,id);
create index booked_pickups on orders(pickup_slot_id)
 where pickup_slot_id is not null and status <> 'CANCELLED';
