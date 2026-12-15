package ar.utn.donatrack.notificaciones.limite;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Entrega 7 · Rate limiting: configuración (prefijo notificaciones.limite).
 *
 * Dos políticas porque el costo de cada solicitud es distinto: leer notificaciones es
 * una consulta barata; enviar dispara un SMTP o una llamada a Twilio, que cuestan plata
 * y tienen cuota propia. Por eso el envío se limita más.
 */
@Component
@ConfigurationProperties(prefix = "notificaciones.limite")
public class LimiteProperties {

    /** Apagarlo es posible (por ejemplo, para una prueba de carga), pero no es el valor por defecto. */
    private boolean habilitado = true;
    /** Tope de clientes distintos con estado en memoria. */
    private int maximoClaves = 10_000;
    private Politica lectura = new Politica(120, 120);
    private Politica envio = new Politica(60, 60);

    public static class Politica {
        /** Ráfaga máxima: fichas que caben en la cubeta. */
        private int capacidad;
        /** Fichas que se reponen por minuto: el promedio sostenido permitido. */
        private double reposicionPorMinuto;

        public Politica() {
        }

        public Politica(int capacidad, double reposicionPorMinuto) {
            this.capacidad = capacidad;
            this.reposicionPorMinuto = reposicionPorMinuto;
        }

        public int getCapacidad() {
            return capacidad;
        }

        public void setCapacidad(int capacidad) {
            this.capacidad = capacidad;
        }

        public double getReposicionPorMinuto() {
            return reposicionPorMinuto;
        }

        public void setReposicionPorMinuto(double reposicionPorMinuto) {
            this.reposicionPorMinuto = reposicionPorMinuto;
        }
    }

    public boolean isHabilitado() {
        return habilitado;
    }

    public void setHabilitado(boolean habilitado) {
        this.habilitado = habilitado;
    }

    public int getMaximoClaves() {
        return maximoClaves;
    }

    public void setMaximoClaves(int maximoClaves) {
        this.maximoClaves = maximoClaves;
    }

    public Politica getLectura() {
        return lectura;
    }

    public void setLectura(Politica lectura) {
        this.lectura = lectura;
    }

    public Politica getEnvio() {
        return envio;
    }

    public void setEnvio(Politica envio) {
        this.envio = envio;
    }
}
