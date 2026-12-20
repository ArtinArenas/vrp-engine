package vrp.engine.model;

import java.util.Collection;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Normaliza las etiquetas de compatibilidad (habilitaciones de un vehículo, requisitos de una
 * entrega): sin espacios alrededor, en mayúsculas y sin vacíos. Nulo equivale a ninguna.
 */
public final class Etiquetas {

    private Etiquetas() {
    }

    /** Conjunto inmutable y ordenado de etiquetas normalizadas. */
    public static Set<String> normalizar(Collection<String> etiquetas) {
        if (etiquetas == null || etiquetas.isEmpty()) return Set.of();
        SortedSet<String> resultado = new TreeSet<>();
        for (String e : etiquetas) {
            if (e == null) continue;
            String limpia = e.trim().toUpperCase(Locale.ROOT);
            if (!limpia.isEmpty()) resultado.add(limpia);
        }
        return resultado.isEmpty() ? Set.of() : Collections.unmodifiableSortedSet(resultado);
    }

    /** Lee etiquetas separadas por coma, punto y coma o barra vertical ("FRIO, CONGELADO"). */
    public static Set<String> desdeTexto(String texto) {
        if (texto == null || texto.isBlank()) return Set.of();
        return normalizar(java.util.Arrays.asList(texto.split("[,;|]")));
    }
}
