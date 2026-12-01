package ar.utn.donatrack.incentivos.limite;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(LimiteProperties.class)
public class ConfiguracionLimites {
    @Bean
    public FiltroLimiteSolicitudes filtroLimiteSolicitudes(LimiteProperties propiedades, MeterRegistry metricas, ObjectMapper json) {
        return new FiltroLimiteSolicitudes(propiedades, metricas, json);
    }
}
