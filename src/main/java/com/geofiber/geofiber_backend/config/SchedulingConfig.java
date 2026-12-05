package com.geofiber.geofiber_backend.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Liga as tarefas agendadas (limpeza dos sandboxes vencidos). */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
