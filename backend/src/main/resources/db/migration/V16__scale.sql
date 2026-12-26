alter table restaurants add column if not exists region text not null default 'default';
create index if not exists idx_restaurants_region on restaurants(region);
create index if not exists idx_dispatch_events_due on dispatch_events(due);
