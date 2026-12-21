package vrp.engine.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.Incompatibilidad;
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

/**
 * Clases de carga incompatibles (TOXICO y ALIMENTO): no comparten viaje. Todas las entregas están en
 * el mismo lugar, así que sin la restricción lo más barato es siempre un solo viaje con todo.
 */
class ClasesIncompatiblesTest {

    private static final Deposito D1 = Problemas.deposito("D1", -34.60, -58.50);
    private static final List<Incompatibilidad> QUIMICO_ALIMENTO = List.of(new Incompatibilidad("QUIMICO", "ALIMENTO"));

    private static Planificador planificador() {
        return new Planificador(MatrizUniforme.de(1_000, 600), GeometriaFija.correcta(), new OrToolsVrpSolver(),
                new ParametrosSolver(Objetivo.DISTANCIA, 2, 10_000_000L, 0L, true));
    }

    /** Entrega con familia y subfamilia, como las arma la API. */
    private static Entrega entrega(String id, String... clases) {
        return new Entrega(id, id, Problemas.c(-34.61, -58.51), 1, 5, null, 1, Set.of(), 0, 0, Set.of(clases));
    }

    private static Vehiculo vehiculo(String id, int maxViajes) {
        return new Vehiculo(id, id, 10, LocalTime.of(8, 0), LocalTime.of(18, 0), null, null, maxViajes);
    }

    private static PlanDeRuteo planificar(List<Entrega> entregas, List<Incompatibilidad> incompatibilidades,
                                          Vehiculo... vehiculos) {
        ProblemaVRP problema = new ProblemaVRP(LocalDate.of(2026, 10, 26), List.of(D1), entregas,
                List.of(vehiculos), incompatibilidades);
        return ((PlanGenerado) planificador().planificar(problema, Map.of(), null, 1)).plan();
    }

    /** Ruta (viaje) que lleva la entrega, o null si quedó omitida. */
    private static RutaVehiculo rutaDe(PlanDeRuteo plan, String entregaId) {
        for (RutaVehiculo r : plan.rutas()) {
            boolean lleva = r.paradas().stream()
                    .anyMatch(p -> p.entrega() != null && p.entrega().id().equals(entregaId));
            if (lleva) return r;
        }
        return null;
    }

    @Test
    void unCamionConDosViajesLlevaVenenoYAlimentoEnViajesDistintos() {
        PlanDeRuteo plan = planificar(
                List.of(entrega("ARROZ", "ALIMENTO", "SECOS"), entrega("RATICIDA", "QUIMICO", "TOXICO")),
                QUIMICO_ALIMENTO, vehiculo("V1", 2));

        assertEquals(EstadoPlan.VALIDO, plan.estado());
        RutaVehiculo arroz = rutaDe(plan, "ARROZ");
        RutaVehiculo raticida = rutaDe(plan, "RATICIDA");
        assertNotNull(arroz);
        assertNotNull(raticida);
        assertEquals("V1", arroz.vehiculo().id());
        assertEquals("V1", raticida.vehiculo().id());
        assertNotEquals(arroz.salida(), raticida.salida(), "deben ser dos viajes");
    }

    @Test
    void lasEntregasCompatiblesSiguenCompartiendoViaje() {
        // Leche y arroz son alimentos; la lavandina no tiene conflicto con nada declarado.
        PlanDeRuteo plan = planificar(
                List.of(entrega("ARROZ", "ALIMENTO", "SECOS"), entrega("LECHE", "ALIMENTO", "LACTEOS"),
                        entrega("CAJAS")),
                QUIMICO_ALIMENTO, vehiculo("V1", 1));

        assertEquals(EstadoPlan.VALIDO, plan.estado());
        assertEquals(1, plan.rutas().stream().filter(r -> !r.paradas().isEmpty()).count());
    }

    @Test
    void conDosCamionesCadaClaseVaEnUnoDistinto() {
        PlanDeRuteo plan = planificar(
                List.of(entrega("ARROZ", "ALIMENTO", "SECOS"), entrega("LECHE", "ALIMENTO", "LACTEOS"),
                        entrega("RATICIDA", "QUIMICO", "TOXICO"), entrega("LAVANDINA", "QUIMICO", "LIMPIEZA")),
                QUIMICO_ALIMENTO, vehiculo("V1", 1), vehiculo("V2", 1));

        assertEquals(EstadoPlan.VALIDO, plan.estado());
        String alimentos = rutaDe(plan, "ARROZ").vehiculo().id();
        String quimicos = rutaDe(plan, "RATICIDA").vehiculo().id();
        assertNotEquals(alimentos, quimicos);
        assertEquals(alimentos, rutaDe(plan, "LECHE").vehiculo().id());
        assertEquals(quimicos, rutaDe(plan, "LAVANDINA").vehiculo().id());
    }

    @Test
    void unaReglaEntreSubfamiliasNoSeparaAlRestoDeLaFamilia() {
        List<Incompatibilidad> reglas = List.of(new Incompatibilidad("CARNE_CRUDA", "LACTEOS"));
        PlanDeRuteo plan = planificar(
                List.of(entrega("ASADO", "ALIMENTO", "CARNE_CRUDA"), entrega("LECHE", "ALIMENTO", "LACTEOS"),
                        entrega("ARROZ", "ALIMENTO", "SECOS")),
                reglas, vehiculo("V1", 2));

        assertEquals(EstadoPlan.VALIDO, plan.estado());
        assertNotEquals(rutaDe(plan, "ASADO").salida(), rutaDe(plan, "LECHE").salida());
    }

    @Test
    void sinLugarParaSepararlasUnaQuedaOmitidaYSeExplicaPorQue() {
        PlanDeRuteo plan = planificar(
                List.of(entrega("ARROZ", "ALIMENTO", "SECOS"), entrega("RATICIDA", "QUIMICO", "TOXICO")),
                QUIMICO_ALIMENTO, vehiculo("V1", 1));

        assertEquals(EstadoPlan.REQUIERE_CONFIRMACION, plan.estado());
        assertEquals(1, plan.omisiones().size());
        Omision omision = plan.omisiones().get(0);
        assertEquals(MotivoOmision.RESTRICCIONES_COMBINADAS, omision.motivo());
        assertTrue(omision.detalle().contains("clase de carga"), omision.detalle());
    }

    @Test
    void sinIncompatibilidadesDeclaradasLasClasesNoRestringenNada() {
        PlanDeRuteo plan = planificar(
                List.of(entrega("ARROZ", "ALIMENTO"), entrega("RATICIDA", "QUIMICO")),
                List.of(), vehiculo("V1", 1));

        assertEquals(EstadoPlan.VALIDO, plan.estado());
        assertEquals(rutaDe(plan, "ARROZ"), rutaDe(plan, "RATICIDA"));
    }

    @Test
    void elParSeNormalizaYValeEnLosDosSentidos() {
        Incompatibilidad a = new Incompatibilidad(" toxico ", "Alimento");
        Incompatibilidad b = new Incompatibilidad("ALIMENTO", "TOXICO");
        assertEquals(a, b);
        assertTrue(a.separa(Set.of("TOXICO"), Set.of("ALIMENTO", "SECOS")));
        assertTrue(a.separa(Set.of("ALIMENTO"), Set.of("TOXICO")));
        assertTrue(!a.separa(Set.of("ALIMENTO"), Set.of("ALIMENTO")));
        assertThrows(IllegalArgumentException.class, () -> new Incompatibilidad("TOXICO", "toxico"));
        assertThrows(IllegalArgumentException.class, () -> new Incompatibilidad("TOXICO", " "));
    }

    @Test
    void lasIncompatibilidadesRepetidasSeGuardanUnaSolaVez() {
        ProblemaVRP problema = new ProblemaVRP(LocalDate.of(2026, 10, 26), List.of(D1), List.of(), List.of(),
                List.of(new Incompatibilidad("TOXICO", "ALIMENTO"), new Incompatibilidad("alimento", "toxico")));
        assertEquals(1, problema.incompatibilidades().size());
    }
}
