package com.futbolrag.api;

import java.time.Clock;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ Ajustes.class, AjustesTextos.class })
class ConfiguracionFutbol {

	@Bean
	Clock reloj() {
		return Clock.systemUTC();
	}

}
