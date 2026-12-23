-- Read-only independent audit for an isolated evaluation database.
with evaluation as (
  select o.id,o.status,d.rider_id,d.assigned_at,d.ended_at
  from orders o join restaurants r on r.id=o.restaurant_id
  left join deliveries d on d.order_id=o.id where not r.listed
), changes as (
  select rider_id,assigned_at as t,1 as delta from evaluation where assigned_at is not null
  union all
  select rider_id,ended_at,-1 from evaluation where ended_at is not null
), workload as (
  select rider_id,sum(delta) over(partition by rider_id order by t,delta rows unbounded preceding) as load
  from changes
), claims as (
  select e.id, count(f.id) n from evaluation e
  left join rider_offers f on f.order_id=e.id and f.state='ACCEPTED' group by e.id
)
select count(*) as evaluation_orders,
 count(*) filter(where status='DELIVERED' and ended_at is not null) as delivered,
 (select count(*) from claims where n<>1) as claim_count_anomalies,
 (select max(load) from workload) as peak_simultaneous_deliveries,
 (select count(*) from workload w join riders r on r.id=w.rider_id where w.load>r.capacity) as capacity_violations,
 (select count(*) from riders where active+reserved<>0) as riders_with_remaining_load,
 (select count(*) from dispatch_events) as pending_jobs
from evaluation;
