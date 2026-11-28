CREATE OR REPLACE FUNCTION expand_seats(p_venue_id text, p_version integer) RETURNS integer
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, public AS $$
DECLARE
    v_spec  jsonb;
    v_count integer;
BEGIN
    SELECT spec INTO v_spec FROM layout WHERE venue_id = p_venue_id AND version = p_version;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'layout %/% does not exist', p_venue_id, p_version USING ERRCODE = 'foreign_key_violation';
    END IF;
    SELECT count(*) INTO v_count FROM seat WHERE venue_id = p_venue_id AND layout_version = p_version;
    IF v_count > 0 THEN
        RETURN v_count;
    END IF;

    INSERT INTO seat (venue_id, layout_version, id, section_id, row_no, seat_no, ord)
    SELECT p_venue_id, p_version, format('%s-%s-%s', sec.value ->> 'id', r.no, n.no),
           sec.value ->> 'id', r.no, n.no,
           (row_number() OVER (ORDER BY sec.no, r.no, n.no) - 1)::integer
    FROM jsonb_array_elements(v_spec -> 'sections') WITH ORDINALITY AS sec(value, no)
    CROSS JOIN LATERAL jsonb_array_elements_text(sec.value -> 'rowSeats') WITH ORDINALITY AS r(seats, no)
    CROSS JOIN LATERAL generate_series(1, r.seats::integer) AS n(no);
    GET DIAGNOSTICS v_count = ROW_COUNT;

    IF v_count <> (v_spec ->> 'seatCount')::integer THEN
        RAISE EXCEPTION 'layout %/%: seatCount % but rowSeats sum to %',
            p_venue_id, p_version, v_spec ->> 'seatCount', v_count USING ERRCODE = 'check_violation';
    END IF;
    ANALYZE seat;
    RETURN v_count;
END
$$;

CREATE OR REPLACE FUNCTION price_rule_match(p_event_id uuid, p_price_version integer)
RETURNS TABLE (seat_id text, category_id uuid, ambiguous boolean)
LANGUAGE sql STABLE AS $$
    WITH m AS (
        SELECT s.id AS seat_id, r.category_id,
               (CASE WHEN r.seat_from IS NULL THEN 0 ELSE 2 END
                + CASE WHEN r.row_from IS NULL THEN 0 ELSE 1 END) AS rank
        FROM public.event e
        JOIN public.seat s ON s.venue_id = e.venue_id AND s.layout_version = e.layout_version
        JOIN public.price_rule r ON r.event_id = e.id AND r.price_version = p_price_version
             AND r.section_id = s.section_id
             AND (r.row_from IS NULL OR s.row_no BETWEEN r.row_from AND r.row_to)
             AND (r.seat_from IS NULL OR s.seat_no BETWEEN r.seat_from AND r.seat_to)
        WHERE e.id = p_event_id
    ), ranked AS (
        SELECT m.seat_id, m.category_id, m.rank, max(m.rank) OVER (PARTITION BY m.seat_id) AS top_rank
        FROM m
    )
    SELECT ranked.seat_id, min(ranked.category_id::text)::uuid, count(DISTINCT ranked.category_id) > 1
    FROM ranked
    WHERE ranked.rank = ranked.top_rank
    GROUP BY ranked.seat_id
$$;
