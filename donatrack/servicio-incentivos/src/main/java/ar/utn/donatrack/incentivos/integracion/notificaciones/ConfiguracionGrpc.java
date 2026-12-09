package ar.utn.donatrack.incentivos.integracion.notificaciones;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "notificaciones.transporte", havingValue = "grpc")
public class ConfiguracionGrpc {
    @Bean(destroyMethod = "shutdown")
    public ManagedChannel notificacionesGrpcChannel(
            @Value("${notificaciones.grpc.host:localhost}") String host,
            @Value("${notificaciones.grpc.puerto:9094}") int puerto,
            @Value("${notificaciones.grpc.tls:false}") boolean tls) {
        var builder = ManagedChannelBuilder.forAddress(host, puerto);
        if (tls) builder.useTransportSecurity(); else builder.usePlaintext();
        return builder.build();
    }
}
