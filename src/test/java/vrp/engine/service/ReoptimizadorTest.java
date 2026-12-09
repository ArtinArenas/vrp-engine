package vrp.engine.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Coordenada;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.EstadoParada;
import vrp.engine.model.PosicionVehiculo;
import vrp.engine.model.Vehiculo;
import vrp.engine.model.VentanaHoraria;
import vrp.engine.plan.Advertencia;
import vrp.engine.plan.EstadoPlan;
import vrp.engine.plan.MotivoOmision;
import vrp.engine.plan.Omision;
import vrp.engine.plan.PlanDeRuteo;
import vrp.engine.plan.RutaVehiculo;
import vrp.engine.plan.TipoAdvertencia;
import vrp.engine.resultado.PlanGenerado;
import vrp.engine.resultado.ProblemaInvalido;
import vrp.engine.resultado.ResultadoPlanificacion;
import vrp.engine.solver.ParametrosSolver;
import vrp.engine.testsupport.GeometriaFija;
import vrp.engine.testsupport.MatrizUniforme;
import vrp.engine.testsupport.Planes;
import vrp.engine.testsupport.Problemas;
import vrp.engine.testsupport.SolverPorDefecto;

class ReoptimizadorTest {

    private static final Deposito D1 = Problemas.deposito("D1", -34.60, -58.50);
    private static final Entrega E1 = Problemas.entrega("E1", -34.61, -58.51);
    private static final Entrega E2 = Problemas.entrega("E2", -34.62, -58.52);
    private static final Vehiculo V1 = Problemas.vehiculo("V1", 10);

    private static Reoptimizador reoptimizador() {
        return new Reoptimizador(new Planificador(MatrizUniforme.de(1_000, 600),
                GeometriaFija.correcta(), SolverPorDefecto.todos(), ParametrosSolver.porDefecto()));
    }

    private static PlanDeRuteo planDosEntregas() {
        return Planes.plan(D1, List.of(Planes.ruta(V1, D1, List.of(E1, E2))));
    }

    private static CambiosJornada sinAcciones() {
        return new CambiosJornada(Planes.aLas(9, 0), List.of(), List.of(), List.of(), List.of());
    }

    private static PlanDeRuteo plan(ResultadoPlanificacion resultado) {
        return assertInstanceOf(PlanGenerado.class, resultado).plan();
    }

    private static ProblemaInvalido invalido(ResultadoPlanificacion resultado) {
        return assertInstanceOf(ProblemaInvalido.class, resultado);
    }

    private static void contiene(ProblemaInvalido error, String fragmento) {
        assertTrue(error.errores().stream().anyMatch(e -> e.mensaje().contains(fragmento)),
                () -> "Se esperaba '" + fragmento + "' en " + error.errores());
    }

    @Test
    void sinCambiosElPlanQuedaIgual() {
        PlanDeRuteo original = planDosEntregas();

        PlanGenerado generado = assertInstanceOf(PlanGenerado.class,
                reoptimizador().reoptimizar(original, sinAcciones()));

        assertSame(original, generado.plan());
    }

    @Test
    void devolverAlDepositoQuitaLaParadaYRecalculaLaRuta() {
        CambiosJornada cambios = new CambiosJornada(Planes.aLas(9, 0), List.of(), List.of(),
                List.of("E1"), List.of());

        PlanDeRuteo nuevo = plan(reoptimizador().reoptimizar(planDosEntregas(), cambios));

        assertEquals(2, nuevo.version());
        assertEquals(1, nuevo.rutas().get(0).paradas().size());
        assertEquals("E2", nuevo.rutas().get(0).paradas().get(0).entrega().id());
        assertTrue(nuevo.omisiones().isEmpty());
    }

    @Test
    void reprogramarAplicaLaVentanaNueva() {
        VentanaHoraria nueva = new VentanaHoraria(java.time.LocalTime.of(10, 0),
                java.time.LocalTime.of(11, 0));
        CambiosJornada cambios = new CambiosJornada(Planes.aLas(9, 0), List.of(), List.of(), List.of(),
                List.of(new Reprogramacion("E1", nueva)));

        PlanDeRuteo nuevo = plan(reoptimizador().reoptimizar(planDosEntregas(), cambios));

        assertEquals(2, nuevo.version());
        assertEquals(nueva, nuevo.parada("E1").orElseThrow().entrega().ventana());
        assertEquals(2, nuevo.rutas().get(0).paradas().size());
    }

    @Test
    void unaModificacionCambiaPrioridadYServicio() {
        CambiosJornada cambios = new CambiosJornada(Planes.aLas(9, 0), List.of(),
                List.of(new ModificacionEntrega("E2", null, false, 3, 12)), List.of(), List.of());

        PlanDeRuteo nuevo = plan(reoptimizador().reoptimizar(planDosEntregas(), cambios));

        Entrega e2 = nuevo.parada("E2").orElseThrow().entrega();
        assertEquals(3, e2.prioridad());
        assertEquals(12, e2.servicioMin());
        assertEquals(E2.ventana(), e2.ventana());
    }

    @Test
    void lasParadasEntregadasSeConservanAlReoptimizar() {
        PlanDeRuteo original = Planes.conEstado(planDosEntregas(), "E1", EstadoParada.ENTREGADO);
        CambiosJornada cambios = new CambiosJornada(Planes.aLas(9, 30), List.of(),
                List.of(new ModificacionEntrega("E2", null, false, 2, null)), List.of(), List.of());

        PlanDeRuteo nuevo = plan(reoptimizador().reoptimizar(original, cambios));

        List<vrp.engine.plan.Parada> paradas = nuevo.rutas().get(0).paradas();
        assertEquals(2, paradas.size());
        assertEquals("E1", paradas.get(0).entrega().id());
        assertEquals(EstadoParada.ENTREGADO, paradas.get(0).estado(), "la parada entregada queda como registro");
        assertEquals("E2", paradas.get(1).entrega().id());
        assertEquals(EstadoParada.PENDIENTE, paradas.get(1).estado());
        assertEquals(2, paradas.get(1).entrega().prioridad());
    }

    @Test
    void laPrimeraParadaConservaEnCamino() {
        PlanDeRuteo original = Planes.conEstado(planDosEntregas(), "E1", EstadoParada.EN_CAMINO);
        CambiosJornada cambios = new CambiosJornada(Planes.aLas(9, 10), List.of(),
                List.of(new ModificacionEntrega("E2", null, false, 2, null)), List.of(), List.of());

        PlanDeRuteo nuevo = plan(reoptimizador().reoptimizar(original, cambios));

        assertEquals(EstadoParada.EN_CAMINO, nuevo.rutas().get(0).paradas().get(0).estado());
        assertEquals(EstadoParada.PENDIENTE, nuevo.rutas().get(0).paradas().get(1).estado());
    }

    @Test
    void dosRutasDelMismoVehiculoNoSePisan() {
        // Un vehículo con maxViajes > 1 aparece dos veces con el mismo id.
        RutaVehiculo primera = Planes.ruta(V1, D1, List.of(E1));
        RutaVehiculo segunda = Planes.ruta(V1, D1, List.of(E2));
        PlanDeRuteo original = Planes.plan(D1, List.of(primera, segunda));

        CambiosJornada cambios = new CambiosJornada(Planes.aLas(9, 30), List.of(),
                List.of(new ModificacionEntrega("E2", null, false, 3, null)), List.of(), List.of());

        PlanDeRuteo nuevo = plan(reoptimizador().reoptimizar(original, cambios));

        assertEquals(2, nuevo.rutas().size());
        assertEquals("E1", nuevo.rutas().get(0).paradas().get(0).entrega().id());
        assertEquals(1, nuevo.rutas().get(0).paradas().get(0).entrega().prioridad(),
                "la primera ruta no se toca");
        assertEquals("E2", nuevo.rutas().get(1).paradas().get(0).entrega().id());
        assertEquals(3, nuevo.rutas().get(1).paradas().get(0).entrega().prioridad());
    }

    @Test
    void laPosicionReportadaQuedaComoPosicionActualDeLaRuta() {
        Coordenada reportada = Problemas.c(-34.58, -58.48);
        CambiosJornada cambios = new CambiosJornada(Planes.aLas(9, 30),
                List.of(new PosicionVehiculo("V1", reportada, Planes.aLas(9, 25))),
                List.of(new ModificacionEntrega("E2", null, false, 2, null)), List.of(), List.of());

        PlanDeRuteo nuevo = plan(reoptimizador().reoptimizar(planDosEntregas(), cambios));

        assertEquals(reportada, nuevo.rutas().get(0).posicionActual());
    }

    @Test
    void conservaLasAdvertenciasDeGeometriaYRegeneraLasDeOmision() {
        PlanDeRuteo original = new PlanDeRuteo(1, Planes.FECHA, EstadoPlan.REQUIERE_CONFIRMACION,
                List.of(D1), List.of(Planes.ruta(V1, D1, List.of(E1, E2))),
                List.of(new Omision("E9", MotivoOmision.SIN_RUTA, "sin ruta")),
                List.of(new Advertencia(TipoAdvertencia.GEOMETRIA_NO_DISPONIBLE, "sin geometria", List.of()),
                        new Advertencia(TipoAdvertencia.OMISION_DE_ENTREGAS, "vieja", List.of("E9"))),
                1_000, 600);
        CambiosJornada cambios = new CambiosJornada(Planes.aLas(9, 0), List.of(),
                List.of(new ModificacionEntrega("E2", null, false, 2, null)), List.of(), List.of());

        PlanDeRuteo nuevo = plan(reoptimizador().reoptimizar(original, cambios));

        assertEquals(1, nuevo.omisiones().size());
        assertEquals("E9", nuevo.omisiones().get(0).entregaId());
        assertEquals(EstadoPlan.REQUIERE_CONFIRMACION, nuevo.estado());
        List<Advertencia> advertencias = nuevo.advertencias();
        assertEquals(2, advertencias.size());
        assertTrue(advertencias.stream().anyMatch(a -> a.tipo() == TipoAdvertencia.GEOMETRIA_NO_DISPONIBLE));
        List<Advertencia> omisiones = advertencias.stream()
                .filter(a -> a.tipo() == TipoAdvertencia.OMISION_DE_ENTREGAS)
                .toList();
        assertEquals(1, omisiones.size(), "no se duplica la advertencia de omisiones");
        assertTrue(omisiones.get(0).mensaje().startsWith("1 entrega"));
        assertEquals(List.of("E9"), omisiones.get(0).entregaIds());
    }

    @Test
    void faltanLosCambios() {
        contiene(invalido(reoptimizador().reoptimizar(planDosEntregas(), null)), "Faltan los cambios");
    }

    @Test
    void faltaLaHoraActual() {
        CambiosJornada cambios = new CambiosJornada(null, List.of(), List.of(), List.of(), List.of());
        contiene(invalido(reoptimizador().reoptimizar(planDosEntregas(), cambios)), "Falta la hora actual");
    }

    @Test
    void unPlanSinFechaNiDepositosEsInvalido() {
        PlanDeRuteo roto = new PlanDeRuteo(1, null, EstadoPlan.VALIDO, List.of(), List.of(), List.of(),
                List.of(), 0, 0);

        ProblemaInvalido error = invalido(reoptimizador().reoptimizar(roto, sinAcciones()));

        contiene(error, "El plan no tiene fecha");
        contiene(error, "El plan no tiene depositos");
    }

    @Test
    void unaRutaConUnDepositoInexistenteEsInvalida() {
        Vehiculo conDepositoRaro = new Vehiculo("V1", null, 10, java.time.LocalTime.of(8, 0),
                java.time.LocalTime.of(18, 0), "D9", "D9", 1);
        PlanDeRuteo roto = Planes.plan(D1,
                List.of(Planes.ruta(conDepositoRaro, D1, List.of(E1))));

        ProblemaInvalido error = invalido(reoptimizador().reoptimizar(roto, sinAcciones()));

        contiene(error, "Deposito de salida inexistente");
        contiene(error, "Deposito de llegada inexistente");
    }

    @Test
    void unaAccionSobreUnaEntregaInexistenteEsUnError() {
        CambiosJornada cambios = new CambiosJornada(Planes.aLas(9, 0), List.of(), List.of(),
                List.of("NO-EXISTE"), List.of());
        contiene(invalido(reoptimizador().reoptimizar(planDosEntregas(), cambios)), "no pertenece");
    }

    @Test
    void noSePuedeDevolverNiModificarUnaEntregaCerrada() {
        PlanDeRuteo original = Planes.conEstado(planDosEntregas(), "E1", EstadoParada.ENTREGADO);

        CambiosJornada devolver = new CambiosJornada(Planes.aLas(9, 0), List.of(), List.of(),
                List.of("E1"), List.of());
        contiene(invalido(reoptimizador().reoptimizar(original, devolver)), "no puede devolverse");

        CambiosJornada reprogramar = new CambiosJornada(Planes.aLas(9, 0), List.of(), List.of(), List.of(),
                List.of(new Reprogramacion("E1", new VentanaHoraria(
                        java.time.LocalTime.of(10, 0), java.time.LocalTime.of(11, 0)))));
        contiene(invalido(reoptimizador().reoptimizar(original, reprogramar)), "no puede reprogramarse");

        CambiosJornada modificar = new CambiosJornada(Planes.aLas(9, 0), List.of(),
                List.of(new ModificacionEntrega("E1", null, false, 2, null)), List.of(), List.of());
        contiene(invalido(reoptimizador().reoptimizar(original, modificar)), "no admite modificaciones");
    }

    @Test
    void unaModificacionVaciaOConValoresInvalidosEsUnError() {
        contiene(invalido(reoptimizador().reoptimizar(planDosEntregas(), new CambiosJornada(
                Planes.aLas(9, 0), List.of(), List.of(new ModificacionEntrega("E1", null, false, null, null)),
                List.of(), List.of()))), "no especifica");

        contiene(invalido(reoptimizador().reoptimizar(planDosEntregas(), new CambiosJornada(
                Planes.aLas(9, 0), List.of(), List.of(new ModificacionEntrega("E1", null, false, 0, null)),
                List.of(), List.of()))), "prioridad");

        contiene(invalido(reoptimizador().reoptimizar(planDosEntregas(), new CambiosJornada(
                Planes.aLas(9, 0), List.of(), List.of(new ModificacionEntrega("E1", null, false, null, -1)),
                List.of(), List.of()))), "servicio");

        contiene(invalido(reoptimizador().reoptimizar(planDosEntregas(), new CambiosJornada(
                Planes.aLas(9, 0), List.of(), List.of(new ModificacionEntrega("E1",
                        new VentanaHoraria(java.time.LocalTime.of(9, 0), java.time.LocalTime.of(10, 0)),
                        true, null, null)), List.of(), List.of()))), "definir y quitar");
    }

    @Test
    void noSePuedeRepetirUnaEntregaEntreAcciones() {
        contiene(invalido(reoptimizador().reoptimizar(planDosEntregas(), new CambiosJornada(
                Planes.aLas(9, 0), List.of(), List.of(),
                List.of("E1", "E1"), List.of()))), "Entrega repetida");

        contiene(invalido(reoptimizador().reoptimizar(planDosEntregas(), new CambiosJornada(
                Planes.aLas(9, 0), List.of(), List.of(), List.of("E1"),
                List.of(new Reprogramacion("E1", new VentanaHoraria(
                        java.time.LocalTime.of(10, 0), java.time.LocalTime.of(11, 0))))))),
                "devolver y reprogramar");
    }

    @Test
    void noSePuedeModificarDosVecesLaMismaEntrega() {
        CambiosJornada cambios = new CambiosJornada(Planes.aLas(9, 0), List.of(),
                List.of(new ModificacionEntrega("E1", null, false, 2, null),
                        new ModificacionEntrega("E1", null, false, 3, null)),
                List.of(), List.of());

        contiene(invalido(reoptimizador().reoptimizar(planDosEntregas(), cambios)), "mas de una modificacion");
    }

    @Test
    void losCambiosNormalizanListasNulas() {
        CambiosJornada cambios = new CambiosJornada(Planes.aLas(9, 0), null, null, null, null);
        assertTrue(cambios.posiciones().isEmpty());
        assertTrue(cambios.modificaciones().isEmpty());
        assertTrue(cambios.devolverADeposito().isEmpty());
        assertTrue(cambios.reprogramar().isEmpty());
    }
}
