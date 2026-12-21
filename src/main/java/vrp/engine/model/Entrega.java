package vrp.engine.model;

import java.util.Set;

/**
 * Entrega a planificar.
 *
 * @param requisitos condiciones que debe cumplir el vehículo (ej. CONGELADO). Vacío: cualquier
 *                   vehículo puede llevarla, como antes de existir este campo.
 * @param pesoKg     peso de la carga en kg (0: no se controla el peso).
 * @param volumenM3  volumen de la carga en m³ (0: no se controla el volumen).
 */
public record Entrega(
        String id,
        String nombre,
        Coordenada coordenada,
        int demanda,
        int servicioMin,
        VentanaHoraria ventana,
        int prioridad,
        Set<String> requisitos,
        double pesoKg,
        double volumenM3) {

    public Entrega {
        if (coordenada == null) throw new IllegalArgumentException("Coordenada es obligatoria para Entrega");
        if (prioridad <= 0) prioridad = 1;
        requisitos = Etiquetas.normalizar(requisitos);
    }

    /** Entrega con requisitos, sin peso ni volumen (solo cuenta la demanda en unidades). */
    public Entrega(String id, String nombre, Coordenada coordenada, int demanda, int servicioMin,
                   VentanaHoraria ventana, int prioridad, Set<String> requisitos) {
        this(id, nombre, coordenada, demanda, servicioMin, ventana, prioridad, requisitos, 0, 0);
    }

    /** Entrega sin requisitos de vehículo. */
    public Entrega(String id, String nombre, Coordenada coordenada, int demanda, int servicioMin,
                   VentanaHoraria ventana, int prioridad) {
        this(id, nombre, coordenada, demanda, servicioMin, ventana, prioridad, Set.of());
    }

    /** Copia de la entrega con las coordenadas indicadas. */
    public Entrega conCoordenada(Coordenada nueva) {
        return new Entrega(id, nombre, nueva, demanda, servicioMin, ventana, prioridad, requisitos, pesoKg, volumenM3);
    }
}
