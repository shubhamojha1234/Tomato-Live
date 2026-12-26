alter table restaurants add column opens time,add column closes time, add column onboarded boolean default false;
alter table riders add column vehicle text,add column zone text;
create function taking_orders(r restaurants) returns boolean language sql stable as $$
 select r.is_open and (r.opens is null or case when r.opens<r.closes then local_time>=r.opens and local_time<r.closes else local_time>=r.opens or local_time<r.closes end)
 from (select (now() at time zone 'Asia/Kolkata')::time local_time) clock
$$;
create table rider_cases(id text primary key default gen_random_uuid()::text,order_id text references orders,rider_id text references riders,issue text not null,created_at timestamptz default now(),reply text);
create table demo_ads(id text primary key default gen_random_uuid()::text,restaurant_id text references restaurants,headline text not null,active boolean default true);
create table ad_visits(ad_id text references demo_ads, customer_id text references customers,clicked boolean default false,primary key(ad_id,customer_id));
