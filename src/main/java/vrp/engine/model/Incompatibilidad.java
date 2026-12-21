package vrp.engine.model;

import java.util.Locale;
import java.util.Set;

/**
 * Dos clases de carga que no pueden viajar juntas en un mismo viaje (ej. TOXICO y ALIMENTO). Vale en
 * los dos sentidos: da igual el orden en que se declaren. Una entrega tiene clases ({@link
 * Entrega#clases()}); dos entregas son incompatibles si una tiene una clase del par y la otra la otra.
 *
 * <p>Las clases se normalizan igual que las demás etiquetas (mayúsculas, sin espacios alrededor) y se
 * guardan ordenadas, así el mismo par declarado al revés es igual.
 */
public record Incompatibilidad(String clase, String otra) {

    public Incompatibilidad {
        String a = normalizar(clase);
        String b = normalizar(otra);
        if (a.equals(b)) {
            throw new IllegalArgumentException("Una clase no puede ser incompatible consigo misma: " + a);
        }
        if (a.compareTo(b) > 0) {
            String t = a;
            a = b;
            b = t;
        }
        clase = a;
        otra = b;
    }

    /** Verdadero si una entrega con las clases {@code a} no puede viajar con una con las clases {@code b}. */
    public boolean separa(Set<String> a, Set<String> b) {
        return (a.contains(clase) && b.contains(otra)) || (a.contains(otra) && b.contains(clase));
    }

    /** Verdadero si alguna de las clases es parte del par. */
    public boolean involucra(Set<String> clases) {
        return clases.contains(clase) || clases.contains(otra);
    }

    private static String normalizar(String valor) {
        if (valor == null || valor.isBlank()) {
            throw new IllegalArgumentException("Las dos clases de una incompatibilidad son obligatorias");
        }
        return valor.trim().toUpperCase(Locale.ROOT);
    }
}
