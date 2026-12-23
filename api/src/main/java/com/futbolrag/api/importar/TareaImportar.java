package com.futbolrag.api.importar;

import java.util.concurrent.TimeUnit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** A los 10 segundos de arrancar y luego cada hora mira si toca importar. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "futbol.importar.activo", havingValue = "true")
class TareaImportar {

	private final Importador importador;

	TareaImportar(Importador importador) {
		this.importador = importador;
	}

	@Scheduled(initialDelay = 10, fixedDelay = 3600, timeUnit = TimeUnit.SECONDS)
	void revisar() {
		importador.importarLoQueToque();
	}

}
