package vrp.engine.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Coordenada;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.model.VentanaHoraria;
import vrp.engine.plan.EstadoPlan;
import vrp.engine.plan.Omision;
import vrp.engine.plan.Parada;
import vrp.engine.plan.PlanDeRuteo;
import vrp.engine.plan.TipoAdvertencia;
import vrp.engine.resultado.PlanGenerado;
import vrp.engine.resultado.ProblemaInvalido;
import vrp.engine.resultado.ProveedorNoDisponible;
import vrp.engine.resultado.ResultadoFase2;
import vrp.engine.resultado.RutaImposible;
import vrp.engine.routing.MatrizRuteo;
import vrp.engine.routing.RouteGeometryProvider;
import vrp.engine.routing.RoutingException;
import vrp.engine.routing.RoutingMatrixProvider;
import vrp.engine.plan.MotivoOmision;
import vrp.engine.solver.Objetivo;
import vrp.engine.solver.OrToolsVrpSolver;
import vrp.engine.solver.ParametrosSolver;
import vrp.engine.solver.VrpSolver;
import vrp.engine.testsupport.GeometriaFija;
import vrp.engine.testsupport.MatrizFija;
import vrp.engine.testsupport.MatrizUniforme;
import vrp.engine.testsupport.Problemas;
import vrp.engine.testsupport.SolverPorDefecto;

class PlanificadorTest {

    private static final Deposito D1 = Problemas.deposito("D1", -34.60, -58.50);
    private static final Entrega E1 = Problemas.entrega("E1", -34.61, -58.51);
    private static final Entrega E2 = Problemas.entrega("E2", -34.62, -58.52);
    private static final Vehiculo V1 = Problemas.vehiculo("V1", 10);

    private static Planificador planificador(RoutingMatrixProvider matriz, RouteGeometryProvider geometria,
            VrpSolver solver) {
        return new Planificador(matriz, geometria, solver, ParametrosSolver.porDefecto());
    }

    private static Planificador porDefecto() {
        return planificador(MatrizUniforme.de(1_000, 600), GeometriaFija.correcta(), SolverPorDefecto.todos());
    }

    private static ProblemaVRP problema(Entrega... entregas) {
        return Problemas.problema(D1, List.of(entregas), V1);
    }

    private static ParametrosSolver parametros(boolean permitirPuntosDesconectados) {
        return new ParametrosSolver(Objetivo.DISTANCIA, 10, 10_000_000L, 0L, permitirPuntosDesconectados);
    }

    /** D1 <-> E1 con ruta; E2 sin conexión. */
    private static RoutingMatrixProvider matrizConE2Aislada() {
        return MatrizFija.de(new MatrizRuteo(
                new double[][]{{0, 1_000, -1}, {1_000, 0, -1}, {-1, -1, -1}},
                new long[][]{{0, 600, -1}, {600, 0, -1}, {-1, -1, -1}}));
    }

    @Test
    void planificaDosEntregasConEtaYTotales() {
        ResultadoFase2 resultado = porDefecto().planificar(problema(E1, E2), Map.of(), null, 1);

        PlanDeRuteo plan = assertInstanceOf(PlanGenerado.class, resultado).plan();
        assertEquals(1, plan.version());
        assertEquals(LocalDate.of(2026, 10, 26), plan.fecha());
        assertEquals(EstadoPlan.VALIDO, plan.estado());
        assertTrue(plan.omisiones().isEmpty());
        assertTrue(plan.advertencias().isEmpty());
        assertEquals(1, plan.rutas().size());

        var ruta = plan.rutas().get(0);
        assertEquals("V1", ruta.vehiculo().id());
        assertEquals(LocalDateTime.of(2026, 10, 26, 8, 0), ruta.salida());
        // 8:00 + 10' + 10' + 10' de viaje + 5' + 5' de servicio = 8:40.
        assertEquals(LocalDateTime.of(2026, 10, 26, 8, 40), ruta.regreso());
        assertEquals(3_000, ruta.distanciaTotalM());
        assertEquals(2_400, ruta.duracionTotalSeg());

        assertEquals(2, ruta.paradas().size());
        Parada primera = ruta.paradas().get(0);
        assertEquals(1, primera.orden());
        assertEquals("E1", primera.entrega().id());
        assertEquals(LocalDateTime.of(2026, 10, 26, 8, 10), primera.eta());
        assertEquals(1_000, primera.distanciaDesdeAnteriorM());
        assertEquals(600, primera.duracionDesdeAnteriorSeg());
        assertEquals(LocalDateTime.of(2026, 10, 26, 8, 25), ruta.paradas().get(1).eta());
        assertEquals(2_400, plan.duracionTotalSeg());
        assertEquals(3_000, plan.distanciaTotalM());
    }

    @Test
    void laGeometriaOpcionalSePegaEnLaRutaYEnLosTramos() {
        PlanDeRuteo plan = ((PlanGenerado) porDefecto()
                .planificar(problema(E1, E2), Map.of(), null, 1)).plan();

        var ruta = plan.rutas().get(0);
        assertNotNull(ruta.polilinea());
        assertNotNull(ruta.polilineaRegreso());
        for (Parada parada : ruta.paradas()) assertNotNull(parada.polilineaTramo());
    }

    @Test
    void siLaGeometriaFallaElPlanSeGeneraConAdvertencia() {
        Planificador planificador = planificador(MatrizUniforme.de(1_000, 600),
                GeometriaFija.queFalla("valhalla no responde"), SolverPorDefecto.todos());

        PlanDeRuteo plan = ((PlanGenerado) planificador.planificar(problema(E1), Map.of(), null, 1)).plan();

        assertEquals(1, plan.advertencias().size());
        assertEquals(TipoAdvertencia.GEOMETRIA_NO_DISPONIBLE, plan.advertencias().get(0).tipo());
        assertTrue(plan.advertencias().get(0).mensaje().contains("valhalla no responde"));
        assertNull(plan.rutas().get(0).polilinea());
        assertNull(plan.rutas().get(0).paradas().get(0).polilineaTramo());
    }

    @Test
    void unaPolilineaInvalidaSeDescartaConAdvertenciaSinRomperElPlan() {
        Planificador planificador = planificador(MatrizUniforme.de(1_000, 600),
                GeometriaFija.conPolilineaInvalida(), SolverPorDefecto.todos());

        ResultadoFase2 resultado = planificador.planificar(problema(E1), Map.of(), null, 1);

        PlanDeRuteo plan = assertInstanceOf(PlanGenerado.class, resultado).plan();
        assertEquals(1, plan.advertencias().size());
        assertEquals(TipoAdvertencia.GEOMETRIA_NO_DISPONIBLE, plan.advertencias().get(0).tipo());
        assertTrue(plan.advertencias().get(0).mensaje().contains("polilinea invalida"));
        assertNull(plan.rutas().get(0).polilinea());
        assertNull(plan.rutas().get(0).polilineaRegreso());
        assertNull(plan.rutas().get(0).paradas().get(0).polilineaTramo());
        assertEquals(1, plan.rutas().get(0).paradas().size());
    }

    @Test
    void siLaGeometriaDevuelveOtroNumeroDeTramosSeDescarta() {
        Planificador planificador = planificador(MatrizUniforme.de(1_000, 600),
                GeometriaFija.conTramos(5), SolverPorDefecto.todos());

        PlanDeRuteo plan = ((PlanGenerado) planificador.planificar(problema(E1), Map.of(), null, 1)).plan();

        assertTrue(plan.advertencias().get(0).mensaje().contains("5 tramos"));
        assertNull(plan.rutas().get(0).polilinea());
    }

    @Test
    void unaEntregaSinRutaSeOmiteYRequiereConfirmacion() {
        Planificador planificador = planificador(matrizConE2Aislada(), GeometriaFija.correcta(),
                SolverPorDefecto.todos());

        PlanDeRuteo plan = ((PlanGenerado) planificador.planificar(problema(E1, E2), Map.of(), null, 1)).plan();

        assertEquals(EstadoPlan.REQUIERE_CONFIRMACION, plan.estado());
        assertEquals(1, plan.omisiones().size());
        assertEquals("E2", plan.omisiones().get(0).entregaId());
        assertEquals(1, plan.advertencias().size());
        assertEquals(TipoAdvertencia.OMISION_DE_ENTREGAS, plan.advertencias().get(0).tipo());
        assertEquals(List.of("E2"), plan.advertencias().get(0).entregaIds());
        assertEquals(1, plan.rutas().get(0).paradas().size());
        assertEquals("E1", plan.rutas().get(0).paradas().get(0).entrega().id());

        PlanDeRuteo confirmado = planificador.confirmar(plan, Set.of("E2"));
        assertEquals(EstadoPlan.CONFIRMADO, confirmado.estado());
    }

    @Test
    void enModoEstrictoUnaEntregaSinRutaImpidePlanificar() {
        Planificador planificador = planificador(matrizConE2Aislada(), GeometriaFija.correcta(),
                SolverPorDefecto.todos());

        ResultadoFase2 resultado = planificador.planificarConParametros(problema(E1, E2), Map.of(), null, 1,
                parametros(false));

        RutaImposible imposible = assertInstanceOf(RutaImposible.class, resultado);
        assertEquals(1, imposible.errores().size());
        assertEquals("E2", imposible.errores().get(0).desdeId());
        assertEquals("deposito", imposible.errores().get(0).hastaId());
    }

    @Test
    void unProblemaInvalidoNoLlegaAlSolver() {
        ProblemaVRP invalido = new ProblemaVRP(null, List.of(D1), List.of(E1), List.of(V1));

        ResultadoFase2 resultado = porDefecto().planificar(invalido, Map.of(), null, 1);

        ProblemaInvalido problemaInvalido = assertInstanceOf(ProblemaInvalido.class, resultado);
        assertTrue(problemaInvalido.errores().stream()
                .anyMatch(e -> e.mensaje().contains("Falta la fecha")));
    }

    @Test
    void siElProveedorDeMatrizFallaSeInformaProveedorNoDisponible() {
        RoutingMatrixProvider caido = new RoutingMatrixProvider() {
            @Override
            public String nombre() {
                return "caido";
            }

            @Override
            public MatrizRuteo calcular(List<Coordenada> puntos) {
                throw new RoutingException("servicio de ruteo caido");
            }
        };
        Planificador planificador = planificador(caido, GeometriaFija.correcta(), SolverPorDefecto.todos());

        ResultadoFase2 resultado = planificador.planificar(problema(E1), Map.of(), null, 1);

        ProveedorNoDisponible noDisponible = assertInstanceOf(ProveedorNoDisponible.class, resultado);
        assertTrue(noDisponible.detalle().contains("servicio de ruteo caido"));
    }

    @Test
    void siElSolverOmiteUnaEntregaElPlanQuedaPendienteDeConfirmacion() {
        Planificador planificador = planificador(MatrizUniforme.de(1_000, 600),
                GeometriaFija.correcta(), SolverPorDefecto.omitiendo("E2"));

        PlanDeRuteo plan = ((PlanGenerado) planificador.planificar(problema(E1, E2), Map.of(), null, 1)).plan();

        assertEquals(EstadoPlan.REQUIERE_CONFIRMACION, plan.estado());
        assertEquals(1, plan.omisiones().size());
        Omision omision = plan.omisiones().get(0);
        assertEquals("E2", omision.entregaId());
        assertEquals(TipoAdvertencia.OMISION_DE_ENTREGAS, plan.advertencias().get(0).tipo());
        assertEquals(1, plan.rutas().get(0).paradas().size());
    }

    @Test
    void confirmarExigeAceptarTodasLasOmisiones() {
        Planificador planificador = planificador(MatrizUniforme.de(1_000, 600),
                GeometriaFija.correcta(), SolverPorDefecto.omitiendo("E2"));
        PlanDeRuteo plan = ((PlanGenerado) planificador.planificar(problema(E1, E2), Map.of(), null, 1)).plan();

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> planificador.confirmar(plan, Set.of()));
        assertTrue(error.getMessage().contains("E2"));

        assertEquals(EstadoPlan.CONFIRMADO, planificador.confirmar(plan, Set.of("E2")).estado());
    }

    @Test
    void unPlanValidoOConfirmadoSeDevuelveSinCambios() {
        Planificador planificador = porDefecto();
        PlanDeRuteo valido = ((PlanGenerado) planificador
                .planificar(problema(E1), Map.of(), null, 1)).plan();
        assertSame(valido, planificador.confirmar(valido, Set.of()));

        PlanDeRuteo confirmado = valido.conEstado(EstadoPlan.CONFIRMADO);
        assertSame(confirmado, planificador.confirmar(confirmado, Set.of()));
    }

    @Test
    void sinEntregasNoSeInvocaAlSolver() {
        VrpSolver prohibido = (modelo, matriz, parametros) -> {
            throw new AssertionError("no debe llamarse al solver sin entregas");
        };
        Planificador planificador = planificador(MatrizUniforme.de(1_000, 600),
                GeometriaFija.correcta(), prohibido);

        PlanDeRuteo plan = ((PlanGenerado) planificador
                .planificar(problema(), Map.of(), null, 1)).plan();

        assertEquals(EstadoPlan.VALIDO, plan.estado());
        assertEquals(1, plan.rutas().size());
        assertTrue(plan.rutas().get(0).paradas().isEmpty());
        assertEquals(0, plan.distanciaTotalM());
    }

    @Test
    void laVersionDelPlanSePropaga() {
        PlanDeRuteo plan = ((PlanGenerado) porDefecto()
                .planificar(problema(E1), Map.of(), null, 7)).plan();
        assertEquals(7, plan.version());
    }

    @Test
    void laHoraActualRecortaLaSalidaDelVehiculo() {
        long nueve = 9 * 3600L;
        PlanDeRuteo plan = ((PlanGenerado) porDefecto()
                .planificar(problema(E1), Map.of(), nueve, 1)).plan();

        assertEquals(LocalDateTime.of(2026, 10, 26, 9, 0), plan.rutas().get(0).salida());
        assertEquals(LocalDateTime.of(2026, 10, 26, 9, 10), plan.rutas().get(0).paradas().get(0).eta());
    }

    @Test
    void losGettersExponenLosComponentesInyectados() {
        RouteGeometryProvider geometria = GeometriaFija.correcta();
        VrpSolver solver = SolverPorDefecto.todos();
        Planificador planificador = planificador(MatrizUniforme.de(1_000, 600), geometria, solver);

        assertNotNull(planificador.matriz());
        assertSame(geometria, planificador.geometria());
        assertEquals(ParametrosSolver.porDefecto(), planificador.parametros());
    }

    /** Planificador con el solver real de OR-Tools, que valida que matriz y modelo coincidan. */
    private static Planificador conOrTools(MatrizRuteo matriz, boolean permitirPuntosDesconectados) {
        return new Planificador(MatrizFija.de(matriz), GeometriaFija.correcta(), new OrToolsVrpSolver(),
                new ParametrosSolver(Objetivo.DISTANCIA, 1, 10_000_000L, 0L, permitirPuntosDesconectados));
    }

    @Test
    void unaEntregaInalcanzableEnMedioSeOmiteYElRestoSePlanifica() {
        // Nodos: D1, E1, E2. E1 (en medio) no tiene ninguna conexión.
        MatrizRuteo conE1Aislada = new MatrizRuteo(
                new double[][]{{0, -1, 2_000}, {-1, -1, -1}, {2_000, -1, 0}},
                new long[][]{{0, -1, 1_200}, {-1, -1, -1}, {1_200, -1, 0}});

        ResultadoFase2 resultado = conOrTools(conE1Aislada, true).planificar(problema(E1, E2), Map.of(), null, 1);

        PlanDeRuteo plan = assertInstanceOf(PlanGenerado.class, resultado).plan();
        assertEquals(EstadoPlan.REQUIERE_CONFIRMACION, plan.estado());
        assertEquals(List.of("E2"), plan.rutas().get(0).paradas().stream().map(p -> p.entrega().id()).toList());
        assertEquals(1_200, plan.rutas().get(0).paradas().get(0).duracionDesdeAnteriorSeg());
        assertEquals(1, plan.omisiones().size());
        assertEquals("E1", plan.omisiones().get(0).entregaId());
        assertEquals(MotivoOmision.SIN_RUTA, plan.omisiones().get(0).motivo());
    }

    /** D1 conectado con E1 y E2, pero sin ruta entre E1 y E2 en ningún sentido. */
    private static MatrizRuteo matrizSinRutaEntreEntregas() {
        return new MatrizRuteo(
                new double[][]{{0, 1_000, 1_000}, {1_000, 0, -1}, {1_000, -1, 0}},
                new long[][]{{0, 600, 600}, {600, 0, -1}, {600, -1, 0}});
    }

    @Test
    void sinRutaEntreEntregasSeDevuelveLaMejorRutaYSeAvisaLaOmitida() {
        ResultadoFase2 resultado = conOrTools(matrizSinRutaEntreEntregas(), true)
                .planificar(problema(E1, E2), Map.of(), null, 1);

        PlanDeRuteo plan = assertInstanceOf(PlanGenerado.class, resultado).plan();
        assertEquals(EstadoPlan.REQUIERE_CONFIRMACION, plan.estado());
        assertEquals(1, plan.rutas().get(0).paradas().size());
        assertEquals(1, plan.omisiones().size());
        Omision omision = plan.omisiones().get(0);
        assertEquals(MotivoOmision.SIN_RUTA, omision.motivo());
        String atendida = plan.rutas().get(0).paradas().get(0).entrega().id();
        assertTrue(omision.detalle().contains(atendida));
        assertTrue(plan.advertencias().stream().anyMatch(a -> a.tipo() == TipoAdvertencia.OMISION_DE_ENTREGAS));
    }

    @Test
    void enModoEstrictoSinRutaEntreEntregasImpidePlanificar() {
        ResultadoFase2 resultado = conOrTools(matrizSinRutaEntreEntregas(), false)
                .planificar(problema(E1, E2), Map.of(), null, 1);

        RutaImposible imposible = assertInstanceOf(RutaImposible.class, resultado);
        assertEquals(2, imposible.errores().size());
    }

    /** Planificador con OR-Tools y todos los pares a 1 km / 10 min. */
    private static Planificador uniformeConOrTools() {
        return new Planificador(MatrizUniforme.de(1_000, 600), GeometriaFija.correcta(), new OrToolsVrpSolver(),
                new ParametrosSolver(Objetivo.DISTANCIA, 1, 10_000_000L, 0L, true));
    }

    private static Deposito depositoConHorario(LocalTime abre, LocalTime cierra, int estadiaMin) {
        return new Deposito("D1", "D1", D1.coordenada(), abre, cierra, estadiaMin);
    }

    @Test
    void elSegundoViajeSaleCuandoVuelveElPrimeroMasLaEstadia() {
        // Capacidad 1 y dos entregas de demanda 1: hacen falta dos viajes.
        Deposito deposito = Problemas.deposito("D1", -34.60, -58.50, 15);
        Vehiculo camion = Problemas.vehiculo("V1", 1, LocalTime.of(8, 0), LocalTime.of(18, 0), 2);
        ProblemaVRP problema = Problemas.problema(deposito, List.of(
                Problemas.entrega("E1", -34.61, -58.51, 1), Problemas.entrega("E2", -34.62, -58.52, 1)), camion);

        PlanDeRuteo plan = ((PlanGenerado) uniformeConOrTools().planificar(problema, Map.of(), null, 1)).plan();

        assertEquals(EstadoPlan.VALIDO, plan.estado());
        var primero = plan.rutas().get(0);
        var segundo = plan.rutas().get(1);
        assertEquals(1, primero.paradas().size());
        assertEquals(1, segundo.paradas().size());
        // Viaje 1: 8:00 + 10' + 5' de servicio + 10' = 8:25. Viaje 2: 8:25 + 15' de estadía = 8:40.
        assertEquals(LocalDateTime.of(2026, 10, 26, 8, 25), primero.regreso());
        assertEquals(LocalDateTime.of(2026, 10, 26, 8, 40), segundo.salida());
        assertEquals(LocalDateTime.of(2026, 10, 26, 8, 50), segundo.paradas().get(0).eta());
    }

    @Test
    void conDepositoDeLlegadaDistintoLosViajesIntermediosVuelvenACargarAlDeSalida() {
        // Sale de D1 y termina la jornada en D2. Capacidad 1 y dos entregas: dos viajes.
        Deposito d1 = Problemas.deposito("D1", -34.60, -58.50, 15);
        Deposito d2 = Problemas.deposito("D2", -34.70, -58.40, 15);
        Vehiculo camion = new Vehiculo("V1", "V1", 1, LocalTime.of(8, 0), LocalTime.of(18, 0), "D1", "D2", 2);
        ProblemaVRP problema = Problemas.problema(List.of(d1, d2), List.of(
                Problemas.entrega("E1", -34.61, -58.51, 1), Problemas.entrega("E2", -34.62, -58.52, 1)),
                List.of(camion));

        PlanDeRuteo plan = ((PlanGenerado) uniformeConOrTools().planificar(problema, Map.of(), null, 1)).plan();

        var primero = plan.rutas().get(0);
        var segundo = plan.rutas().get(1);
        // El primer viaje vuelve a D1 (a cargar) y lo informa como su deposito de llegada.
        assertEquals(d1.coordenada(), primero.destino());
        assertEquals("D1", plan.depositoLlegada(primero.vehiculo()).id());
        // El segundo sale de D1 y recien ahi termina en D2.
        assertEquals(d1.coordenada(), segundo.origen());
        assertEquals(d2.coordenada(), segundo.destino());
        assertEquals("D2", plan.depositoLlegada(segundo.vehiculo()).id());
        // Viaje 1: 8:00 + 10' + 5' + 10' = 8:25 en D1. Viaje 2: 8:25 + 15' de estadia en D1 = 8:40.
        assertEquals(LocalDateTime.of(2026, 10, 26, 8, 25), primero.regreso());
        assertEquals(LocalDateTime.of(2026, 10, 26, 8, 40), segundo.salida());
        assertEquals(LocalDateTime.of(2026, 10, 26, 9, 5), segundo.regreso());
    }

    @Test
    void conUnSoloViajeUsadoElVehiculoIgualTerminaEnElDepositoDeLlegada() {
        Deposito d1 = Problemas.deposito("D1", -34.60, -58.50, 15);
        Deposito d2 = Problemas.deposito("D2", -34.70, -58.40, 15);
        Vehiculo camion = new Vehiculo("V1", "V1", 5, LocalTime.of(8, 0), LocalTime.of(18, 0), "D1", "D2", 3);
        ProblemaVRP problema = Problemas.problema(List.of(d1, d2), List.of(
                Problemas.entrega("E1", -34.61, -58.51, 1)), List.of(camion));

        PlanDeRuteo plan = ((PlanGenerado) uniformeConOrTools().planificar(problema, Map.of(), null, 1)).plan();

        assertEquals(3, plan.rutas().size());
        for (int i = 0; i < plan.rutas().size() - 1; i++) {
            assertEquals(d1.coordenada(), plan.rutas().get(i).destino(), "viaje intermedio " + i);
        }
        assertEquals(d2.coordenada(), plan.rutas().getLast().destino(), "el ultimo viaje lleva el vehiculo a D2");
        for (int i = 1; i < plan.rutas().size(); i++) {
            assertEquals(d1.coordenada(), plan.rutas().get(i).origen(), "el viaje " + i + " sale de D1");
            assertTrue(!plan.rutas().get(i).salida().isBefore(plan.rutas().get(i - 1).regreso()),
                    "el viaje " + i + " sale despues de que vuelva el anterior");
        }
    }

    @Test
    void alReoptimizarUnViajeIntermedioSigueVolviendoAlDepositoDeSalida() {
        Deposito d1 = Problemas.deposito("D1", -34.60, -58.50, 15);
        Deposito d2 = Problemas.deposito("D2", -34.70, -58.40, 15);
        Vehiculo camion = new Vehiculo("V1", "V1", 1, LocalTime.of(8, 0), LocalTime.of(18, 0), "D1", "D2", 2);
        ProblemaVRP problema = Problemas.problema(List.of(d1, d2), List.of(
                Problemas.entrega("E1", -34.61, -58.51, 1), Problemas.entrega("E2", -34.62, -58.52, 1)),
                List.of(camion));
        PlanDeRuteo plan = ((PlanGenerado) uniformeConOrTools().planificar(problema, Map.of(), null, 1)).plan();
        String delPrimero = plan.rutas().get(0).paradas().stream()
                .filter(p -> p.entrega() != null).findFirst().orElseThrow().entrega().id();

        var cambios = new vrp.engine.service.CambiosJornada(LocalDateTime.of(2026, 10, 26, 8, 5), List.of(),
                List.of(new vrp.engine.service.ModificacionEntrega(delPrimero, null, false, null, 10)),
                List.of(), List.of());
        PlanDeRuteo nuevo = ((PlanGenerado) new Reoptimizador(uniformeConOrTools()).reoptimizar(plan, cambios)).plan();

        assertEquals(d1.coordenada(), nuevo.rutas().get(0).destino(), "el viaje 1 vuelve a cargar a D1");
        assertEquals(d1.coordenada(), nuevo.rutas().get(1).origen());
        assertEquals(d2.coordenada(), nuevo.rutas().get(1).destino());
        assertTrue(!nuevo.rutas().get(1).salida().isBefore(nuevo.rutas().get(0).regreso().plusMinutes(15)));
    }

    @Test
    void sinTiempoParaElSegundoViajeSeOmiteLaEntrega() {
        // Jornada hasta 8:45: el segundo viaje saldría 8:40 y volvería 9:05.
        Deposito deposito = Problemas.deposito("D1", -34.60, -58.50, 15);
        Vehiculo camion = Problemas.vehiculo("V1", 1, LocalTime.of(8, 0), LocalTime.of(8, 45), 2);
        ProblemaVRP problema = Problemas.problema(deposito, List.of(
                Problemas.entrega("E1", -34.61, -58.51, 1), Problemas.entrega("E2", -34.62, -58.52, 1)), camion);

        PlanDeRuteo plan = ((PlanGenerado) uniformeConOrTools().planificar(problema, Map.of(), null, 1)).plan();

        assertEquals(EstadoPlan.REQUIERE_CONFIRMACION, plan.estado());
        assertEquals(1, plan.omisiones().size());
        assertEquals(1, plan.rutas().stream().mapToInt(r -> r.paradas().size()).sum());
    }

    @Test
    void laSalidaEsperaQueAbraElDeposito() {
        ProblemaVRP problema = Problemas.problema(depositoConHorario(LocalTime.of(9, 0), LocalTime.of(20, 0), 0),
                List.of(E1), V1);

        PlanDeRuteo plan = ((PlanGenerado) uniformeConOrTools().planificar(problema, Map.of(), null, 1)).plan();

        assertEquals(LocalDateTime.of(2026, 10, 26, 9, 0), plan.rutas().get(0).salida());
        assertEquals(LocalDateTime.of(2026, 10, 26, 9, 10), plan.rutas().get(0).paradas().get(0).eta());
    }

    @Test
    void siNoLlegaAVolverAntesDelCierreSeOmiteLaEntrega() {
        // Cierra 8:20; la ruta más corta vuelve 8:25.
        ProblemaVRP problema = Problemas.problema(depositoConHorario(LocalTime.of(6, 0), LocalTime.of(8, 20), 0),
                List.of(E1), V1);

        PlanDeRuteo plan = ((PlanGenerado) uniformeConOrTools().planificar(problema, Map.of(), null, 1)).plan();

        assertEquals(EstadoPlan.REQUIERE_CONFIRMACION, plan.estado());
        assertEquals("E1", plan.omisiones().get(0).entregaId());
        assertTrue(plan.rutas().get(0).paradas().isEmpty());
    }

    @Test
    void unPlanNocturnoCruzaLaMedianoche() {
        // Depósito 18:00 a 02:00, camión 23:30 a 03:00. E1 acepta 23:00 a 01:00 (cruza la medianoche) y
        // E2 01:00 a 03:00 (termina antes de que salga el camión: es la madrugada siguiente).
        Deposito deposito = depositoConHorario(LocalTime.of(18, 0), LocalTime.of(2, 0), 0);
        Vehiculo camion = Problemas.vehiculo("V1", 10, LocalTime.of(23, 30), LocalTime.of(3, 0), 1);
        Entrega e1 = Problemas.entrega("E1", -34.61, -58.51, 1, Problemas.ventana(23, 1));
        Entrega e2 = Problemas.entrega("E2", -34.62, -58.52, 1, Problemas.ventana(1, 3));
        ProblemaVRP problema = Problemas.problema(deposito, List.of(e1, e2), camion);

        PlanDeRuteo plan = ((PlanGenerado) uniformeConOrTools().planificar(problema, Map.of(), null, 1)).plan();

        assertEquals(EstadoPlan.VALIDO, plan.estado(), plan.omisiones().toString());
        var ruta = plan.rutas().get(0);
        assertEquals(LocalDateTime.of(2026, 10, 26, 23, 30), ruta.salida());
        var etas = ruta.paradas().stream().collect(java.util.stream.Collectors.toMap(
                p -> p.entrega().id(), p -> p.eta()));
        // E1: 23:30 + 10' = 23:40 del mismo día. E2 espera la apertura de su ventana: 01:00 del día siguiente.
        assertEquals(LocalDateTime.of(2026, 10, 26, 23, 40), etas.get("E1"));
        assertEquals(LocalDateTime.of(2026, 10, 27, 1, 0), etas.get("E2"));
        assertTrue(!ruta.regreso().isAfter(LocalDateTime.of(2026, 10, 27, 2, 0)), "vuelve antes del cierre");
    }

    @Test
    void laJornadaNocturnaLimitaElRegresoAlDiaSiguiente() {
        // Camión 23:00 a 00:15: una sola entrega entra (23:00 + 10' + 5' + 10' = 23:25), la de la
        // ventana 00:30 a 01:00 queda afuera porque volvería después del fin de jornada.
        Vehiculo camion = Problemas.vehiculo("V1", 10, LocalTime.of(23, 0), LocalTime.of(0, 15), 1);
        Entrega tarde = Problemas.entrega("E2", -34.62, -58.52, 1,
                new VentanaHoraria(LocalTime.of(0, 30), LocalTime.of(1, 0)));
        ProblemaVRP problema = Problemas.problema(Problemas.deposito("D1", -34.60, -58.50),
                List.of(E1, tarde), camion);

        PlanDeRuteo plan = ((PlanGenerado) uniformeConOrTools().planificar(problema, Map.of(), null, 1)).plan();

        assertEquals(List.of("E2"), plan.omisiones().stream().map(o -> o.entregaId()).toList());
        assertEquals(LocalDateTime.of(2026, 10, 26, 23, 10), plan.rutas().get(0).paradas().get(0).eta());
    }
}
