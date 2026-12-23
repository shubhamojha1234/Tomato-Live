create extension if not exists postgis;
create table users (
 id text primary key default gen_random_uuid()::text, email text unique not null, name text not null,
 password_hash text not null, role text not null check(role in ('ADMIN','CUSTOMER','RESTAURANT','RIDER')),
 version int not null default 0, created_at timestamptz not null default now()
);
create table customers(id text primary key references users, address text, lat float8, lng float8);
create table restaurants(id text primary key references users, cuisine text not null, image text not null,
 rating numeric(2,1) default 4.4, prep_minutes int default 20 check(prep_minutes>0), listed boolean default true, is_open boolean default true);
create table restaurant_addresses(restaurant_id text primary key references restaurants, address text not null,
 lat float8 not null check(abs(lat)<=85), lng float8 not null check(abs(lng)<=180),
 point geography(point,4326) generated always as (st_setsrid(st_makepoint(lng,lat),4326)::geography) stored);
create index restaurants_geo on restaurant_addresses using gist(point);
create table menu_categories(id text primary key default gen_random_uuid()::text, restaurant_id text not null references restaurants,
 name text not null, unique(restaurant_id,name));
create table menu_items(id text primary key default gen_random_uuid()::text, category_id text references menu_categories not null,
 name text not null, description text not null, price numeric(10,2) check(price>0) not null, image text not null,
 veg boolean not null, available boolean default true, deleted boolean default false);
create index menu_by_category on menu_items(category_id);
create table carts(customer_id text primary key references customers,restaurant_id text not null references restaurants);
create table cart_items(customer_id text references carts on delete cascade, item_id text references menu_items, quantity int check(quantity between 1 and 50), primary key(customer_id,item_id));
create table favorites(customer_id text references customers, restaurant_id text references restaurants, primary key(customer_id,restaurant_id));
create table riders(id text primary key references users, capacity int not null check(capacity between 1 and 10), active int not null default 0,
 reserved int not null default 0, online boolean not null default false, last_seen timestamptz,
 check(active>=0 and reserved>=0 and active+reserved<=capacity));
create table rider_locations(rider_id text primary key references riders,point geography(point,4326) not null, sampled_at timestamptz not null);
create index riders_geo on rider_locations using gist(point);
create table orders(
 id text primary key default gen_random_uuid()::text, customer_id text not null references customers, restaurant_id text not null references restaurants,
 status text not null check(status in ('PLACED','ACCEPTED','READY','PICKED_UP','DELIVERED','CANCELLED')),
 subtotal numeric(12,2) not null, tax numeric(12,2) not null, delivery_fee numeric(12,2) not null, total numeric(12,2) not null check(total=subtotal+tax+delivery_fee and total>0),
 address text not null, lat float8 not null check(abs(lat)<=85), lng float8 not null check(abs(lng)<=180),
 destination geography(point,4326) generated always as (st_setsrid(st_makepoint(lng,lat),4326)::geography) stored,
 created_at timestamptz default now() not null, updated_at timestamptz default now() not null);
create index customer_orders on orders(customer_id,created_at desc);
create index kitchen_orders on orders(restaurant_id,created_at desc);
create index current_orders on orders(status,updated_at);
create table order_items(order_id text references orders, item_id text references menu_items, name text not null, quantity int not null check(quantity>0),price numeric(10,2) not null, primary key(order_id,item_id));
create table order_history(id bigserial primary key,order_id text references orders not null, status text not null, at timestamptz default clock_timestamp(), actor text references users,unique(order_id,status));
create table idempotency_records(customer_id text references customers, request_key text, digest text not null, order_id text unique references orders not null,primary key(customer_id,request_key));
create table payments(id text primary key default gen_random_uuid()::text, order_id text not null references orders, amount numeric(12,2) not null,
 status text not null check(status in ('PENDING','SUCCEEDED','REFUNDED','VOID')), created_at timestamptz not null default clock_timestamp(),unique(order_id,status));
create table webhook_events(id text primary key, order_id text not null unique references orders, received_at timestamptz default clock_timestamp());
create table rider_offers(id text primary key default gen_random_uuid()::text,order_id text not null references orders,rider_id text not null references riders,
 state text not null check(state in ('OPEN','ACCEPTED','EXPIRED','REJECTED','CANCELLED')), created_at timestamptz default clock_timestamp(),
 expires_at timestamptz not null default clock_timestamp()+interval '30 seconds',distance_m float8 not null, surge boolean default false);
create unique index one_offer on rider_offers(order_id) where state='OPEN';
create unique index one_claim on rider_offers(order_id) where state='ACCEPTED';
create index offer_history on rider_offers(order_id,created_at desc);
create index rider_inbox on rider_offers(rider_id,expires_at) where state='OPEN';
create table deliveries(order_id text primary key references orders,rider_id text not null references riders,offer_id text not null unique references rider_offers,
 assigned_at timestamptz not null default clock_timestamp(), ended_at timestamptz, earnings numeric(10,2) default 0);
create index courier_orders on deliveries(rider_id,assigned_at desc);
create table dispatch_events(order_id text primary key references orders, due timestamptz not null default clock_timestamp(), attempts int not null default 0);
create index dispatch_due on dispatch_events(due);
create table support_conversations(id bigserial primary key,order_id text references orders not null,question text not null,answer text not null, tools text not null, created_at timestamptz default now());
create table delay_classifications(order_id text primary key references orders, reason text not null, updated_at timestamptz default now());
create table reviews(order_id text primary key references orders, rating int not null check(rating between 1 and 5),comment text not null,created_at timestamptz default now());
