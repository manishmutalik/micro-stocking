-- Module 5 (dispatch): cities and delivery areas. Step 1 creates only these two tables;
-- stockist availability, assignments and trips follow in build step 5.

CREATE TABLE cities (
    id         uuid PRIMARY KEY,
    city_id    uuid        NOT NULL, -- equals id; kept so every table carries a city (module 0)
    name       text        NOT NULL,
    state      text        NOT NULL,
    timezone   text        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT cities_city_id_is_id CHECK (city_id = id)
);

-- Areas are PostGIS polygons (WGS 84). Status follows the handover: planned, open, paused (DSP-07).
CREATE TABLE areas (
    id         uuid PRIMARY KEY,
    city_id    uuid        NOT NULL REFERENCES cities (id),
    name       text        NOT NULL,
    status     text        NOT NULL CHECK (status IN ('PLANNED', 'OPEN', 'PAUSED')),
    boundary   geography(Polygon, 4326) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX areas_boundary_idx ON areas USING gist (boundary);
