-- Existing pickup and immediate orders keep both new fields null.
create table delivery_slots (
 id text primary key default gen_random_uuid()::text,
 restaurant_id text not null references restaurants,
 starts_at timestamptz not null,
 ends_at timestamptz not null check(ends_at > starts_at),
 capacity integer not null check(capacity between 1 and 500),
 unique(restaurant_id,starts_at),
 unique(restaurant_id,id)
);
alter table orders
 add column delivery_slot_id text,
 add column dispatch_at timestamptz,
 add constraint delivery_at_own_restaurant foreign key (restaurant_id,delivery_slot_id)
    references delivery_slots(restaurant_id,id),
 add constraint one_fulfillment_mode check (
    (delivery_slot_id is null and dispatch_at is null) or
    (delivery_slot_id is not null and dispatch_at is not null and pickup_slot_id is null)
 );
create index booked_delivery_windows on orders(delivery_slot_id)
 where delivery_slot_id is not null and status <> 'CANCELLED';
