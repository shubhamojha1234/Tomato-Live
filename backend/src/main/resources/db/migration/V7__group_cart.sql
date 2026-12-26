create table group_carts (
 id text primary key default gen_random_uuid()::text, invite text unique not null default gen_random_uuid()::text,
 host text not null references customers, restaurant_id text not null references restaurants,
 locked boolean not null default false, order_id text unique references orders, locked_total numeric(12,2)
);
create table group_lines (
 cart text references group_carts, owner_id text references customers, item_id text references menu_items,
 quantity int not null check(quantity between 1 and 50),primary key(cart,owner_id,item_id)
);
