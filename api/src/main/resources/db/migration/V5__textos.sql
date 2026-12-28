CREATE TABLE articulo (                     -- textos de Wikipedia (CC BY-SA 4.0), enteros
  id          text PRIMARY KEY,             -- el de la lista de Articulo
  titulo      text NOT NULL,
  revision    bigint NOT NULL,              -- la versión exacta que se cita
  texto       text NOT NULL,
  descargado  timestamptz NOT NULL
);

ALTER TABLE importacion DROP CONSTRAINT importacion_fuente_check;
ALTER TABLE importacion ADD CONSTRAINT importacion_fuente_check
  CHECK (fuente IN ('football-data', 'thesportsdb', 'highlightly', 'wikipedia'));
