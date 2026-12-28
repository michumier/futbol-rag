# futbol-rag

Estadísticas del Real Oviedo y del Real Madrid, con un chat que solo responde con los datos del proyecto. **En construcción:** importa los resultados de Primera y Segunda, calcula la clasificación, las cifras en casa y fuera y la evolución de cada equipo, y contesta preguntas sobre ellas.

Angular 22 · Spring Boot 4.2 (Java 25) · PostgreSQL 17 con pgvector · Docker

## Arrancar

Solo hace falta Docker. Para las preguntas de historia, también Ollama (ver [Chat](#chat)).

```sh
docker compose up --build
```

- Web: http://localhost:4210
- API: http://localhost:8090/api/clasificacion/segunda (contrato en [openapi.yaml](openapi.yaml))

Los datos se importan solos unos segundos después de arrancar y luego cada 12 horas. Si una fuente falla, se conserva lo último y la web dice de cuándo es.

## Chat

Hace falta una clave gratuita de [NVIDIA](https://build.nvidia.com) en `.env` (`NVIDIA_API_KEY`). Sin ella todo lo demás funciona. Sus condiciones de prueba solo permiten usarlo en local.

Cada pregunta son como mucho dos llamadas al modelo: en la primera elige una de nueve consultas ya escritas (no escribe SQL) y en la segunda redacta **sin ver ninguna cifra**: recibe huecos con nombre, y las cifras las pone el servidor. Cada frase se comprueba antes de enseñarla; si lleva un número escrito por el modelo (con cifras, romanos o letras), no sale. Tampoco si compara por su cuenta, dice «en casa» o «fuera» con datos que no son de ahí o no dice de quién habla. `$env:CASOS='goles-casa,y-fuera'` evalúa solo esos. El chat solo atiende si la web se abre como `localhost`, `127.0.0.1` o `[::1]` (`CHAT_ANFITRIONES`).

**Preguntas de historia** («¿contra quién jugó el Oviedo en la Copa de la UEFA?», «¿cuándo se inauguró el Bernabéu?»). Se contestan con seis artículos de Wikipedia, que se descargan al arrancar y cada 7 días. El código decide qué preguntas van por aquí, busca por palabras los trozos que más se parecen y un modelo pequeño los resume **en tu ordenador**. Cada frase tiene que salir entera de un solo trozo; si no, no se enseña. Debajo aparece el texto leído, con su enlace y su licencia.

Hace falta [Ollama](https://ollama.com) abierto, con el modelo descargado una vez:

```sh
ollama pull llama3.2
```

Con Ollama cerrado, el chat enseña los trozos encontrados sin redactar. Lo demás funciona igual.

**Qué se envía a NVIDIA:** nada si el código reconoce la pregunta como de historia; los textos de Wikipedia, nunca. En las demás, tu pregunta y hasta cuatro anteriores, qué consulta se usó, nombres de equipos, su orden en la tabla y palabras como «victoria» o «más puntos en casa». No se envían cifras, marcadores, fechas, goleadores ni alineaciones. No escribas datos personales.

### Evaluación

`eval/` tiene 31 preguntas y un modelo falso para probar el camino entero sin gastar cuota (no mide la calidad de un modelo de verdad). En PowerShell:

```powershell
$env:CHAT_URL='http://modelo-falso:9200/v1'; $env:NVIDIA_API_KEY='falsa'; $env:CHAT_MODELO='falso'; $env:CHAT_RESERVA='falso'
docker compose up -d --build db api web modelo-falso
docker compose run --rm eval
Remove-Item Env:CHAT_URL, Env:NVIDIA_API_KEY, Env:CHAT_MODELO, Env:CHAT_RESERVA
docker compose up -d api
```

**Repetir respuestas reales sin gastar cuota.** `grabadora` guarda en `grabaciones/` (fuera de git) lo que contesta el modelo, con huecos y sin cifras, y luego lo repite. Sirve para ver si un cambio en el código estropea algo; no para medir un cambio de instrucciones, que necesita al modelo de verdad. Grabar gasta cuota una vez, unas 2 llamadas por pregunta. Si los datos cambian y una respuesta ya no encaja, sale como `SALTADO`.

```powershell
$env:CHAT_URL='http://grabadora:9300/v1'; $env:GRABADORA='http://grabadora:9300'
$env:GRABADORA_MODO='grabar'   # la segunda vez, 'repetir', y además $env:PAUSA='0'
docker compose up -d api grabadora
docker compose run --rm eval
Remove-Item Env:CHAT_URL, Env:GRABADORA, Env:GRABADORA_MODO, Env:PAUSA -ErrorAction Ignore
docker compose up -d api; docker compose rm -sf grabadora
```

## Datos

- [football-data.co.uk](https://www.football-data.co.uk/): resultados y estadísticas de cada partido. Su autor los ofrece solo para uso particular, no comercial ni para entrenar modelos.
- [TheSportsDB](https://www.thesportsdb.com/): escudos, estadios y próximos partidos.
- [Wikipedia en español](https://es.wikipedia.org/): los textos de historia, con licencia [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/deed.es).
- [Highlightly](https://highlightly.net/): jornada, goles, tarjetas, cambios y alineaciones. Es opcional: hace falta una clave propia en `.env` (`HIGHLIGHTLY_API_KEY`, ver `.env.example`); sin ella todo lo demás funciona. El plan gratuito da 100 consultas al día, así que cada partido se pide una vez y se guarda; completar una temporada a medias lleva varios días. Sus datos tampoco se suben al repositorio.

Este es un proyecto personal que se usa en local. **El repositorio no incluye datos de las fuentes**: los tests usan partidos inventados.

## Tests

```sh
docker compose -f compose.test.yaml run --rm --build api
docker compose -f compose.test.yaml run --rm --build web
docker compose -f compose.test.yaml down
```
