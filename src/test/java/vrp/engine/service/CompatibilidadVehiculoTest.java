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
import vrp.engine.plan.EstadoPlan;
import vrp.engine.plan.MotivoOmision;
import vrp.engine.plan.Omision;
import vrp.engine.plan.PlanDeRuteo;
import vrp.engine.plan.RutaVehiculo;
import vrp.engine.resultado.PlanGenerado;
import vrp.engine.solver.Objetivo;
import vrp.engine.solver.OrToolsVrpSolver;
import vrp.engine.solver.ParametrosSolver;
import vrp.engine.testsupport.GeometriaFija;
import vrp.engine.testsupport.MatrizUniforme;
import vrp.engine.testsupport.Problemas;

/** Requisitos de las entregas (CONGELADO, etc.) contra habilitaciones de los vehículos. */
class CompatibilidadVehiculoTest {

    private static final Deposito D1 = Problemas.deposito("D1", -34.60, -58.50);

    private static Planificador planificador() {
        return new Planificador(MatrizUniforme.de(1_000, 600), GeometriaFija.correcta(), new OrToolsVrpSolver(),
                new ParametrosSolver(Objetivo.DISTANCIA, 2, 10_000_000L, 0L, true));
    }

    private static Entrega entrega(String id, int demanda, String... requisitos) {
        return new Entrega(id, id, Problemas.c(-34.61, -58.51), demanda, 5, null, 1, Set.of(requisitos));
    }

    private static Vehiculo vehiculo(String id, int capacidad, String... habilitaciones) {
        return new Vehiculo(id, id, capacidad, LocalTime.of(8, 0), LocalTime.of(18, 0), null, null, 1,
                Set.of(habilitaciones));
    }

    private static PlanDeRuteo planificar(List<Entrega> entregas, Vehiculo... vehiculos) {
        ProblemaVRP problema = Problemas.problema(D1, entregas, vehiculos);
        return ((PlanGenerado) planificador().planificar(problema, Map.of(), null, 1)).plan();
    }

    /** Vehículo que lleva la entrega en el plan, o null si quedó omitida. */
    private static String vehiculoDe(PlanDeRuteo plan, String entregaId) {
        for (RutaVehiculo r : plan.rutas()) {
            boolean lleva = r.paradas().stream()
                    .anyMatch(p -> p.entrega() != null && p.entrega().id().equals(entregaId));
            if (lleva) return r.vehiculo().id();
        }
        return null;
    }

    @Test
    void laEntregaCongeladaVaEnElVehiculoHabilitado() {
        // El seco tiene más capacidad y va primero: sin la restricción podría llevar todo.
        PlanDeRuteo plan = planificar(List.of(entrega("E1", 1, "congelado"), entrega("E2", 1)),
                vehiculo("SECO", 10), vehiculo("FRIO", 10, "CONGELADO"));

        assertEquals(EstadoPlan.VALIDO, plan.estado());
        assertEquals("FRIO", vehiculoDe(plan, "E1"));
        assertTrue(plan.omisiones().isEmpty());
    }

    @Test
    void sinVehiculoCompatibleLaEntregaSeOmiteYElRestoSePlanifica() {
        PlanDeRuteo plan = planificar(List.of(entrega("E1", 1, "CONGELADO"), entrega("E2", 1)),
                vehiculo("SECO", 10), vehiculo("REFRI", 10, "REFRIGERADO"));

        assertEquals(EstadoPlan.REQUIERE_CONFIRMACION, plan.estado());
        assertEquals(1, plan.omisiones().size());
        Omision omision = plan.omisiones().get(0);
        assertEquals("E1", omision.entregaId());
        assertEquals(MotivoOmision.SIN_VEHICULO_COMPATIBLE, omision.motivo());
        assertTrue(omision.detalle().contains("CONGELADO"));
        assertTrue(vehiculoDe(plan, "E2") != null);
    }

    @Test
    void hacenFaltaTodosLosRequisitos() {
        PlanDeRuteo plan = planificar(List.of(entrega("E1", 1, "CONGELADO", "HIDROGRUA")),
                vehiculo("FRIO", 10, "CONGELADO"), vehiculo("GRUA", 10, "HIDROGRUA"),
                vehiculo("AMBOS", 10, "CONGELADO", "HIDROGRUA", "REFRIGERADO"));

        assertEquals("AMBOS", vehiculoDe(plan, "E1"));
    }

    @Test
    void unVehiculoHabilitadoTambienLlevaEntregasSinRequisitos() {
        PlanDeRuteo plan = planificar(List.of(entrega("E1", 1), entrega("E2", 1)),
                vehiculo("FRIO", 10, "CONGELADO"));

        assertEquals(EstadoPlan.VALIDO, plan.estado());
        assertEquals("FRIO", vehiculoDe(plan, "E1"));
        assertEquals("FRIO", vehiculoDe(plan, "E2"));
    }

    @Test
    void laCapacidadSeEvaluaSoloEntreLosVehiculosCompatibles() {
        PlanDeRuteo plan = planificar(List.of(entrega("E1", 5, "CONGELADO")),
                vehiculo("SECO", 10), vehiculo("FRIO", 3, "CONGELADO"));

        assertEquals(1, plan.omisiones().size());
        assertEquals(MotivoOmision.CAPACIDAD_INDIVIDUAL, plan.omisiones().get(0).motivo());
    }

    @Test
    void enVariosViajesTodosLosViajesConservanLasHabilitaciones() {
        Vehiculo frio = new Vehiculo("FRIO", "FRIO", 1, LocalTime.of(8, 0), LocalTime.of(18, 0), null, null, 2,
                Set.of("CONGELADO"));
        PlanDeRuteo plan = planificar(List.of(entrega("E1", 1, "CONGELADO"), entrega("E2", 1, "CONGELADO")),
                vehiculo("SECO", 10), frio);

        assertEquals(EstadoPlan.VALIDO, plan.estado());
        assertEquals("FRIO", vehiculoDe(plan, "E1"));
        assertEquals("FRIO", vehiculoDe(plan, "E2"));
    }
}
