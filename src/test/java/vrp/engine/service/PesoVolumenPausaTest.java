package vrp.engine.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.model.VentanaHoraria;
import vrp.engine.plan.MotivoOmision;
import vrp.engine.plan.Omision;
import vrp.engine.plan.Parada;
import vrp.engine.plan.PlanDeRuteo;
import vrp.engine.plan.RutaVehiculo;
import vrp.engine.resultado.PlanGenerado;
import vrp.engine.solver.Objetivo;
import vrp.engine.solver.OrToolsVrpSolver;
import vrp.engine.solver.ParametrosSolver;
import vrp.engine.testsupport.GeometriaFija;
import vrp.engine.testsupport.MatrizUniforme;
import vrp.engine.testsupport.Problemas;

/** Capacidad en peso y volumen, además de unidades, y pausa del chofer a hora fija. */
class PesoVolumenPausaTest {

    private static final Deposito D1 = Problemas.deposito("D1", -34.60, -58.50);

    /** Todos los tramos: 1 km y 10 minutos. */
    private static Planificador planificador() {
        return new Planificador(MatrizUniforme.de(1_000, 600), GeometriaFija.correcta(), new OrToolsVrpSolver(),
                new ParametrosSolver(Objetivo.DISTANCIA, 2, 10_000_000L, 0L, true));
    }

    private static Entrega entrega(String id, double pesoKg, double volumenM3) {
        return new Entrega(id, id, Problemas.c(-34.61, -58.51), 1, 5, null, 1, Set.of(), pesoKg, volumenM3);
    }

    private static Vehiculo vehiculo(String id, Double pesoMaxKg, Double volumenMaxM3) {
        return new Vehiculo(id, id, 100, LocalTime.of(8, 0), LocalTime.of(18, 0), null, null, 1, Set.of(),
                pesoMaxKg, volumenMaxM3, null);
    }

    private static Vehiculo conPausa(LocalTime fin, LocalTime desde, LocalTime hasta) {
        return new Vehiculo("V1", "V1", 100, LocalTime.of(8, 0), fin, null, null, 1, Set.of(),
                null, null, new VentanaHoraria(desde, hasta));
    }

    private static PlanDeRuteo planificar(List<Entrega> entregas, Vehiculo... vehiculos) {
        ProblemaVRP problema = Problemas.problema(D1, entregas, vehiculos);
        return ((PlanGenerado) planificador().planificar(problema, Map.of(), null, 1)).plan();
    }

    private static String vehiculoDe(PlanDeRuteo plan, String entregaId) {
        for (RutaVehiculo r : plan.rutas()) {
            if (r.paradas().stream().anyMatch(p -> p.entrega() != null && p.entrega().id().equals(entregaId))) {
                return r.vehiculo().id();
            }
        }
        return null;
    }

    private static Parada parada(PlanDeRuteo plan, String entregaId) {
        return plan.rutas().stream().flatMap(r -> r.paradas().stream())
                .filter(p -> p.entrega() != null && p.entrega().id().equals(entregaId))
                .findFirst().orElse(null);
    }

    private static LocalDateTime hora(PlanDeRuteo plan, int h, int m) {
        return plan.fecha().atTime(h, m);
    }

    @Test
    void elPesoReparteLasEntregasAunqueSobrenUnidades() {
        // En unidades entran las dos en cualquier vehículo; en peso, una por vehículo.
        PlanDeRuteo plan = planificar(List.of(entrega("E1", 600, 0), entrega("E2", 600, 0)),
                vehiculo("A", 1_000.0, null), vehiculo("B", 1_000.0, null));

        assertTrue(plan.omisiones().isEmpty(), plan.omisiones().toString());
        assertNotEquals(vehiculoDe(plan, "E1"), vehiculoDe(plan, "E2"));
    }

    @Test
    void elVolumenSeControlaPorSeparadoDelPeso() {
        // El peso sobra (B ni tiene limite de peso), pero 3 m3 no entran en 2 m3: una por vehiculo.
        PlanDeRuteo plan = planificar(List.of(entrega("E1", 10, 1.5), entrega("E2", 10, 1.5)),
                vehiculo("A", 5_000.0, 2.0), vehiculo("B", null, 2.0));

        assertTrue(plan.omisiones().isEmpty(), plan.omisiones().toString());
        assertNotEquals(vehiculoDe(plan, "E1"), vehiculoDe(plan, "E2"));
    }

    @Test
    void unaEntregaMasPesadaQueTodosLosVehiculosSeOmiteConElMotivo() {
        PlanDeRuteo plan = planificar(List.of(entrega("E1", 1_200.5, 0), entrega("E2", 10, 0)),
                vehiculo("A", 1_000.0, null));

        assertEquals(1, plan.omisiones().size());
        Omision omision = plan.omisiones().get(0);
        assertEquals("E1", omision.entregaId());
        assertEquals(MotivoOmision.CAPACIDAD_INDIVIDUAL, omision.motivo());
        assertTrue(omision.detalle().contains("1200.5 kg"), omision.detalle());
        assertEquals("A", vehiculoDe(plan, "E2"));
    }

    @Test
    void sinPesoNiVolumenEnLasEntregasLosLimitesNoCambianNada() {
        PlanDeRuteo plan = planificar(List.of(entrega("E1", 0, 0), entrega("E2", 0, 0)),
                vehiculo("A", 1.0, 0.001));

        assertTrue(plan.omisiones().isEmpty());
        assertEquals("A", vehiculoDe(plan, "E1"));
        assertEquals("A", vehiculoDe(plan, "E2"));
    }

    @Test
    void laPausaEnMedioDeUnTramoCorreLosHorarios() {
        // Sale 8:00, la pausa de 8:05 a 9:05 corta el tramo de 10 minutos: llega 9:10.
        PlanDeRuteo plan = planificar(List.of(entrega("E1", 0, 0)),
                conPausa(LocalTime.of(18, 0), LocalTime.of(8, 5), LocalTime.of(9, 5)));

        Parada p = parada(plan, "E1");
        assertNotNull(p);
        assertEquals(hora(plan, 9, 10), p.eta());
        RutaVehiculo ruta = plan.rutas().get(0);
        assertEquals(hora(plan, 9, 25), ruta.regreso());
    }

    @Test
    void laPausaNoCortaUnaEntrega() {
        // Llega 8:10 y la entrega dura 5 minutos: terminaria 8:15, despues de que empieza la pausa
        // (8:12). Primero la pausa y despues la entrega.
        PlanDeRuteo plan = planificar(List.of(entrega("E1", 0, 0)),
                conPausa(LocalTime.of(18, 0), LocalTime.of(8, 12), LocalTime.of(8, 42)));

        assertEquals(hora(plan, 8, 42), parada(plan, "E1").eta());
    }

    @Test
    void unaPausaFueraDeLaRutaNoLaAfecta() {
        PlanDeRuteo plan = planificar(List.of(entrega("E1", 0, 0)),
                conPausa(LocalTime.of(18, 0), LocalTime.of(13, 0), LocalTime.of(14, 0)));

        assertEquals(hora(plan, 8, 10), parada(plan, "E1").eta());
        assertEquals(hora(plan, 8, 25), plan.rutas().get(0).regreso());
    }

    @Test
    void elSolverCuentaLaPausaDentroDeLaJornada() {
        // Ida, entrega y vuelta son 25 minutos; con 40 de pausa no entran en una jornada de una hora.
        PlanDeRuteo sinLugar = planificar(List.of(entrega("E1", 0, 0)),
                conPausa(LocalTime.of(9, 0), LocalTime.of(8, 15), LocalTime.of(8, 55)));
        assertEquals(1, sinLugar.omisiones().size());

        // Con 30 minutos de pausa entra justo: vuelve 8:55.
        PlanDeRuteo justo = planificar(List.of(entrega("E1", 0, 0)),
                conPausa(LocalTime.of(9, 0), LocalTime.of(8, 15), LocalTime.of(8, 45)));
        assertTrue(justo.omisiones().isEmpty(), justo.omisiones().toString());
        assertEquals(hora(justo, 8, 55), justo.rutas().get(0).regreso());
    }

    @Test
    void enVariosViajesLaPausaCaeEnElViajeQueEstaEnMarcha() {
        // Capacidad 1: un viaje por entrega. El primero vuelve 8:25 y el segundo sale enseguida;
        // la pausa de 8:30 a 9:00 cae en el segundo viaje.
        Vehiculo v = new Vehiculo("V1", "V1", 1, LocalTime.of(8, 0), LocalTime.of(18, 0), null, null, 2, Set.of(),
                null, null, new VentanaHoraria(LocalTime.of(8, 30), LocalTime.of(9, 0)));
        PlanDeRuteo plan = planificar(List.of(entrega("E1", 0, 0), entrega("E2", 0, 0)), v);

        assertTrue(plan.omisiones().isEmpty(), plan.omisiones().toString());
        List<LocalDateTime> etas = plan.rutas().stream().flatMap(r -> r.paradas().stream())
                .map(Parada::eta).sorted().toList();
        assertEquals(hora(plan, 8, 10), etas.get(0));
        // Segundo viaje: sale 8:25, la pausa corta el tramo a las 8:30, llega 9:05.
        assertEquals(hora(plan, 9, 5), etas.get(1));
    }
}
