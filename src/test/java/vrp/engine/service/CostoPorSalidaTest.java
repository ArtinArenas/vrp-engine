package vrp.engine.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.plan.PlanDeRuteo;
import vrp.engine.plan.RutaVehiculo;
import vrp.engine.resultado.PlanGenerado;
import vrp.engine.routing.RoutingMatrixProvider;
import vrp.engine.solver.Objetivo;
import vrp.engine.solver.OrToolsVrpSolver;
import vrp.engine.solver.ParametrosSolver;
import vrp.engine.testsupport.GeometriaFija;
import vrp.engine.testsupport.MatrizFija;
import vrp.engine.testsupport.MatrizUniforme;
import vrp.engine.testsupport.Problemas;

/** Cada salida de un vehículo cuesta, más cuanto más grande es: menos salidas y el más chico que alcanza. */
class CostoPorSalidaTest {

    private static final Deposito D1 = Problemas.deposito("D1", -34.60, -58.50);

    private static PlanDeRuteo planificar(RoutingMatrixProvider matriz, List<Entrega> entregas, Vehiculo... vehiculos) {
        Planificador planificador = new Planificador(matriz, GeometriaFija.correcta(), new OrToolsVrpSolver(),
                new ParametrosSolver(Objetivo.DISTANCIA, 2, 10_000_000L, 0L, true));
        ProblemaVRP problema = Problemas.problema(D1, entregas, vehiculos);
        return ((PlanGenerado) planificador.planificar(problema, Map.of(), null, 1)).plan();
    }

    private static Entrega entrega(String id, double lat) {
        return new Entrega(id, id, Problemas.c(lat, -58.51), 1, 5, null, 1);
    }

    private static Vehiculo vehiculo(String id, int capacidad) {
        return new Vehiculo(id, id, capacidad, LocalTime.of(8, 0), LocalTime.of(18, 0), null, null, 1, Set.of());
    }

    private static List<String> usados(PlanDeRuteo plan) {
        return plan.rutas().stream().filter(r -> !r.paradas().isEmpty())
                .map(r -> r.vehiculo().id()).distinct().toList();
    }

    @Test
    void conLaMismaDistanciaUsaElVehiculoMasChicoQueAlcanza() {
        PlanDeRuteo plan = planificar(MatrizUniforme.de(1_000, 600),
                List.of(entrega("E1", -34.61)), vehiculo("GRANDE", 100), vehiculo("CHICO", 10));

        assertEquals(List.of("CHICO"), usados(plan));
    }

    @Test
    void noSacaOtroVehiculoParaAhorrarPocosKilometros() {
        // D-E1 y D-E2: 1 km; E1-E2: 3 km. En un vehiculo son 5 km; en dos, 4 km. La salida extra
        // cuesta mas que el kilometro que se ahorra.
        double[][] d = {{0, 1_000, 1_000}, {1_000, 0, 3_000}, {1_000, 3_000, 0}};
        long[][] t = {{0, 120, 120}, {120, 0, 360}, {120, 360, 0}};
        PlanDeRuteo plan = planificar(new MatrizFija(d, t),
                List.of(entrega("E1", -34.61), entrega("E2", -34.62)), vehiculo("A", 10), vehiculo("B", 10));

        assertEquals(1, usados(plan).size(), usados(plan).toString());
        assertTrue(plan.omisiones().isEmpty());
    }

    @Test
    void siElChicoNoAlcanzaUsaElGrande() {
        Entrega pesada = new Entrega("E1", "E1", Problemas.c(-34.61, -58.51), 50, 5, null, 1);
        PlanDeRuteo plan = planificar(MatrizUniforme.de(1_000, 600), List.of(pesada),
                vehiculo("CHICO", 10), vehiculo("GRANDE", 100));

        assertEquals(List.of("GRANDE"), usados(plan));
        RutaVehiculo ruta = plan.rutas().stream().filter(r -> !r.paradas().isEmpty()).findFirst().orElseThrow();
        assertEquals(1, ruta.paradas().size());
    }
}
