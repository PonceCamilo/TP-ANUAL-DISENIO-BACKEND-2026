package ar.utn.donatrack.logistica.limite;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Entrega 7 · Rate limiting: configuración (prefijo logistica.limite).
 *
 * Una política por tipo de pedido, porque no cuestan lo mismo ni los hace la misma
 * cantidad de veces quien usa el sistema normalmente:
 *
 *   lectura     GET de la flota, las rutas y las entregas (pantallas y mapa)
 *   escritura   alta de camiones, iniciar ruta, confirmar o marcar entregas...
 *   ubicacion   la posición de un camión: el front la manda cada 30 s, así que
 *               6 por minuto alcanza y sobra. Se cuenta POR CAMIÓN, no por usuario.
 *   servicio    el broker pidiendo planificaciones con la clave entre servicios
 *   anonimo     pedidos sin token (Swagger, el callback del proveedor de ruteo):
 *               por IP y más chico, porque nadie se identificó
 *
 * Los valores son "ráfaga" (capacidad) y "promedio sostenido" (reposición por minuto).
 */
@Component
@ConfigurationProperties(prefix = "logistica.limite")
public class LimiteProperties {

    /** Apagarlo es posible (por ejemplo, para una prueba de carga), pero no es el valor por defecto. */
    private boolean habilitado = true;
    /** Tope de clientes distintos con estado en memoria, por política. */
    private int maximoClaves = 10_000;
    private Politica lectura = new Politica(120, 120);
    private Politica escritura = new Politica(30, 30);
    private Politica ubicacion = new Politica(6, 6);
    private Politica servicio = new Politica(60, 60);
    private Politica anonimo = new Politica(60, 60);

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

    public Politica getEscritura() {
        return escritura;
    }

    public void setEscritura(Politica escritura) {
        this.escritura = escritura;
    }

    public Politica getUbicacion() {
        return ubicacion;
    }

    public void setUbicacion(Politica ubicacion) {
        this.ubicacion = ubicacion;
    }

    public Politica getServicio() {
        return servicio;
    }

    public void setServicio(Politica servicio) {
        this.servicio = servicio;
    }

    public Politica getAnonimo() {
        return anonimo;
    }

    public void setAnonimo(Politica anonimo) {
        this.anonimo = anonimo;
    }
}
