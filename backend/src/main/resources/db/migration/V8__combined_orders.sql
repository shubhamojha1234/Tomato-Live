create table combined_items(customer_id text references customers,item_id text references menu_items,quantity int not null check(quantity between 1 and 50),primary key(customer_id,item_id));
create table checkout_batches(id text primary key default gen_random_uuid()::text, customer_id text not null references customers, request_key text not null, review text not null,unique(customer_id,request_key));
alter table orders add column batch_id text references checkout_batches;
create index batch_orders on orders(batch_id) where batch_id is not null;
