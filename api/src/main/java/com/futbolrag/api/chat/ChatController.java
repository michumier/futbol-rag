package com.futbolrag.api.chat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import com.futbolrag.api.Ajustes;
import com.futbolrag.api.chat.Contrato.Llamada;
import com.futbolrag.api.chat.Contrato.Peticion;
import com.futbolrag.api.chat.Contrato.Turno;
import com.futbolrag.api.futbol.ConsultasFutbol;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Comprueba la pregunta y la contesta poco a poco. Solo JSON y sin CORS: otra web no gasta la cuota. */
@RestController
class ChatController {

	private static final Logger log = LoggerFactory.getLogger(ChatController.class);

	static final int PREGUNTA_MAXIMO = 300;

	private static final int TURNOS_MAXIMO = 4;

	private static final int CONSULTAS_MAXIMO = 3;

	private static final int A_LA_VEZ = 2;

	private static class Rechazo extends RuntimeException {

		final HttpStatus estado;

		final String titulo;

		Rechazo(HttpStatus estado, String titulo, String detalle) {
			super(detalle);
			this.estado = estado;
			this.titulo = titulo;
		}

	}

	private final Chat chat;

	private final Herramientas herramientas;

	private final ConsultasFutbol consultas;

	private final Ajustes.Chat ajustes;

	private final Semaphore plazas = new Semaphore(A_LA_VEZ);

	private final ScheduledExecutorService latidos = Executors.newSingleThreadScheduledExecutor(
			Thread.ofPlatform().daemon().name("chat-latido").factory());

	ChatController(Chat chat, Herramientas herramientas, ConsultasFutbol consultas, Ajustes ajustes) {
		this.chat = chat;
		this.herramientas = herramientas;
		this.consultas = consultas;
		this.ajustes = ajustes.chat();
	}

	@PreDestroy
	void parar() {
		latidos.shutdownNow();
	}

	@PostMapping(path = "/api/chat", consumes = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<SseEmitter> preguntar(@RequestHeader(value = "Host", required = false) String host,
			@RequestBody Peticion peticion) {
		comprobarAnfitrion(host);
		comprobarTextos(peticion);
		if (!plazas.tryAcquire()) {
			throw new Rechazo(HttpStatus.TOO_MANY_REQUESTS, "Chat ocupado",
					"Hay otras respuestas en marcha. Prueba en unos segundos");
		}
		boolean empezada = false;
		try {
			Nombres nombres = null;
			Peticion limpia = null;
			try {
				nombres = new Nombres(consultas.equipos());
				limpia = comprobarConsultas(peticion, nombres);
			}
			catch (DataAccessException ex) {
				log.error("Chat: no se pueden leer los datos", ex);
			}
			SseEmitter emisor = new SseEmitter(ajustes.esperaTotal().toMillis() + 30_000);
			contestar(limpia, nombres, emisor);
			empezada = true;
			return ResponseEntity.ok().header("X-Accel-Buffering", "no").body(emisor);
		}
		finally {
			if (!empezada) {
				plazas.release();
			}
		}
	}

	/** En un hilo virtual. Sin {@code peticion} es que la base de datos no responde. */
	private void contestar(Peticion peticion, Nombres nombres, SseEmitter emisor) {
		SalidaSse salida = new SalidaSse(emisor);
		emisor.onError(error -> salida.cerrada = true);
		emisor.onTimeout(() -> salida.cerrada = true);
		emisor.onCompletion(() -> salida.cerrada = true);
		long cada = ajustes.latido().toMillis();
		// Al fallar un latido se sabe que la pestaña se cerró.
		ScheduledFuture<?> latido = latidos.scheduleAtFixedRate(salida::latir, cada, cada, TimeUnit.MILLISECONDS);
		Thread.ofVirtual().name("chat").start(() -> {
			try {
				if (peticion == null) {
					Chat.error(salida, "base-de-datos");
				}
				else {
					chat.responder(peticion, nombres, salida);
				}
			}
			finally {
				latido.cancel(false);
				plazas.release();
				emisor.complete();
			}
		});
	}

	private static final class SalidaSse implements Chat.Salida {

		private final SseEmitter emisor;

		volatile boolean cerrada;

		SalidaSse(SseEmitter emisor) {
			this.emisor = emisor;
		}

		@Override
		public void enviar(String evento, Object datos) {
			escribir(SseEmitter.event().name(evento).data(datos, MediaType.APPLICATION_JSON));
		}

		@Override
		public boolean cerrada() {
			return cerrada;
		}

		void latir() {
			try {
				escribir(SseEmitter.event().comment(" sigo"));
			}
			catch (Cancelado ex) {
				// Ya queda marcada como cerrada.
			}
		}

		private synchronized void escribir(SseEmitter.SseEventBuilder evento) {
			if (cerrada) {
				throw new Cancelado();
			}
			try {
				emisor.send(evento);
			}
			catch (IOException | IllegalStateException ex) {
				cerrada = true;
				throw new Cancelado();
			}
		}

	}

	/**
	 * Solo si la página se ha abierto con un nombre nuestro. Un dominio ajeno que apunte a este
	 * ordenador se saltaría la falta de CORS, pero su nombre llega en {@code Host}.
	 */
	private void comprobarAnfitrion(String host) {
		// Sin el puerto; en «[::1]:8090» los dos puntos de dentro no cuentan.
		String nombre = host == null ? "" : host.replaceFirst(":\\d*$", "").toLowerCase(Locale.ROOT);
		if (!ajustes.anfitriones().contains(nombre)) {
			throw new Rechazo(HttpStatus.FORBIDDEN, "Origen no permitido", "El chat solo atiende a este ordenador");
		}
	}

	private static void comprobarTextos(Peticion peticion) {
		comprobarPregunta(peticion.pregunta());
		if (peticion.historial() == null || peticion.historial().size() > TURNOS_MAXIMO) {
			throw noValida("El historial puede tener " + TURNOS_MAXIMO + " turnos como mucho");
		}
		for (Turno turno : peticion.historial()) {
			if (turno == null || turno.consultas() == null || turno.consultas().size() > CONSULTAS_MAXIMO) {
				throw noValida("Cada turno lleva como mucho " + CONSULTAS_MAXIMO + " consultas");
			}
			comprobarPregunta(turno.pregunta());
		}
	}

	private static void comprobarPregunta(String pregunta) {
		String texto = pregunta == null ? "" : pregunta.strip();
		if (texto.isEmpty()) {
			throw noValida("Falta la pregunta");
		}
		if (texto.codePointCount(0, texto.length()) > PREGUNTA_MAXIMO) {
			throw noValida("La pregunta puede tener " + PREGUNTA_MAXIMO + " caracteres como mucho");
		}
	}

	/** Las consultas del historial pasan la misma revisión que las del modelo, y con ids que existen. */
	private Peticion comprobarConsultas(Peticion peticion, Nombres nombres) {
		if (peticion.equipo() != null && nombres.equipo(peticion.equipo()) == null) {
			throw noValida("No existe el equipo de la página");
		}
		List<Turno> turnos = new ArrayList<>();
		for (Turno turno : peticion.historial()) {
			List<Llamada> llamadas = new ArrayList<>();
			for (Llamada llamada : turno.consultas()) {
				Llamada limpia = llamada == null ? null : Textos.es(llamada)
						? Textos.validar(llamada)
							.filter(l -> l.parametros().get("equipo") == null
									|| nombres.equipo(l.parametros().get("equipo")) != null)
							.orElse(null)
						: herramientas.validar(llamada.herramienta(), llamada.parametros())
							.filter(l -> !Charla.es(l))
							.filter(herramientas::completa)
							.filter(l -> Herramientas.DE_EQUIPO.stream()
								.map(l.parametros()::get)
								.allMatch(id -> id == null || nombres.equipo(id) != null))
							.orElse(null);
				if (limpia == null) {
					throw noValida("El historial tiene una consulta que no existe");
				}
				llamadas.add(limpia);
			}
			turnos.add(new Turno(turno.pregunta().strip(), llamadas));
		}
		return new Peticion(peticion.pregunta().strip(), peticion.equipo(), turnos);
	}

	private static Rechazo noValida(String detalle) {
		return new Rechazo(HttpStatus.BAD_REQUEST, "Pregunta no válida", detalle);
	}

	@ExceptionHandler(Rechazo.class)
	ResponseEntity<ProblemDetail> rechazar(Rechazo rechazo) {
		ProblemDetail problema = ProblemDetail.forStatusAndDetail(rechazo.estado, rechazo.getMessage());
		problema.setTitle(rechazo.titulo);
		return ResponseEntity.status(rechazo.estado).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problema);
	}

}
