select coalesce(json_agg(row_to_json(x)), '[]'::json)::text
from (
    select a.rider_id, r.capacity,
           extract(epoch from a.assigned_at)::double precision as started,
           (select extract(epoch from min(h.changed_at))::double precision
            from order_status_history h
            where h.order_id = a.order_id
              and h.status in ('DELIVERED', 'CANCELLED')
              and h.changed_at >= a.assigned_at) as ended
    from rider_assignments a
    join riders r on r.id = a.rider_id
) x
