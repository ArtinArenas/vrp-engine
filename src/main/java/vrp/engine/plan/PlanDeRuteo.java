package vrp.engine.plan;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import vrp.engine.model.Deposito;
import vrp.engine.model.EstadoParada;
import vrp.engine.model.Vehiculo;
import vrp.engine.routing.FuenteTiempos;

/**
 * @param fuentes proveedores que dieron los tiempos y distancias; vacía en planes guardados antes de
 *                que existiera este dato
 */
public record PlanDeRuteo(
        int version,
        LocalDate fecha,
        EstadoPlan estado,
        List<Deposito> depositos,
        List<RutaVehiculo> rutas,
        List<Omision> omisiones,
        List<Advertencia> advertencias,
        double distanciaTotalM,
        long duracionTotalSeg,
        List<FuenteTiempos> fuentes) {

    public PlanDeRuteo {
        depositos = depositos == null ? List.of() : List.copyOf(depositos);
        rutas = rutas == null ? List.of() : List.copyOf(rutas);
        omisiones = omisiones == null ? List.of() : List.copyOf(omisiones);
        advertencias = advertencias == null ? List.of() : List.copyOf(advertencias);
        fuentes = fuentes == null ? List.of() : List.copyOf(fuentes);
    }

    /** Plan sin datos de los proveedores. */
    public PlanDeRuteo(int version, LocalDate fecha, EstadoPlan estado, List<Deposito> depositos,
                       List<RutaVehiculo> rutas, List<Omision> omisiones, List<Advertencia> advertencias,
                       double distanciaTotalM, long duracionTotalSeg) {
        this(version, fecha, estado, depositos, rutas, omisiones, advertencias, distanciaTotalM, duracionTotalSeg,
                List.of());
    }

    /** Copia del plan con los proveedores que dieron sus tiempos. */
    public PlanDeRuteo conFuentes(List<FuenteTiempos> nuevas) {
        return new PlanDeRuteo(version, fecha, estado, depositos, rutas, omisiones, advertencias,
                distanciaTotalM, duracionTotalSeg, nuevas);
    }

    /** Copia del plan con otro número de versión. */
    public PlanDeRuteo conVersion(int nueva) {
        return new PlanDeRuteo(nueva, fecha, estado, depositos, rutas, omisiones, advertencias,
                distanciaTotalM, duracionTotalSeg, fuentes);
    }

    /** Busca un depósito del plan por id; devuelve null si no existe. */
    public Deposito deposito(String id) {
        if (id == null) return null;
        for (Deposito d : depositos) {
            if (id.equals(d.id())) return d;
        }
        return null;
    }

    /** Depósito de salida del vehículo; si no declara uno, usa el primero del plan. */
    public Deposito depositoSalida(Vehiculo v) {
        if (v.depositoSalidaId() == null) return depositos.isEmpty() ? null : depositos.get(0);
        return deposito(v.depositoSalidaId());
    }

    /** Depósito de llegada del vehículo; si no declara uno, usa el de salida. */
    public Deposito depositoLlegada(Vehiculo v) {
        if (v.depositoLlegadaId() == null) return depositoSalida(v);
        return deposito(v.depositoLlegadaId());
    }

    /** Copia del plan con otro estado general. */
    public PlanDeRuteo conEstado(EstadoPlan nuevo) {
        return new PlanDeRuteo(version, fecha, nuevo, depositos, rutas, omisiones, advertencias,
                distanciaTotalM, duracionTotalSeg, fuentes);
    }

    /** Busca la parada de una entrega en cualquier ruta del plan. */
    public Optional<Parada> parada(String entregaId) {
        if (entregaId == null) return Optional.empty();
        for (RutaVehiculo r : rutas) {
            for (Parada p : r.paradas()) {
                if (entregaId.equals(p.entidadId())) return Optional.of(p);
            }
        }
        return Optional.empty();
    }

    /** Plan nuevo donde se reemplaza la parada de una entrega; las demás rutas quedan idénticas. */
    public PlanDeRuteo conParadaCambiada(String entregaId, UnaryOperator<Parada> cambio) {
        List<RutaVehiculo> nuevas = new ArrayList<>();
        boolean encontrada = false;
        for (RutaVehiculo r : rutas) {
            int indice = -1;
            if (!encontrada) {
                for (int i = 0; i < r.paradas().size(); i++) {
                    if (entregaId != null && entregaId.equals(r.paradas().get(i).entidadId())) {
                        indice = i;
                        break;
                    }
                }
            }
            if (indice < 0) {
                nuevas.add(r);
                continue;
            }
            List<Parada> paradas = new ArrayList<>(r.paradas());
            paradas.set(indice, cambio.apply(paradas.get(indice)));
            nuevas.add(r.conParadas(paradas));
            encontrada = true;
        }
        if (!encontrada) {
            throw new IllegalArgumentException("La entrega " + entregaId + " no pertenece a ninguna ruta del plan");
        }
        return new PlanDeRuteo(version, fecha, estado, depositos, nuevas, omisiones, advertencias,
                distanciaTotalM, duracionTotalSeg, fuentes);
    }

    /** Cambia el estado de una parada por evento del chofer (en camino, entregado, cancelado); rechaza reabrir estados cerrados. */
    public PlanDeRuteo conEstadoDeParada(String entregaId, EstadoParada nuevo) {
        if (nuevo == EstadoParada.REPROGRAMADO || nuevo == EstadoParada.DEVOLVER_A_DEPOSITO) {
            throw new IllegalArgumentException("El estado " + nuevo.name().toLowerCase()
                    + " se aplica con Reoptimizador y CambiosJornada, porque recalcula la ruta");
        }
        Parada actual = parada(entregaId).orElseThrow(() -> new IllegalArgumentException(
                "La entrega " + entregaId + " no pertenece a ninguna ruta del plan"));
        if (actual.estado() == nuevo) return this;
        if (actual.estado().cerrado()) {
            throw new IllegalArgumentException("La entrega " + entregaId + " esta en estado "
                    + actual.estado().name().toLowerCase() + " y no puede reabrirse");
        }
        return conParadaCambiada(entregaId, p -> p.conOrdenYEstado(p.orden(), nuevo));
    }
}
