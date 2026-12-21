package vrp.engine.model;

import java.time.LocalTime;
import java.util.Set;

/**
 * Vehículo de la flota.
 *
 * @param capacidad      carga máxima en unidades (la medida de siempre).
 * @param habilitaciones condiciones que cumple (ej. REFRIGERADO, CONGELADO). Vacío: solo lleva
 *                       entregas sin requisitos, que es lo que pasaba antes de existir este campo.
 * @param pesoMaxKg      peso máximo que carga, en kg. Null: sin límite de peso.
 * @param volumenMaxM3   volumen máximo que carga, en m³. Null: sin límite de volumen.
 * @param pausa          pausa del chofer a hora fija (ej. 13:00 a 14:00). Null: sin pausa. Si la
 *                       ruta está en marcha a esa hora, se detiene entre paradas (nunca en medio de
 *                       una entrega) y los horarios siguientes se corren.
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
        Set<String> habilitaciones,
        Double pesoMaxKg,
        Double volumenMaxM3,
        VentanaHoraria pausa) {

    public Vehiculo {
        if (maxViajes <= 0) maxViajes = 1;
        habilitaciones = Etiquetas.normalizar(habilitaciones);
    }

    /** Vehículo con habilitaciones, sin límites de peso ni volumen y sin pausa. */
    public Vehiculo(String id, String nombre, int capacidad, LocalTime horaSalida, LocalTime horaFin,
                    String depositoSalidaId, String depositoLlegadaId, int maxViajes, Set<String> habilitaciones) {
        this(id, nombre, capacidad, horaSalida, horaFin, depositoSalidaId, depositoLlegadaId, maxViajes,
                habilitaciones, null, null, null);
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
                nuevoDepositoLlegadaId, nuevosMaxViajes, habilitaciones, pesoMaxKg, volumenMaxM3, pausa);
    }

    /** Copia del vehículo con límites de peso y volumen (null: sin límite). */
    public Vehiculo conLimites(Double nuevoPesoMaxKg, Double nuevoVolumenMaxM3) {
        return new Vehiculo(id, nombre, capacidad, horaSalida, horaFin, depositoSalidaId,
                depositoLlegadaId, maxViajes, habilitaciones, nuevoPesoMaxKg, nuevoVolumenMaxM3, pausa);
    }

    /** Copia del vehículo con otra pausa (null: sin pausa). */
    public Vehiculo conPausa(VentanaHoraria nuevaPausa) {
        return new Vehiculo(id, nombre, capacidad, horaSalida, horaFin, depositoSalidaId,
                depositoLlegadaId, maxViajes, habilitaciones, pesoMaxKg, volumenMaxM3, nuevaPausa);
    }
}
