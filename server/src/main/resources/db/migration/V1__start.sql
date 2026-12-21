-- TimescaleDB stores the two time series, readings and forecasts, in chunks by time.
create extension if not exists timescaledb;

-- One simulated day: a replay of a real day, or a run on today's date.
create table runs (
    id           bigserial primary key,
    scenario     text             not null,   -- the day replayed, such as 2024-07-19, or 'live'
    policy       text             not null,   -- WATCH (warn only) or ACT (also apply the best fix)
    speed        double precision not null,   -- simulated seconds per real second
    seed         bigint           not null,
    shipments    int              not null,
    sim_start    timestamptz      not null,
    sim_end      timestamptz      not null,
    sim_now      timestamptz      not null,
    status       text             not null,   -- RUNNING, PAUSED, FINISHED, STOPPED
    created_at   timestamptz      not null default now(),
    finished_at  timestamptz
);

-- What ThermaRoute knows about each shipment, kept up to date from its events and readings. It only knows what
-- trackers and airline messages tell it: the simulation's truth is in world_state, which ThermaRoute never reads.
create table shipments (
    id                 text primary key,              -- such as R3-042
    run_id             bigint           not null references runs (id) on delete cascade,
    number             int              not null,
    product            text             not null,
    container          text             not null,
    shipper            text             not null,
    consignee          text             not null,
    origin             text             not null,
    destination        text             not null,
    value_usd          bigint           not null,
    tracker            text             not null,     -- LIVE, or BUFFERS_IN_FLIGHT for trackers that go quiet in the air
    tendered_at        timestamptz      not null,
    due_at             timestamptz      not null,
    status             text             not null,     -- BOOKED, AT_AIRPORT, IN_FLIGHT, DELIVERED
    place              text             not null,
    airport            text,
    flight_id          text,
    latitude           double precision not null,
    longitude          double precision not null,
    temperature        double precision,
    outside            double precision,
    read_at            timestamptz,
    readings           int              not null default 0,
    excursion_open     boolean          not null default false,
    excursion_since    timestamptz,                    -- when the open excursion started
    excursions         int              not null default 0,
    minutes_out        double precision not null default 0,
    ruined             boolean          not null default false,
    ruined_reason      text,
    risk_level         text             not null default 'OK',
    risk_chance        double precision,
    forecast_at        timestamptz,
    holds              text[]           not null default '{}',   -- airports where ThermaRoute asked for a cool-room hold
    delivered_at       timestamptz,
    estimate           jsonb,                          -- ThermaRoute's estimate of the container, from its readings
    updated_at         timestamptz      not null default now()
);
create index shipments_run on shipments (run_id, number);

-- The flights of each shipment, including ones it was taken off.
-- The simulation's private truth about each shipment: where it really is, and the true state of its container.
-- Kept apart from the shipments table, which holds only what ThermaRoute knows, so the two never contend.
create table world_state (
    shipment_id  text  primary key references shipments (id) on delete cascade,
    state        jsonb not null
);

create table legs (
    shipment_id          text        not null references shipments (id) on delete cascade,
    position             int         not null,
    flight_id            text        not null,
    carrier              text        not null,
    number               text        not null,
    origin               text        not null,
    destination          text        not null,
    scheduled_departure  timestamptz not null,
    scheduled_arrival    timestamptz not null,
    departed_at          timestamptz,
    arrived_at           timestamptz,
    status               text        not null,   -- PLANNED, DEPARTED, ARRIVED, CANCELLED, MISSED, REPLACED
    added_by             text        not null,   -- PLAN, AIRLINE, THERMAROUTE
    primary key (shipment_id, position)
);

create table readings (
    shipment_id  text             not null,
    read_at      timestamptz      not null,
    sequence     bigint           not null,
    temperature  double precision not null,
    outside      double precision not null,
    place        text             not null,
    airport      text
);
select create_hypertable('readings', by_range('read_at', interval '1 day'));
create unique index readings_once on readings (shipment_id, sequence, read_at);
create index readings_by_shipment on readings (shipment_id, read_at);

create table forecasts (
    shipment_id         text             not null,
    made_at             timestamptz      not null,
    chance_ruined       double precision not null,
    chance_excursion    double precision not null,
    minutes_out_median  double precision not null,
    minutes_out_high    double precision not null,   -- 90th percentile
    first_excursion     timestamptz,                  -- median time of the first excursion, among outcomes with one
    arrival_median      timestamptz,
    arrival_late        timestamptz,                  -- 90th percentile
    level               text             not null,
    samples             int              not null,
    primary key (shipment_id, made_at)
);
select create_hypertable('forecasts', by_range('made_at', interval '1 day'));

-- Everything that happened to each shipment, in order. Each entry's hash covers the entry and the hash before
-- it, so changing or removing any entry breaks every hash after it.
create table audit_log (
    shipment_id    text        not null,
    position       int         not null,
    event_id       uuid        not null unique,
    kind           text        not null,
    happened_at    timestamptz not null,
    details        jsonb       not null,
    previous_hash  text        not null,
    hash           text        not null,
    recorded_at    timestamptz not null default now(),
    primary key (shipment_id, position)
);

-- The last entry of each chain. Locking its row puts appends to one chain in order.
create table audit_heads (
    shipment_id  text primary key,
    position     int  not null,
    hash         text not null
);

create table alerts (
    id               bigserial primary key,
    shipment_id      text        not null references shipments (id) on delete cascade,
    run_id           bigint      not null,
    kind             text        not null,
    severity         text        not null,   -- CRITICAL, HIGH, MEDIUM
    status           text        not null,   -- OPEN, ACKNOWLEDGED, RESOLVED
    message          text        not null,
    airport          text,
    opened_at        timestamptz not null,
    escalation       int         not null default 1,   -- 1 station agent, 2 duty manager, 3 quality assurance
    respond_by       timestamptz not null,
    acknowledged_by  text,
    acknowledged_note text,
    acknowledged_at  timestamptz,
    resolved_at      timestamptz
);
create unique index one_open_alert_per_kind on alerts (shipment_id, kind) where status <> 'RESOLVED';
create index alerts_by_run on alerts (run_id, status);

create table reports (
    shipment_id  text primary key references shipments (id) on delete cascade,
    written_at   timestamptz not null,
    writer       text        not null,
    body         text        not null,
    facts        jsonb       not null,
    checks       jsonb       not null
);

-- Changes asked for through the API. The simulation applies them at its next step, so it is the only thing
-- that ever changes a shipment's flights.
create table commands (
    id           bigserial primary key,
    shipment_id  text        not null references shipments (id) on delete cascade,
    kind         text        not null,   -- REBOOK or HOLD
    body         jsonb       not null,
    asked_at     timestamptz not null default now(),
    applied_at   timestamptz,
    result       text                   -- what happened when the simulation applied it
);
create index commands_pending on commands (shipment_id) where applied_at is null;
