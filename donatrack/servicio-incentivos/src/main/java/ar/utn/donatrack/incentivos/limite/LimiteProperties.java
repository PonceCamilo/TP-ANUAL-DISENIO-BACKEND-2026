package ar.utn.donatrack.incentivos.limite;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@ConfigurationProperties(prefix = "incentivos.limite")
public class LimiteProperties {
    private boolean habilitado = true;
    private int maximoClaves = 10000;
    private Politica lectura = new Politica(120, 120);
    private Politica escritura = new Politica(30, 30);
    private Politica integracion = new Politica(600, 600);
    public boolean isHabilitado() { return habilitado; }
    public void setHabilitado(boolean valor) { habilitado = valor; }
    public int getMaximoClaves() { return maximoClaves; }
    public void setMaximoClaves(int valor) {
        if (valor < 1) throw new IllegalArgumentException("maximo-claves debe ser positivo");
        maximoClaves = valor;
    }
    public Politica getLectura() { return lectura; }
    public void setLectura(Politica valor) { lectura = valor; }
    public Politica getEscritura() { return escritura; }
    public void setEscritura(Politica valor) { escritura = valor; }
    public Politica getIntegracion() { return integracion; }
    public void setIntegracion(Politica valor) { integracion = valor; }
    public static class Politica {
        private int capacidad;
        private double reposicionPorMinuto;
        public Politica() { this(120, 120); }
        public Politica(int capacidad, double reposicion) { this.capacidad = capacidad; this.reposicionPorMinuto = reposicion; }
        public int getCapacidad() { return capacidad; }
        public void setCapacidad(int valor) {
            if (valor < 1) throw new IllegalArgumentException("capacidad debe ser positiva");
            capacidad = valor;
        }
        public double getReposicionPorMinuto() { return reposicionPorMinuto; }
        public void setReposicionPorMinuto(double valor) {
            if (!Double.isFinite(valor) || valor <= 0) throw new IllegalArgumentException("reposicion debe ser positiva");
            reposicionPorMinuto = valor;
        }
    }
}
