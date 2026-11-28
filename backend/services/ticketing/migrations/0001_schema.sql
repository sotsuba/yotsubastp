-- V1: catalog and inventory schema (T3.1.3). Schema only: demo data comes from the `seed` binary (T3.1.4).
-- Runs as the migrator (`ticketing_owner`); `ticketing_app` gets DML only, listed per table at the end
-- (threat model B8). Roles are created outside migrations: infra/postgres/roles.sh.
-- Physical layout (venue, layout, seat) is not inventory (event, price_*, event_seat); DOMAIN.md, ADR 044.

DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'ticketing_app') THEN
        RAISE EXCEPTION 'role ticketing_app does not exist: run infra/postgres/roles.sh first';
    END IF;
END
$$;

-- Nobody but the schema owner creates objects (PostgreSQL 15+ default, stated explicitly).
REVOKE CREATE ON SCHEMA public FROM PUBLIC;

-- Natural ids (API.md): letters, digits and `-`, at most 40 chars.
CREATE DOMAIN natural_id AS text CHECK (VALUE ~ '^[A-Za-z0-9]+(-[A-Za-z0-9]+)*$' AND length(VALUE) <= 40);

CREATE TABLE venue (
    id         natural_id PRIMARY KEY,
    name       text NOT NULL CHECK (length(name) BETWEEN 1 AND 200),
    city       text,
    timezone   text NOT NULL, -- IANA name
    created_at timestamptz NOT NULL DEFAULT now()
);

-- One immutable layout version (the `Layout` schema of contracts/openapi.yaml) is the only source of seat
-- geometry; `seat` rows are expanded from it.
CREATE TABLE layout (
    venue_id   natural_id NOT NULL REFERENCES venue,
    version    integer NOT NULL CHECK (version >= 1),
    spec       jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (venue_id, version),
    CHECK (jsonb_typeof(spec) = 'object'
        AND spec ->> 'venueId' = venue_id
        AND spec ->> 'version' = version::text
        AND jsonb_typeof(spec -> 'sections') = 'array'
        AND jsonb_typeof(spec -> 'seatCount') = 'number')
);

-- Seat order `ord` (0-based) = sections in array order → row → number: the bitmap and pricing-run position.
-- Internal only; the API never exposes it (API.md).
CREATE TABLE seat (
    venue_id       natural_id NOT NULL,
    layout_version integer NOT NULL,
    id             text NOT NULL, -- `{section}-{row}-{number}`, never parsed
    section_id     natural_id NOT NULL,
    row_no         integer NOT NULL CHECK (row_no >= 1),
    seat_no        integer NOT NULL CHECK (seat_no >= 1),
    ord            integer NOT NULL CHECK (ord >= 0),
    PRIMARY KEY (venue_id, layout_version, id),
    UNIQUE (venue_id, layout_version, ord),
    FOREIGN KEY (venue_id, layout_version) REFERENCES layout (venue_id, version)
);

-- Expands a layout into seat rows. Idempotent. SECURITY DEFINER so the app role can create seats only
-- from a layout, never directly.
CREATE FUNCTION expand_seats(p_venue_id text, p_version integer) RETURNS integer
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
    RETURN v_count;
END
$$;

CREATE FUNCTION layout_expand_trigger() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM expand_seats(NEW.venue_id, NEW.version);
    RETURN NULL;
END
$$;

CREATE TRIGGER layout_expand AFTER INSERT ON layout
    FOR EACH ROW EXECUTE FUNCTION layout_expand_trigger();

CREATE TABLE event (
    id             uuid PRIMARY KEY DEFAULT uuidv7(), -- `evt_` TypeID in the API
    venue_id       natural_id NOT NULL,
    layout_version integer NOT NULL, -- pinned
    price_version  integer, -- current; set only by resolve_categories
    title          text NOT NULL CHECK (length(title) BETWEEN 1 AND 200),
    subtitle       text CHECK (length(subtitle) <= 200),
    description    text CHECK (length(description) <= 5000),
    genre          text CHECK (length(genre) <= 40),
    colors         text[] NOT NULL DEFAULT '{}' CHECK (cardinality(colors) <= 4),
    status         text NOT NULL DEFAULT 'DRAFT'
                   CHECK (status IN ('DRAFT', 'PUBLISHED', 'ON_SALE', 'PAUSED', 'CLOSED')),
    starts_at      timestamptz NOT NULL,
    doors_open_at  timestamptz CHECK (doors_open_at <= starts_at),
    sale_opens_at  timestamptz NOT NULL,
    sale_closes_at timestamptz NOT NULL CHECK (sale_opens_at < sale_closes_at),
    purchase_limit smallint NOT NULL CHECK (purchase_limit BETWEEN 1 AND 20),
    sale_mode      text NOT NULL DEFAULT 'NORMAL' CHECK (sale_mode IN ('NORMAL', 'HIGH_DEMAND')),
    created_at     timestamptz NOT NULL DEFAULT now(),
    UNIQUE (id, venue_id, layout_version),
    FOREIGN KEY (venue_id, layout_version) REFERENCES layout (venue_id, version),
    -- Buyers see only priced events.
    CHECK (status = 'DRAFT' OR price_version IS NOT NULL)
);
-- Buyer listing: visible events by start time, cursor on (starts_at, id).
CREATE INDEX event_listing ON event (starts_at, id) WHERE status <> 'DRAFT';

-- A price version is immutable once it is the event's current version or older (published).
CREATE TABLE price_version (
    event_id   uuid NOT NULL REFERENCES event,
    version    integer NOT NULL CHECK (version >= 1),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (event_id, version)
);
ALTER TABLE event ADD FOREIGN KEY (id, price_version) REFERENCES price_version (event_id, version);

CREATE TABLE price_category (
    event_id      uuid NOT NULL,
    price_version integer NOT NULL,
    id            uuid NOT NULL, -- `pcat_` TypeID; kept across versions when the category is kept
    position      smallint NOT NULL CHECK (position BETWEEN 0 AND 63), -- index in the pricing `categories`
    name          text NOT NULL CHECK (length(name) BETWEEN 1 AND 60),
    color         text NOT NULL CHECK (color ~ '^#[0-9A-Fa-f]{6}$'),
    price_vnd     bigint NOT NULL CHECK (price_vnd BETWEEN 0 AND 1000000000),
    note          text CHECK (length(note) <= 200),
    PRIMARY KEY (event_id, price_version, id),
    UNIQUE (event_id, price_version, position),
    FOREIGN KEY (event_id, price_version) REFERENCES price_version (event_id, version)
);

-- Most specific rule wins: seat range > row range > whole section (DOMAIN.md).
CREATE TABLE price_rule (
    id            uuid PRIMARY KEY DEFAULT uuidv7(),
    event_id      uuid NOT NULL,
    price_version integer NOT NULL,
    category_id   uuid NOT NULL,
    section_id    natural_id NOT NULL,
    row_from      integer CHECK (row_from >= 1),
    row_to        integer,
    seat_from     integer CHECK (seat_from >= 1),
    seat_to       integer,
    FOREIGN KEY (event_id, price_version, category_id) REFERENCES price_category (event_id, price_version, id),
    CHECK ((row_from IS NULL) = (row_to IS NULL) AND row_from <= row_to),
    CHECK ((seat_from IS NULL) = (seat_to IS NULL) AND seat_from <= seat_to)
);
CREATE INDEX price_rule_version ON price_rule (event_id, price_version, section_id);

-- TG_ARGV[0]: the column holding the price version.
CREATE FUNCTION reject_published_price_version() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    v_version integer := (to_jsonb(NEW) ->> TG_ARGV[0])::integer;
BEGIN
    IF EXISTS (SELECT FROM event WHERE id = NEW.event_id AND price_version >= v_version) THEN
        RAISE EXCEPTION 'price version % of event % is published and immutable', v_version, NEW.event_id
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER immutable BEFORE INSERT ON price_version
    FOR EACH ROW EXECUTE FUNCTION reject_published_price_version('version');
CREATE TRIGGER immutable BEFORE INSERT ON price_category
    FOR EACH ROW EXECUTE FUNCTION reject_published_price_version('price_version');
CREATE TRIGGER immutable BEFORE INSERT ON price_rule
    FOR EACH ROW EXECUTE FUNCTION reject_published_price_version('price_version');

-- Inventory: one row per event and seat of its pinned layout. Hold columns come with P04.
CREATE TABLE event_seat (
    event_id       uuid NOT NULL,
    venue_id       natural_id NOT NULL,
    layout_version integer NOT NULL,
    seat_id        text NOT NULL,
    status         text NOT NULL DEFAULT 'AVAILABLE' CHECK (status IN ('AVAILABLE', 'HELD', 'SOLD', 'BLOCKED')),
    price_version  integer,
    category_id    uuid,
    version        bigint NOT NULL DEFAULT 0 CHECK (version >= 0),
    PRIMARY KEY (event_id, seat_id),
    FOREIGN KEY (event_id, venue_id, layout_version) REFERENCES event (id, venue_id, layout_version),
    FOREIGN KEY (venue_id, layout_version, seat_id) REFERENCES seat (venue_id, layout_version, id),
    FOREIGN KEY (event_id, price_version, category_id) REFERENCES price_category (event_id, price_version, id),
    -- Once priced, only a BLOCKED seat may be without a category (it is not for sale).
    CHECK (price_version IS NOT NULL OR category_id IS NULL),
    CHECK (category_id IS NOT NULL OR price_version IS NULL OR status = 'BLOCKED')
);

-- Category of every seat under one price version's rules; `ambiguous` = several rules of the same,
-- highest specificity disagree.
CREATE FUNCTION price_rule_match(p_event_id uuid, p_price_version integer)
RETURNS TABLE (seat_id text, category_id uuid, ambiguous boolean)
LANGUAGE sql STABLE SET search_path = pg_catalog, public AS $$
    WITH m AS (
        SELECT s.id AS seat_id, r.category_id,
               (CASE WHEN r.seat_from IS NULL THEN 0 ELSE 2 END
                + CASE WHEN r.row_from IS NULL THEN 0 ELSE 1 END) AS rank
        FROM event e
        JOIN seat s ON s.venue_id = e.venue_id AND s.layout_version = e.layout_version
        JOIN price_rule r ON r.event_id = e.id AND r.price_version = p_price_version
             AND r.section_id = s.section_id
             AND (r.row_from IS NULL OR s.row_no BETWEEN r.row_from AND r.row_to)
             AND (r.seat_from IS NULL OR s.seat_no BETWEEN r.seat_from AND r.seat_to)
        WHERE e.id = p_event_id
    ), top AS (
        SELECT m.seat_id, m.category_id
        FROM m
        WHERE m.rank = (SELECT max(m2.rank) FROM m m2 WHERE m2.seat_id = m.seat_id)
    )
    SELECT top.seat_id, min(top.category_id::text)::uuid, count(DISTINCT top.category_id) > 1
    FROM top
    GROUP BY top.seat_id
$$;

-- Makes `p_price_version` the event's current price version: creates missing event_seat rows, stores each
-- seat's category, and rejects the version unless every seat that is not BLOCKED resolves to exactly one
-- category. Shared by the dev seed (T3.1.4) and the admin import (P04). Re-resolving the current version
-- is a no-op; an older version is rejected.
CREATE FUNCTION resolve_categories(p_event_id uuid, p_price_version integer) RETURNS integer
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, public AS $$
DECLARE
    v_event event%ROWTYPE;
    v_seat  text;
    v_count integer;
BEGIN
    SELECT * INTO v_event FROM event WHERE id = p_event_id FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'event % does not exist', p_event_id USING ERRCODE = 'foreign_key_violation';
    END IF;
    IF NOT EXISTS (SELECT FROM price_version WHERE event_id = p_event_id AND version = p_price_version) THEN
        RAISE EXCEPTION 'price version % of event % does not exist', p_price_version, p_event_id
            USING ERRCODE = 'foreign_key_violation';
    END IF;
    IF v_event.price_version > p_price_version THEN
        RAISE EXCEPTION 'price version % is older than the current version %', p_price_version, v_event.price_version
            USING ERRCODE = 'check_violation';
    END IF;

    INSERT INTO event_seat (event_id, venue_id, layout_version, seat_id)
    SELECT v_event.id, s.venue_id, s.layout_version, s.id
    FROM seat s
    WHERE s.venue_id = v_event.venue_id AND s.layout_version = v_event.layout_version
    ON CONFLICT DO NOTHING;

    SELECT m.seat_id INTO v_seat FROM price_rule_match(p_event_id, p_price_version) m WHERE m.ambiguous
    ORDER BY m.seat_id LIMIT 1;
    IF FOUND THEN
        RAISE EXCEPTION 'seat % matches rules of different categories at the same specificity', v_seat
            USING ERRCODE = 'check_violation';
    END IF;
    SELECT es.seat_id INTO v_seat
    FROM event_seat es
    LEFT JOIN price_rule_match(p_event_id, p_price_version) m ON m.seat_id = es.seat_id
    WHERE es.event_id = p_event_id AND es.status <> 'BLOCKED' AND m.seat_id IS NULL
    ORDER BY es.seat_id LIMIT 1;
    IF FOUND THEN
        RAISE EXCEPTION 'seat % has no price category in version %', v_seat, p_price_version
            USING ERRCODE = 'check_violation';
    END IF;

    UPDATE event_seat es
    SET price_version = p_price_version, category_id = m.category_id
    FROM event_seat es2
    LEFT JOIN price_rule_match(p_event_id, p_price_version) m ON m.seat_id = es2.seat_id
    WHERE es.event_id = p_event_id AND es2.event_id = p_event_id AND es2.seat_id = es.seat_id;
    GET DIAGNOSTICS v_count = ROW_COUNT;

    UPDATE event SET price_version = p_price_version WHERE id = p_event_id;
    RETURN v_count;
END
$$;

-- ticketing_app: DML only, and none on the immutable rows (layout, seat, published price versions).
-- Seats come only from expand_seats; categories and the current price version only from resolve_categories.
GRANT USAGE ON SCHEMA public TO ticketing_app;
GRANT SELECT, INSERT, UPDATE ON venue TO ticketing_app;
GRANT SELECT, INSERT ON layout TO ticketing_app;
GRANT SELECT ON seat TO ticketing_app;
GRANT SELECT ON event TO ticketing_app;
GRANT INSERT (id, venue_id, layout_version, title, subtitle, description, genre, colors, status, starts_at,
              doors_open_at, sale_opens_at, sale_closes_at, purchase_limit, sale_mode) ON event TO ticketing_app;
GRANT UPDATE (title, subtitle, description, genre, colors, status, starts_at, doors_open_at, sale_opens_at,
              sale_closes_at, purchase_limit, sale_mode) ON event TO ticketing_app;
GRANT SELECT, INSERT ON price_version, price_category, price_rule TO ticketing_app;
GRANT SELECT ON event_seat TO ticketing_app;
GRANT UPDATE (status, version) ON event_seat TO ticketing_app;

REVOKE EXECUTE ON FUNCTION expand_seats(text, integer), resolve_categories(uuid, integer),
    price_rule_match(uuid, integer) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION expand_seats(text, integer), resolve_categories(uuid, integer),
    price_rule_match(uuid, integer) TO ticketing_app;
