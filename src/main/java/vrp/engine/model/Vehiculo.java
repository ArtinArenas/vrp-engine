package vrp.engine.model;

import java.time.LocalTime;
import java.util.Set;

/**
 * Vehículo de la flota.
 *
 * @param habilitaciones condiciones que cumple (ej. REFRIGERADO, CONGELADO). Vacío: solo lleva
 *                       entregas sin requisitos, que es lo que pasaba antes de existir este campo.
 */
public record Vehiculo(
        String id,
        String nombre,
        int capacidad,
        LocalTime horaSalida,
        LocalTime horaFin,
        String depositoSalidaId,
        String depositoLlegadaId,
        int maxViajes,
        Set<String> habilitaciones) {

    public Vehiculo {
        if (maxViajes <= 0) maxViajes = 1;
        habilitaciones = Etiquetas.normalizar(habilitaciones);
    }

    /** Vehículo sin habilitaciones especiales. */
    public Vehiculo(String id, String nombre, int capacidad, LocalTime horaSalida, LocalTime horaFin,
                    String depositoSalidaId, String depositoLlegadaId, int maxViajes) {
        this(id, nombre, capacidad, horaSalida, horaFin, depositoSalidaId, depositoLlegadaId, maxViajes, Set.of());
    }

    /**
     * Retorna la hora de salida más temprana (horaSalida).
     * En multi-viaje, la primera salida es a esta hora.
     */
    public LocalTime horaSalidaMasTemprana() {
        return horaSalida;
    }

    /** Verdadero si el vehículo cumple todos los requisitos de la entrega. */
    public boolean puedeLlevar(Entrega entrega) {
        return habilitaciones.containsAll(entrega.requisitos());
    }

    /** Copia del vehículo con otro depósito de llegada y otra cantidad de viajes. */
    public Vehiculo con(String nuevoDepositoLlegadaId, int nuevosMaxViajes) {
        return new Vehiculo(id, nombre, capacidad, horaSalida, horaFin, depositoSalidaId,
                nuevoDepositoLlegadaId, nuevosMaxViajes, habilitaciones);
    }
}
