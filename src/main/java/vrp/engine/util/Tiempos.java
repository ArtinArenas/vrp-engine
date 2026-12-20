package vrp.engine.util;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public final class Tiempos {

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("H:mm[:ss]");

    private Tiempos() {
    }

    /** Convierte texto "H:mm" o "H:mm:ss" en hora; devuelve null si está vacío. */
    public static LocalTime parseHora(String texto) {
        if (texto == null || texto.isBlank()) return null;
        return LocalTime.parse(texto.trim(), HORA);
    }

    /** Segundos transcurridos desde las 00:00 hasta la hora indicada. */
    public static long segundosDelDia(LocalTime hora) {
        return hora.toSecondOfDay();
    }

    /** Segundos de un dia completo. */
    public static final long DIA_SEG = 86_400L;

    /**
     * Fin de un rango horario en segundos desde las 00:00 del dia del rango: si {@code hasta} es
     * anterior a {@code desde}, el rango cruza la medianoche y termina al dia siguiente
     * (22:00 a 02:00 termina a las 26:00).
     */
    public static long segundosHasta(LocalTime desde, LocalTime hasta) {
        long fin = hasta.toSecondOfDay();
        return hasta.isBefore(desde) ? fin + DIA_SEG : fin;
    }

    /** True si el rango termina al dia siguiente ({@code hasta} anterior a {@code desde}). */
    public static boolean cruzaMedianoche(LocalTime desde, LocalTime hasta) {
        return desde != null && hasta != null && hasta.isBefore(desde);
    }
}
