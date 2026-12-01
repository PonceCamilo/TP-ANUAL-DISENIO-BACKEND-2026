package ar.utn.donatrack.incentivos.observabilidad;

public record EventoIncentivo(Tipo tipo) {
    public enum Tipo { MISION_COMPLETADA, INSIGNIA_OTORGADA, CATEGORIA_CAMBIADA }
}
