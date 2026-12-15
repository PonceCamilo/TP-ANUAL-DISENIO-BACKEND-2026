package ar.utn.donatrack.notificaciones.observabilidad;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.actuate.health.Status;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Entrega 7 · Monitoreo: qué canales tienen sus credenciales cargadas.
 *
 * No prueba la conexión con los proveedores (un health check que llame a Gmail o a
 * Twilio en cada sondeo gastaría cuota y haría caer la salud por una demora ajena).
 * Solo informa si hay con qué intentar el envío; la falla real la detecta SaludDeEnvios.
 * Nunca muestra los valores, solo si están o no.
 */
@Component("saludDeCanales")
public class SaludDeCanales implements HealthIndicator {

    private final boolean email;
    private final boolean discord;
    private final boolean sms;
    private final boolean whatsapp;

    public SaludDeCanales(@Value("${spring.mail.username:}") String usuarioMail,
                          @Value("${spring.mail.password:}") String claveMail,
                          @Value("${notificaciones.discord.webhook-url:}") String webhookDiscord,
                          @Value("${twilio.account-sid:}") String sidTwilio,
                          @Value("${twilio.auth-token:}") String tokenTwilio,
                          @Value("${twilio.sms-from-number:}") String numeroSms,
                          @Value("${twilio.whatsapp-from-number:}") String numeroWhatsapp) {
        this.email = hay(usuarioMail) && hay(claveMail);
        this.discord = hay(webhookDiscord);
        this.sms = hay(sidTwilio) && hay(tokenTwilio) && hay(numeroSms);
        this.whatsapp = hay(sidTwilio) && hay(tokenTwilio) && hay(numeroWhatsapp);
    }

    @Override
    public Health health() {
        Map<String, Object> canales = new LinkedHashMap<>();
        canales.put("EMAIL", email ? "configurado" : "sin credenciales");
        canales.put("DISCORD", discord ? "configurado" : "sin credenciales");
        canales.put("SMS", sms ? "configurado" : "sin credenciales");
        canales.put("WHATSAPP", whatsapp ? "configurado" : "sin credenciales");
        boolean alguno = email || discord || sms || whatsapp;
        // Sin ningún canal el servicio recibe pedidos y los deja a todos FALLIDA.
        return Health.status(alguno ? Status.UP : SaludDeEnvios.DEGRADED)
                .withDetails(canales)
                .build();
    }

    private static boolean hay(String valor) {
        return valor != null && !valor.isBlank();
    }
}
