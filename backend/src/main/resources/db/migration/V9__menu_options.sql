alter table restaurants add column contact text,add column photo_url text;
create table variant_stock(id text primary key default gen_random_uuid()::text,remaining int not null check(remaining>=0));
alter table menu_items add column parent_item text references menu_items,add column stock_id text references variant_stock,
 add column size_label text,add column addon text,add column addon_price numeric(10,2),
 add column calories int,add column protein_g numeric(7,2),add column packaging text;
create index option_stock on menu_items(stock_id);
create view menu_listings as select i.id,i.category_id,i.name,i.description,i.price,i.image,i.veg,
 i.available and coalesce(v.remaining>0,true) as available,i.deleted,i.parent_item,i.stock_id,i.size_label,i.addon,i.addon_price,i.calories,i.protein_g,i.packaging,v.remaining
 from menu_items i left join variant_stock v on i.stock_id=v.id;
