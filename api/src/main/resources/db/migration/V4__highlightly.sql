ALTER TABLE equipo ADD COLUMN highlightly_id bigint UNIQUE;

UPDATE equipo SET highlightly_id = v.highlightly_id FROM (VALUES
  ('alaves', 462026),
  ('athletic', 452665),
  ('atletico-madrid', 451814),
  ('barcelona', 450963),
  ('betis', 462877),
  ('celta', 458622),
  ('elche', 679031),
  ('espanyol', 460324),
  ('getafe', 465430),
  ('deportivo', 463728),
  ('levante', 459473),
  ('malaga', 456069),
  ('osasuna', 619461),
  ('real-madrid', 461175),
  ('racing', 3970699),
  ('sevilla', 456920),
  ('real-sociedad', 467132),
  ('valencia', 453516),
  ('rayo', 620312),
  ('villarreal', 454367),
  ('albacete', 615206),
  ('almeria', 616057),
  ('andorra', 6942391),
  ('burgos', 8153364),
  ('cadiz', 616908),
  ('castellon', 4471938),
  ('celta-fortuna', 8145705),
  ('ceuta', 8629073),
  ('cordoba', 607547),
  ('eibar', 464579),
  ('eldense', 8248676),
  ('girona', 466281),
  ('granada', 609249),
  ('las-palmas', 455218),
  ('leganes', 457771),
  ('mallorca', 679882),
  ('oviedo', 611802),
  ('sabadell', 8164427),
  ('real-sociedad-b', 8157619),
  ('sporting', 622865),
  ('tenerife', 612653),
  ('valladolid', 613504)
) AS v (id, highlightly_id)
WHERE equipo.id = v.id;

ALTER TABLE equipo ALTER COLUMN highlightly_id SET NOT NULL;

ALTER TABLE importacion DROP CONSTRAINT importacion_fuente_check;
ALTER TABLE importacion ADD CONSTRAINT importacion_fuente_check
  CHECK (fuente IN ('football-data', 'thesportsdb', 'highlightly'));

CREATE TABLE partido_highlightly (          -- un partido de liga tal como lo conoce Highlightly
  id              bigint PRIMARY KEY,       -- su id allí
  temporada       text NOT NULL,
  liga            text NOT NULL,
  local_id        text NOT NULL,
  visitante_id    text NOT NULL,
  jornada         smallint NOT NULL CHECK (jornada > 0),
  eventos         jsonb,                    -- respuesta de /events/{id} sin tocar; NULL = no la tenemos
  alineacion      jsonb,                    -- respuesta de /lineups/{id} sin tocar
  intentos        smallint NOT NULL DEFAULT 0 CHECK (intentos BETWEEN 0 AND 4),
  ultimo_intento  timestamptz,
  UNIQUE (temporada, local_id, visitante_id),
  FOREIGN KEY (temporada, liga, local_id)     REFERENCES equipo_temporada (temporada, liga, equipo_id),
  FOREIGN KEY (temporada, liga, visitante_id) REFERENCES equipo_temporada (temporada, liga, equipo_id)
);
