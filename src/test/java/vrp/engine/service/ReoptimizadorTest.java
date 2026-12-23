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

    /** V2 con dos viajes y 15' de estadía: viaje 1 con E1 entregada y E2 pendiente; viaje 2 con E3. */
    private static final Deposito D_ESTADIA = Problemas.deposito("D1", -34.60, -58.50, 15);
    private static final Vehiculo V2 = Problemas.vehiculo("V2", 10, java.time.LocalTime.of(8, 0),
            java.time.LocalTime.of(18, 0), 2);
    private static final Entrega E3 = Problemas.entrega("E3", -34.63, -58.53);

    private static PlanDeRuteo planDosViajes() {
        PlanDeRuteo plan = Planes.plan(D_ESTADIA, List.of(
                Planes.ruta(V2, D_ESTADIA, List.of(E1, E2)),
                Planes.ruta(V2, D_ESTADIA, List.of(E3))));
        return Planes.conEstado(plan, "E1", EstadoParada.ENTREGADO);
    }

    private static CambiosJornada prioridadDeE2(List<PosicionVehiculo> posiciones) {
        return new CambiosJornada(Planes.aLas(9, 20), posiciones,
                List.of(new ModificacionEntrega("E2", null, false, 2, null)), List.of(), List.of());
    }

    @Test
    void sinGpsElViajeEnCursoParteDeSuUltimaParadaCerrada() {
        PlanDeRuteo nuevo = plan(reoptimizador().reoptimizar(planDosViajes(), prioridadDeE2(List.of())));

        RutaVehiculo enCurso = nuevo.rutas().get(0);
        assertEquals(E1.coordenada(), enCurso.posicionActual(), "no la del viaje siguiente");
        assertEquals("E2", enCurso.paradas().get(1).entrega().id());
        // 9:20 + 10' desde E1.
        assertEquals(Planes.aLas(9, 30), enCurso.paradas().get(1).eta());
    }

    @Test
    void elViajeSiguienteSaleDelDepositoCuandoVuelveElEnCursoMasLaEstadia() {
        PlanDeRuteo nuevo = plan(reoptimizador().reoptimizar(planDosViajes(), prioridadDeE2(List.of())));

        RutaVehiculo siguiente = nuevo.rutas().get(1);
        // El viaje en curso vuelve 9:30 + 5' + 10' = 9:45; con 15' de estadía sale 10:00.
        assertEquals(Planes.aLas(9, 45), nuevo.rutas().get(0).regreso());
        assertEquals(Planes.aLas(10, 0), siguiente.salida());
        assertEquals(Planes.aLas(10, 10), siguiente.paradas().get(0).eta());
        assertEquals(null, siguiente.posicionActual(), "todavía no salió");
    }

    @Test
    void conGpsSoloElViajeEnCursoParteDeLaPosicionReportada() {
        Coordenada gps = new Coordenada(-34.615, -58.515);
        PlanDeRuteo nuevo = plan(reoptimizador().reoptimizar(planDosViajes(),
                prioridadDeE2(List.of(new PosicionVehiculo("V2", gps, Planes.aLas(9, 19))))));

        assertEquals(gps, nuevo.rutas().get(0).posicionActual());
        assertEquals(D_ESTADIA.coordenada(), nuevo.rutas().get(1).origen());
        assertEquals(null, nuevo.rutas().get(1).posicionActual());
        assertEquals(Planes.aLas(10, 0), nuevo.rutas().get(1).salida());
    }

    @Test
    void cambiarElSegundoViajeNoTocaElPrimero() {
        PlanDeRuteo original = planDosViajes();
        CambiosJornada cambios = new CambiosJornada(Planes.aLas(9, 20), List.of(),
                List.of(new ModificacionEntrega("E3", null, false, 2, null)), List.of(), List.of());

        PlanDeRuteo nuevo = plan(reoptimizador().reoptimizar(original, cambios));

        assertSame(original.rutas().get(0), nuevo.rutas().get(0));
        // El viaje 1 del plan vuelve 9:30 (Planes.ruta); con 15' de estadía, el 2 sale 9:45.
        assertEquals(Planes.aLas(9, 45), nuevo.rutas().get(1).salida());
    }

    @Test
    void elViajeEnCursoConservaLaSalidaYLaDuracionCubreLaJornadaCompleta() {
        // Sale 8:00; a las 16:30 se devuelve E1 y se recalcula el resto desde ahora.
        CambiosJornada cambios = new CambiosJornada(Planes.aLas(16, 30), List.of(), List.of(),
                List.of("E1"), List.of());

        RutaVehiculo ruta = plan(reoptimizador().reoptimizar(planDosEntregas(), cambios)).rutas().get(0);

        assertEquals(Planes.aLas(8, 0), ruta.salida());
        assertTrue(ruta.regreso().isAfter(Planes.aLas(16, 30)));
        assertEquals(java.time.Duration.between(ruta.salida(), ruta.regreso()).getSeconds(),
                ruta.duracionTotalSeg(), "la duracion debe coincidir con salida y regreso");
    }

    @Test
    void elViajeEnCursoSumaLaDistanciaYaRecorrida() {
        PlanDeRuteo nuevo = plan(reoptimizador().reoptimizar(planDosViajes(), prioridadDeE2(List.of())));

        RutaVehiculo enCurso = nuevo.rutas().get(0);
        double entregada = enCurso.paradas().get(0).distanciaDesdeAnteriorM();
        double restante = enCurso.paradas().get(1).distanciaDesdeAnteriorM() + enCurso.distanciaRegresoM();
        assertEquals(entregada + restante, enCurso.distanciaTotalM(), 0.001);
        assertEquals(java.time.Duration.between(enCurso.salida(), enCurso.regreso()).getSeconds(),
                enCurso.duracionTotalSeg());
    }

    // ------------------------------------------------------------------ injertar

    private static final Vehiculo V9 = Problemas.vehiculo("V9", 10);
    private static final Entrega E8 = Problemas.entrega("E8", -34.64, -58.54);
    private static final Entrega E9 = Problemas.entrega("E9", -34.65, -58.55);

    private static PlanDeRuteo planDosVehiculos() {
        return Planes.plan(D1, List.of(Planes.ruta(V1, D1, List.of(E1, E2)), Planes.ruta(V9, D1, List.of(E8, E9))));
    }

    private static PlanDeRuteo sinE1(PlanDeRuteo plan) {
        return plan(reoptimizador().reoptimizar(plan,
                new CambiosJornada(Planes.aLas(9, 0), List.of(), List.of(), List.of("E1"), List.of())));
    }

    @Test
    void injertarConservaLoQueHizoOtroChofer() {
        PlanDeRuteo previo = planDosVehiculos();
        PlanDeRuteo recalculado = sinE1(previo);
        PlanDeRuteo vigente = previo.conEstadoDeParada("E8", EstadoParada.ENTREGADO).conVersion(7);

        PlanDeRuteo nuevo = Reoptimizador.injertar(previo, recalculado, vigente).orElseThrow();

        assertEquals(recalculado.rutas().get(0), nuevo.rutas().get(0));
        assertSame(vigente.rutas().get(1), nuevo.rutas().get(1));
        assertEquals(EstadoParada.ENTREGADO, nuevo.parada("E8").orElseThrow().estado());
        assertEquals(8, nuevo.version());
        assertEquals(nuevo.rutas().stream().mapToDouble(RutaVehiculo::distanciaTotalM).sum(),
                nuevo.distanciaTotalM(), 1e-6);
        assertEquals(recalculado.fuentes(), nuevo.fuentes());
    }

    @Test
    void injertarSobreElMismoPlanDaLoRecalculado() {
        PlanDeRuteo previo = planDosVehiculos();
        PlanDeRuteo recalculado = sinE1(previo);
        assertEquals(recalculado, Reoptimizador.injertar(previo, recalculado, previo).orElseThrow());
    }

    @Test
    void noSePuedeInjertarSiCambioElMismoVehiculo() {
        PlanDeRuteo previo = planDosVehiculos();
        PlanDeRuteo vigente = previo.conEstadoDeParada("E2", EstadoParada.ENTREGADO);
        assertTrue(Reoptimizador.injertar(previo, sinE1(previo), vigente).isEmpty());
    }

    @Test
    void noSePuedeInjertarSiCambioOtroViajeDelMismoVehiculo() {
        PlanDeRuteo previo = planDosViajes();
        String ultima = previo.rutas().get(1).paradas().get(0).entrega().id();
        String primera = previo.rutas().get(0).paradas().stream().filter(p -> !p.estado().cerrado())
                .findFirst().orElseThrow().entrega().id();
        PlanDeRuteo recalculado = plan(reoptimizador().reoptimizar(previo,
                new CambiosJornada(Planes.aLas(9, 0), List.of(), List.of(), List.of(ultima), List.of())));
        PlanDeRuteo vigente = previo.conEstadoDeParada(primera, EstadoParada.EN_CAMINO);
        assertTrue(Reoptimizador.injertar(previo, recalculado, vigente).isEmpty());
    }

    @Test
    void injertarSumaLasOmisionesDeAmbos() {
        PlanDeRuteo previo = planDosVehiculos();
        PlanDeRuteo r = sinE1(previo);
        Omision nueva = new Omision("E2", MotivoOmision.VENTANA_HORARIA_IMPOSIBLE, "tarde");
        Omision ajena = new Omision("E9", MotivoOmision.VENTANA_HORARIA_IMPOSIBLE, "tarde");
        PlanDeRuteo recalculado = conOmision(r, nueva);
        PlanDeRuteo nuevo = Reoptimizador.injertar(previo, recalculado, conOmision(previo, ajena)).orElseThrow();
        assertEquals(List.of(ajena, nueva), nuevo.omisiones());
        assertEquals(EstadoPlan.REQUIERE_CONFIRMACION, nuevo.estado());
        assertEquals(1, nuevo.advertencias().stream()
                .filter(a -> a.tipo() == TipoAdvertencia.OMISION_DE_ENTREGAS).count());
    }

    private static PlanDeRuteo conOmision(PlanDeRuteo p, Omision o) {
        return new PlanDeRuteo(p.version(), p.fecha(), p.estado(), p.depositos(), p.rutas(), List.of(o),
                p.advertencias(), p.distanciaTotalM(), p.duracionTotalSeg(), p.fuentes());
    }
}
