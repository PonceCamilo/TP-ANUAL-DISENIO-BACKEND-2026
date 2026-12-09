package ar.utn.donatrack.donaciones.util;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * Las cantidades de los bienes y de las necesidades.
 *
 * En kilos y litros se aceptan hasta 2 decimales (4,5 kg de harina, 12,25 litros de leche); en unidades, solo
 * enteros (no hay 3,4 mesas). Se guardan como BigDecimal y no como double: double tiene errores de redondeo
 * (0,1 + 0,2 no da 0,3), y al sumar lo recibido por una necesidad esos errores se acumulan.
 *
 * Qué unidad admite decimales lo dice Categoria.Unidades; acá están las operaciones sobre el número.
 */
public final class Cantidades {

    /** Cuántos decimales se aceptan en kilos y litros. Es la escala de las columnas numeric(12,2). */
    public static final int DECIMALES = 2;

    private static final Locale ARGENTINA = Locale.forLanguageTag("es-AR");

    private Cantidades() {
    }

    /** Si no tiene parte decimal: 3 y 3,00 sí; 3,4 no. Sin cantidad, no hay nada que objetar. */
    public static boolean esEntera(BigDecimal cantidad) {
        return cantidad == null || cantidad.stripTrailingZeros().scale() <= 0;
    }

    /** Si tiene como mucho 2 decimales significativos (4,50 cuenta como 4,5). */
    public static boolean tieneDecimalesPermitidos(BigDecimal cantidad) {
        return cantidad == null || cantidad.stripTrailingZeros().scale() <= DECIMALES;
    }

    /**
     * Sin ceros de más, para las respuestas: la base devuelve 20.00 y 4.50, y en el JSON tiene que salir 20 y 4.5.
     * Nunca en notación científica (stripTrailingZeros deja 20 como 2E+1).
     */
    public static BigDecimal normalizar(BigDecimal cantidad) {
        if (cantidad == null) {
            return null;
        }
        BigDecimal sinCeros = cantidad.stripTrailingZeros();
        return sinCeros.scale() < 0 ? sinCeros.setScale(0) : sinCeros;
    }

    /** Para los textos que lee una persona (avisos, resumen para Logística): "20", "4,5", "1.250,75". */
    public static String enTexto(BigDecimal cantidad) {
        if (cantidad == null) {
            return "0";
        }
        DecimalFormat formato = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(ARGENTINA));
        return formato.format(cantidad);
    }
}
