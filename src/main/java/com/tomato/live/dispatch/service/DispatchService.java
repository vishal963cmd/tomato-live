package com.tomato.live.dispatch.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DispatchService {
    static final String RECOVERY_CANDIDATES_SQL =
            """
            select o.id from orders o
            where o.status='READY'
              and not exists(select 1 from rider_assignments a where a.order_id=o.id)
              and not exists(select 1 from dispatch_offers f where f.order_id=o.id
                             and f.accepted_at is null and f.expires_at>now())
              and (exists(select 1 from dispatch_offers f where f.order_id=o.id
                          and f.accepted_at is null and f.expires_at<=now())
                   or exists(select 1 from outbox_events e where e.aggregate_id=o.id
                             and e.event_type='ORDER_READY' and e.status='PUBLISHED'
                             and e.published_at<=now()-interval '5 seconds'))
            order by o.id
            """;
    private final JdbcTemplate jdbc;
    private final DispatchPolicy policy;

    public DispatchService(JdbcTemplate jdbc) {
        this(jdbc, new DispatchPolicy(false, false, 1000, 2000));
    }

    @Autowired
    public DispatchService(JdbcTemplate jdbc, DispatchPolicy policy) {
        this.jdbc = jdbc;
        this.policy = policy;
    }

    @Transactional
    public boolean offerNext(UUID order) {
        String status =
                jdbc.query(
                        "select status from orders where id=? for update",
                        rs -> rs.next() ? rs.getString(1) : null,
                        order);
        if (!"READY".equals(status)) return false;
        Integer active =
                jdbc.queryForObject(
                        """
                        select count(*) from dispatch_offers
                        where order_id=? and accepted_at is null and expires_at>now()
                        """,
                        Integer.class,
                        order);
        if (active != null && active > 0) return false;
        if (policy.batching || policy.surge) return offerWithPolicy(order);
        for (int attempt = 0; attempt < 5; attempt++) {
            var candidate =
                    jdbc
                            .query(
                                    """
                                    select r.id from riders r
                                    join orders o on o.id=?
                                    join restaurants rs on rs.id=o.restaurant_id and rs.available=true
                                    where r.last_seen_at>now()-interval '60 seconds' and r.location is not null
                                      and ST_DWithin(r.location,rs.location,10000)
                                      and (select count(*) from rider_assignments a join orders assigned on assigned.id=a.order_id
                                           where a.rider_id=r.id and assigned.status not in ('DELIVERED','CANCELLED')) < r.capacity
                                      and (select count(*) from dispatch_offers f where f.rider_id=r.id
                                           and f.accepted_at is null and f.expires_at>now())
                                          + (select count(*) from rider_assignments a join orders assigned on assigned.id=a.order_id
                                             where a.rider_id=r.id and assigned.status not in ('DELIVERED','CANCELLED')) < r.capacity
                                      and not exists(select 1 from dispatch_offers x where x.order_id=o.id and x.rider_id=r.id)
                                      and not exists(select 1 from rider_assignments a where a.order_id=o.id)
                                    order by ST_Distance(r.location,rs.location), r.id limit 1 for update of r skip locked
                                    """,
                                    (rs, row) -> UUID.fromString(rs.getString(1)),
                                    order)
                            .stream()
                            .findFirst();
            if (candidate.isEmpty()) return false;
            // A competing transaction may have committed between the selection snapshot and
            // acquisition of the rider lock. Recheck capacity in a fresh statement.
            Boolean hasCapacity =
                    jdbc.queryForObject(
                    """
                    select (select count(*) from rider_assignments a join orders o on o.id=a.order_id
                            where a.rider_id=r.id and o.status not in ('DELIVERED','CANCELLED'))
                         + (select count(*) from dispatch_offers f where f.rider_id=r.id
                            and f.accepted_at is null and f.expires_at>now()) < r.capacity
                    from riders r where r.id=?
                    """, Boolean.class, candidate.get());
            if (!Boolean.TRUE.equals(hasCapacity)) continue;
            jdbc.update(
                    """
                    insert into dispatch_offers(id,order_id,rider_id,expires_at)
                    values(?,?,?,now()+interval '30 seconds')
                    """,
                    UUID.randomUUID(),
                    order,
                    candidate.get());
            return true;
        }
        return false;
    }

    private boolean offerWithPolicy(UUID order) {
        var candidates =
                policyCandidates(order, null).stream()
                        .filter(policy::eligible)
                        .sorted(policy.ranking())
                        .toList();
        for (var candidate : candidates) {
            UUID rider = candidate.rider();
            // Serialize reservations and acceptances, while allowing another eligible
            // rider to be considered when the preferred rider is busy.
            var locked =
                    jdbc.query(
                            "select id from riders where id=? for update skip locked",
                            (rs, n) -> rs.getObject(1, UUID.class),
                            rider);
            if (locked.isEmpty()
                    || policyCandidates(order, rider).stream().noneMatch(policy::eligible))
                continue;
            jdbc.update(
                    """
                    insert into dispatch_offers(id,order_id,rider_id,expires_at)
                    values(?,?,?,now()+interval '30 seconds')
                    """,
                    UUID.randomUUID(),
                    order,
                    rider);
            return true;
        }
        return false;
    }

    private List<DispatchPolicy.Candidate> policyCandidates(UUID order, UUID rider) {
        String sql =
                """
                select r.id, ST_Distance(r.location,rs.location) distance, r.capacity,
                  (select count(*) from rider_assignments a join orders x on x.id=a.order_id
                   where a.rider_id=r.id and x.status not in ('DELIVERED','CANCELLED')) assigned,
                  (select count(*) from dispatch_offers f where f.rider_id=r.id
                   and f.accepted_at is null and f.expires_at>now()) pending,
                  not exists (
                    select 1 from rider_assignments a join orders x on x.id=a.order_id
                    where a.rider_id=r.id and x.status not in ('DELIVERED','CANCELLED')
                    and (x.status='READY' and x.restaurant_id=o.restaurant_id
                      and x.delivery_latitude is not null and x.delivery_longitude is not null
                      and o.delivery_latitude is not null and o.delivery_longitude is not null
                      and ST_DWithin(ST_SetSRID(ST_MakePoint(x.delivery_longitude,x.delivery_latitude),4326)::geography,
                                     ST_SetSRID(ST_MakePoint(o.delivery_longitude,o.delivery_latitude),4326)::geography, ?)) is not true
                  ) compatible,
                  case when ? then (select count(*) from orders d join restaurants dr on dr.id=d.restaurant_id
                    where d.status='READY' and ST_DWithin(dr.location,r.location,?)
                    and not exists(select 1 from rider_assignments a where a.order_id=d.id)
                    and not exists(select 1 from dispatch_offers f where f.order_id=d.id
                                   and f.accepted_at is null and f.expires_at>now())) else 0 end demand,
                  case when ? then (select count(*) from riders s where s.last_seen_at>now()-interval '60 seconds'
                    and s.location is not null and ST_DWithin(s.location,r.location,?)
                    and (select count(*) from rider_assignments a join orders x on x.id=a.order_id
                         where a.rider_id=s.id and x.status not in ('DELIVERED','CANCELLED')) < s.capacity)
                    else 0 end supply
                from riders r join orders o on o.id=?
                join restaurants rs on rs.id=o.restaurant_id and rs.available=true
                where r.last_seen_at>now()-interval '60 seconds' and r.location is not null
                  and ST_DWithin(r.location,rs.location,10000)
                  and not exists(select 1 from dispatch_offers f where f.order_id=o.id and f.rider_id=r.id)
                  and not exists(select 1 from rider_assignments a where a.order_id=o.id)
                """;
        var args =
                new java.util.ArrayList<Object>(
                        List.of(
                                policy.destinationRadiusMeters,
                                policy.surge,
                                policy.surgeRadiusMeters,
                                policy.surge,
                                policy.surgeRadiusMeters,
                                order));
        if (rider != null) {
            sql += " and r.id=?";
            args.add(rider);
        }
        return jdbc.query(
                sql,
                (rs, n) ->
                        new DispatchPolicy.Candidate(
                                rs.getObject("id", UUID.class),
                                rs.getDouble("distance"),
                                rs.getInt("capacity"),
                                rs.getInt("assigned"),
                                rs.getInt("pending"),
                                rs.getBoolean("compatible"),
                                rs.getInt("demand"),
                                rs.getInt("supply")),
                args.toArray());
    }

    @Transactional
    public void accept(UUID rider, UUID offer) {
        var row =
                jdbc
                        .query(
                                """
                                select order_id,expires_at,accepted_at from dispatch_offers
                                where id=? and rider_id=? for update
                                """,
                                (rs, n) ->
                                        new Object[] {
                                            rs.getObject(1, UUID.class),
                                            rs.getTimestamp(2).toInstant(),
                                            rs.getTimestamp(3)
                                        },
                                offer,
                                rider)
                        .stream()
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("Offer not found"));
        UUID order = (UUID) row[0];
        String status =
                jdbc.query(
                        "select status from orders where id=? for update",
                        rs -> rs.next() ? rs.getString(1) : null,
                        order);
        Boolean online =
                jdbc.query(
                        "select last_seen_at>now()-interval '60 seconds' from riders where id=? for"
                            + " update",
                        rs -> rs.next() ? (Boolean) rs.getObject(1) : null,
                        rider);
        if (!Boolean.TRUE.equals(online)) throw new IllegalArgumentException("Rider is offline");
        if (!"READY".equals(status)
                || row[2] != null
                || !((Instant) row[1]).isAfter(Instant.now())) {
            throw new IllegalArgumentException(
                    "Offer expired, already accepted or order no longer ready");
        }
        if (policy.batching) {
            var batch =
                    jdbc.query(
                                    """
                                    select count(*) assigned, coalesce(bool_and(
                                      (x.status='READY' and x.restaurant_id=o.restaurant_id
                                       and x.delivery_latitude is not null and x.delivery_longitude is not null
                                       and o.delivery_latitude is not null and o.delivery_longitude is not null
                                       and ST_DWithin(ST_SetSRID(ST_MakePoint(x.delivery_longitude,x.delivery_latitude),4326)::geography,
                                                      ST_SetSRID(ST_MakePoint(o.delivery_longitude,o.delivery_latitude),4326)::geography, ?)
                                      ) is true), true) compatible
                                    from rider_assignments a join orders x on x.id=a.order_id cross join orders o
                                    where a.rider_id=? and o.id=? and x.status not in ('DELIVERED','CANCELLED')
                                    """,
                                    (rs, n) ->
                                            new Object[] {
                                                rs.getInt("assigned"), rs.getBoolean("compatible")
                                            },
                                    policy.destinationRadiusMeters,
                                    rider,
                                    order)
                            .getFirst();
            if ((int) batch[0] >= 2 || !(boolean) batch[1]) {
                throw new IllegalArgumentException("Rider batch is full or route is incompatible");
            }
        }
        int assigned =
                jdbc.update(
                        """
                        insert into rider_assignments(id,order_id,rider_id)
                        select ?,?,? where
                          (select count(*) from rider_assignments a join orders o on o.id=a.order_id
                           where a.rider_id=? and o.status not in ('DELIVERED','CANCELLED'))
                            < (select capacity from riders where id=?)
                          and not exists(select 1 from rider_assignments where order_id=?)
                        """,
                        UUID.randomUUID(),
                        order,
                        rider,
                        rider,
                        rider,
                        order);
        if (assigned != 1)
            throw new IllegalArgumentException("Order assigned or rider at capacity");
        jdbc.update("update dispatch_offers set accepted_at=now() where id=?", offer);
    }

    @Transactional
    public int expireAndRetry() {
        // Keep expired offers as history. accepted_at is reserved for a real acceptance
        // and is covered by the unique assignment index. offerNext locks the order and
        // rechecks its state and active offers before selecting a replacement.
        // Published events older than the retry window also cover orders for which
        // the first dispatch found no rider. New events still go through the broker.
        var pending = recoveryCandidates();
        int retried = 0;
        for (UUID order : pending) {
            if (offerNext(order)) retried++;
        }
        return retried;
    }

    public List<UUID> recoveryCandidates() {
        return jdbc.query(RECOVERY_CANDIDATES_SQL, (rs, n) -> rs.getObject(1, UUID.class));
    }

    public List<UUID> recoveryPage(UUID after, int size) {
        if (size < 1 || size > 5000)
            throw new IllegalArgumentException("Invalid recovery page size");
        String sql = "select id from (" + RECOVERY_CANDIDATES_SQL + ") candidates ";
        if (after == null)
            return jdbc.query(
                    sql + "order by id limit ?", (rs, n) -> rs.getObject(1, UUID.class), size);
        return jdbc.query(
                sql + "where id > ? order by id limit ?",
                (rs, n) -> rs.getObject(1, UUID.class),
                after,
                size);
    }

    public List<Map<String, Object>> offers(UUID rider) {
        return jdbc.query(
                """
                select id as offer_id,order_id from dispatch_offers
                where rider_id=? and accepted_at is null and expires_at>now() order by expires_at
                """,
                (rs, n) ->
                        Map.of(
                                "offer_id",
                                rs.getObject("offer_id").toString(),
                                "order_id",
                                rs.getObject("order_id").toString()),
                rider);
    }
}
