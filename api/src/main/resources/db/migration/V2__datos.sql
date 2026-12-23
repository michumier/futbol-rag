CREATE TABLE equipo (
  id           text PRIMARY KEY,          -- 'oviedo': también va en la URL
  nombre       text NOT NULL,
  nombre_fd    text NOT NULL UNIQUE,      -- nombre exacto en football-data
  sportsdb_id  integer NOT NULL UNIQUE,
  escudo_url   text,
  estadio      text
);

CREATE TABLE equipo_temporada (            -- qué equipos juegan en cada liga
  temporada  text NOT NULL,               -- '2026-27'
  liga       text NOT NULL CHECK (liga IN ('primera', 'segunda')),
  equipo_id  text NOT NULL REFERENCES equipo,
  PRIMARY KEY (temporada, equipo_id),
  UNIQUE (temporada, liga, equipo_id)
);

CREATE TABLE partido (
  id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  temporada     text NOT NULL,
  liga          text NOT NULL,
  local_id      text NOT NULL,
  visitante_id  text NOT NULL,
  inicio        timestamptz NOT NULL,
  goles_local            smallint, goles_visitante            smallint,  -- NULL = sin resultado
  goles_descanso_local   smallint, goles_descanso_visitante   smallint,
  xg_local           numeric(4,2), xg_visitante           numeric(4,2),
  tiros_local            smallint, tiros_visitante            smallint,
  tiros_puerta_local     smallint, tiros_puerta_visitante     smallint,
  faltas_local           smallint, faltas_visitante           smallint,
  corners_local          smallint, corners_visitante          smallint,
  amarillas_local        smallint, amarillas_visitante        smallint,
  rojas_local            smallint, rojas_visitante            smallint,
  UNIQUE (temporada, local_id, visitante_id),
  FOREIGN KEY (temporada, liga, local_id)     REFERENCES equipo_temporada (temporada, liga, equipo_id),
  FOREIGN KEY (temporada, liga, visitante_id) REFERENCES equipo_temporada (temporada, liga, equipo_id),
  CHECK (local_id <> visitante_id),
  CHECK ((goles_local IS NULL) = (goles_visitante IS NULL)),
  CHECK (goles_local >= 0 AND goles_visitante >= 0)
);

CREATE TABLE importacion (                 -- una fila por intento, al terminar
  id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  fuente        text NOT NULL CHECK (fuente IN ('football-data', 'thesportsdb')),
  temporada     text NOT NULL,
  liga          text,                      -- NULL en thesportsdb
  empezada      timestamptz NOT NULL,
  terminada     timestamptz NOT NULL,
  resultado     text NOT NULL CHECK (resultado IN ('OK', 'RECHAZADA', 'ERROR')),
  motivo        text,                      -- obligatorio si no es OK
  leidos        integer NOT NULL DEFAULT 0,
  nuevos        integer NOT NULL DEFAULT 0,
  actualizados  integer NOT NULL DEFAULT 0,
  CHECK (resultado = 'OK' OR motivo IS NOT NULL)
);
