# futbol-rag

Estadísticas del Real Oviedo y del Real Madrid, con un chat que solo responderá con los datos del proyecto. **En construcción:** de momento está la base (web, API y base de datos conectadas).

Angular 22 · Spring Boot 4.2 (Java 25) · PostgreSQL 17 con pgvector · Docker

## Arrancar

Solo hace falta Docker.

```sh
docker compose up --build
```

- Web: http://localhost:4210
- API: http://localhost:8090/api/estado

## Tests

```sh
docker compose -f compose.test.yaml run --rm --build api
docker compose -f compose.test.yaml run --rm --build web
docker compose -f compose.test.yaml down
```
