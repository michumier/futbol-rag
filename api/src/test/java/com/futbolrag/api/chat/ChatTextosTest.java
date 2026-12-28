package com.futbolrag.api.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import com.futbolrag.api.Articulo;
import com.futbolrag.api.chat.Contrato.Fin;
import com.futbolrag.api.chat.Contrato.Fuentes;
import com.futbolrag.api.chat.Contrato.Llamada;
import com.futbolrag.api.chat.Contrato.Peticion;
import com.futbolrag.api.chat.Contrato.Texto;
import com.futbolrag.api.chat.Contrato.Turno;
import com.futbolrag.api.futbol.Respuestas.Equipo;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** El camino de los textos dentro del chat, con los dos modelos falsos y un artículo inventado. */
@SpringBootTest(properties = { "futbol.chat.api-key=falsa", "futbol.textos.modelo=local" })
@Import(ChatTextosTest.Falsos.class)
class ChatTextosTest {

	private static final String FUNDACION = "El club se fundó el 3 de abril de 1897 por iniciativa de Zutano Ejemplo, "
			+ "su primer presidente.";

	static class LocalFalso implements ModeloLocal {

		final List<Modelo.Entrada> recibidas = new CopyOnWriteArrayList<>();

		final ConcurrentLinkedQueue<Flux<String>> respuestas = new ConcurrentLinkedQueue<>();

		@Override
		public Flux<String> redactar(Modelo.Entrada entrada) {
			recibidas.add(entrada);
			return respuestas.remove();
		}

	}

	@TestConfiguration(proxyBeanMethods = false)
	static class Falsos {

		@Bean
		@Primary
		ModeloFalso modeloFalso() {
			return new ModeloFalso();
		}

		@Bean
		@Primary
		LocalFalso localFalso() {
			return new LocalFalso();
		}

	}

	@Autowired
	private Chat chat;

	@Autowired
	private ModeloFalso nvidia;

	@Autowired
	private LocalFalso local;

	@Autowired
	private JdbcClient jdbc;

	private final Nombres nombres = new Nombres(List.of(new Equipo("oviedo", "Real Oviedo", null),
			new Equipo("real-madrid", "Real Madrid", null), new Equipo("eibar", "Eibar", null)));

	private final List<Object> enviado = new ArrayList<>();

	@BeforeEach
	void preparar() {
		nvidia.limpiar();
		local.recibidas.clear();
		local.respuestas.clear();
		jdbc.sql("DELETE FROM articulo").update();
		jdbc.sql("INSERT INTO articulo (id, titulo, revision, texto, descargado) VALUES (?, ?, 77, ?, now())")
			.params(Articulo.OVIEDO.name(), Articulo.OVIEDO.titulo(), "== Historia ==\n" + FUNDACION)
			.update();
	}

	@AfterEach
	void vaciar() {
		jdbc.sql("DELETE FROM articulo").update();
	}

	private void preguntar(String pregunta, Turno... antes) {
		chat.responder(new Peticion(pregunta, null, List.of(antes)), nombres, new Chat.Salida() {

			@Override
			public void enviar(String evento, Object datos) {
				enviado.add(datos);
			}

			@Override
			public boolean cerrada() {
				return false;
			}

		});
	}

	private <T> List<T> de(Class<T> tipo) {
		return enviado.stream().filter(tipo::isInstance).map(tipo::cast).toList();
	}

	private String resultado() {
		return de(Fin.class).getFirst().resultado();
	}

	@Test
	void contestaConCitaYSinPasarPorNvidia() {
		local.respuestas.add(Flux.just("El club se fundó el 3 de ", "abril de 1897 [1]."));

		preguntar("¿Cuándo se fundó el Oviedo?");

		assertThat(resultado()).isEqualTo("respondida");
		assertThat(de(Texto.class)).extracting(Texto::texto).containsExactly("El club se fundó el 3 de abril de 1897.");
		var consulta = de(Fuentes.class).getFirst().consultas().getFirst();
		assertThat(consulta.parametros()).isEqualTo(Map.of("equipo", "oviedo"));
		assertThat(consulta.articulo().url()).isEqualTo("https://es.wikipedia.org/w/index.php?title=Real_Oviedo&oldid=77");
		assertThat(consulta.datos().getFirst().valor()).isEqualTo(FUNDACION);
		assertThat(nvidia.elegidas).isEmpty();
		assertThat(nvidia.redactadas).isEmpty();
	}

	@Test
	void siSeInventaAlgoRepiteYSiInsisteEnseñaElTexto() {
		local.respuestas.add(Flux.just("El club se fundó en 1950."));
		local.respuestas.add(Flux.just("Lo fundó Perengano en 1897."));

		preguntar("¿Cuándo se fundó el Oviedo?");

		assertThat(local.recibidas).extracting(Modelo.Entrada::temperatura).containsExactly(0.0, 0.4);
		assertThat(resultado()).isEqualTo("solo-datos");
		assertThat(de(Texto.class)).isEmpty();
		assertThat(de(Fuentes.class).getFirst().consultas().getFirst().datos()).hasSize(1);
	}

	@Test
	void siNoConstaLoDice() {
		local.respuestas.add(Flux.just("NO CONSTA"));

		preguntar("¿Quién compuso el himno del club?");

		assertThat(resultado()).isEqualTo("sin-datos");
		assertThat(de(Texto.class)).extracting(Texto::texto).containsExactly(Chat.NO_CONSTA);
		assertThat(de(Fuentes.class)).isEmpty();
	}

	@Test
	void conOllamaApagadoEnseñaElTextoYAvisa() {
		local.respuestas.add(Flux.error(new FalloModelo(FalloModelo.NO_DISPONIBLE, "de prueba")));

		preguntar("¿Cuándo se fundó el Oviedo?");

		assertThat(resultado()).isEqualTo("solo-datos");
		assertThat(de(Fuentes.class).getFirst().consultas().getFirst().origenes().getFirst().aviso())
			.isEqualTo(Textos.OLLAMA_APAGADO);
	}

	@Test
	void deOtroEquipoNoBuscaEnLosTextos() {
		nvidia.elecciones.add(Mono.just(List.of(new Modelo.Pedida("conversar", "{\"motivo\":\"sin_datos\"}"))));

		preguntar("¿En qué año se fundó el Eibar?");

		assertThat(local.recibidas).isEmpty();
		assertThat(resultado()).isEqualTo("sin-datos");
	}

	@Test
	void siNvidiaNoTieneConQueContestarSePruebaConLosTextos() {
		nvidia.elecciones.add(Mono.just(List.of(new Modelo.Pedida("conversar", "{\"motivo\":\"sin_datos\"}"))));
		local.respuestas.add(Flux.just("Zutano Ejemplo fue su primer presidente."));

		preguntar("Háblame de Zutano Ejemplo");

		assertThat(resultado()).isEqualTo("respondida");
	}

	@Test
	void unAnioAntiguoSeBuscaEnLosTextosYLoRelativoNo() {
		local.respuestas.add(Flux.just("El club se fundó por iniciativa de Zutano Ejemplo."));
		preguntar("¿Qué pasó con el Oviedo en 1897?");
		assertThat(resultado()).isEqualTo("respondida");

		enviado.clear();
		preguntar("¿Cuántos puntos hizo el Oviedo la temporada pasada?");
		assertThat(de(Texto.class)).extracting(Texto::texto).containsExactly(Chat.NO_LO_SE);
	}

	@Test
	void loDeHistoriaTampocoSaleComoPreguntaAnterior() {
		var conCita = new Turno("¿Quién fue Zutano Ejemplo?", List.of(new Llamada("textos", Map.of("equipo", "oviedo"))));
		var sinRespuesta = new Turno("¿Quién fundó el club, Zutano?", List.of());

		preguntar("¿Cuántos puntos lleva el Oviedo?", conCita, sinRespuesta);

		assertThat(nvidia.elegidas).isNotEmpty().allMatch(e -> !e.usuario().contains("Zutano"));
		assertThat(nvidia.redactadas).allMatch(e -> !e.usuario().contains("Zutano"));
	}

	@Test
	void loSiguienteUsaElEquipoYLaPreguntaDeAntes() {
		local.respuestas.add(Flux.just("Zutano Ejemplo fue su primer presidente."));

		preguntar("¿Y quién fue el primer presidente?",
				new Turno("¿Cuándo se fundó el Oviedo?", List.of(new Llamada("textos", Map.of("equipo", "oviedo")))));

		assertThat(resultado()).isEqualTo("respondida");
		assertThat(local.recibidas.getFirst().usuario()).contains("Antes preguntó: ¿Cuándo se fundó el Oviedo?");
	}

}
