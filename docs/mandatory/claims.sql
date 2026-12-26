WITH checks AS (
 SELECT o.id, o.status, o.created_at, d.rider_id, d.ended_at, d.assigned_at, f.expires_at,
        f.rider_id AS claimant, f.state AS offer_state,
        (SELECT count(*) FROM rider_offers ro WHERE ro.order_id=o.id AND ro.state='ACCEPTED') AS claims,
        (SELECT count(*) FROM payments p WHERE p.order_id=o.id AND p.status='SUCCEEDED') AS charges
 FROM orders o LEFT JOIN deliveries d ON o.id=d.order_id LEFT JOIN rider_offers f ON d.offer_id=f.id
)
SELECT count(*) AS orders, count(distinct id) AS ids, count(*) FILTER (WHERE claims<>1) AS invalid_claim_counts,
       count(*) FILTER (WHERE claimant IS DISTINCT FROM rider_id OR offer_state IS DISTINCT FROM 'ACCEPTED') AS offer_mismatches,
       count(*) FILTER (WHERE charges<>1) AS wrong_charge_count,
       count(*) FILTER (WHERE status='DELIVERED' AND ended_at IS NOT NULL) AS delivered,
       round(extract(epoch from max(created_at)-min(created_at))::numeric,3) as creation_span_s,
       round(extract(epoch from max(ended_at)-min(created_at))::numeric,3) as first_created_to_last_completed_s
FROM checks;
