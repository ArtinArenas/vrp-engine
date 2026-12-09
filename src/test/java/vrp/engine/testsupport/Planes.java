package vrp.engine.testsupport;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.EstadoParada;
import vrp.engine.model.Vehiculo;
import vrp.engine.plan.Advertencia;
import vrp.engine.plan.EstadoPlan;
import vrp.engine.plan.Parada;
import vrp.engine.plan.PlanDeRuteo;
import vrp.engine.plan.RutaVehiculo;

/** Armado de planes de prueba sin pasar por el solver. */
public final class Planes {

    public static final LocalDate FECHA = LocalDate.of(2026, 10, 26);

    private Planes() {
    }

    /** Ruta con las entregas indicadas, una cada 15 minutos desde las 09:00. */
    public static RutaVehiculo ruta(Vehiculo vehiculo, Deposito deposito, List<Entrega> entregas) {
        List<Parada> paradas = new ArrayList<>();
        LocalDateTime eta = FECHA.atTime(9, 0);
        for (Entrega e : entregas) {
            paradas.add(Parada.entrega(paradas.size() + 1, e, EstadoParada.PENDIENTE, eta, 1000, 600, null));
            eta = eta.plusMinutes(15);
        }
        return new RutaVehiculo(vehiculo, deposito.coordenada(), null, deposito.coordenada(),
                FECHA.atTime(vehiculo.horaSalida()), eta, paradas,
                1000, 600, null, null, 1000.0 * (entregas.size() + 1), 600L * (entregas.size() + 1));
    }

    public static PlanDeRuteo plan(Deposito deposito, List<RutaVehiculo> rutas) {
        return plan(deposito, rutas, List.of(), EstadoPlan.VALIDO);
    }

    public static PlanDeRuteo plan(Deposito deposito, List<RutaVehiculo> rutas,
            List<Advertencia> advertencias, EstadoPlan estado) {
        double distancia = rutas.stream().mapToDouble(RutaVehiculo::distanciaTotalM).sum();
        long duracion = rutas.stream().mapToLong(RutaVehiculo::duracionTotalSeg).sum();
        return new PlanDeRuteo(1, FECHA, estado, List.of(deposito), rutas, List.of(), advertencias,
                distancia, duracion);
    }

    /** Cambia el estado de una parada sin tocar el resto (lo que hace la app ante eventos del chofer). */
    public static PlanDeRuteo conEstado(PlanDeRuteo plan, String entregaId, EstadoParada estado) {
        List<RutaVehiculo> rutas = new ArrayList<>();
        for (RutaVehiculo r : plan.rutas()) {
            List<Parada> paradas = new ArrayList<>();
            for (Parada p : r.paradas()) {
                paradas.add(p.entrega().id().equals(entregaId) ? p.conOrdenYEstado(p.orden(), estado) : p);
            }
            rutas.add(r.conParadas(paradas));
        }
        return new PlanDeRuteo(plan.version(), plan.fecha(), plan.estado(), plan.depositos(), rutas,
                plan.omisiones(), plan.advertencias(), plan.distanciaTotalM(), plan.duracionTotalSeg());
    }

    /** Hora del día como segundos, para CambiosJornada. */
    public static LocalDateTime aLas(int hora, int minuto) {
        return LocalDateTime.of(FECHA, LocalTime.of(hora, minuto));
    }
}
