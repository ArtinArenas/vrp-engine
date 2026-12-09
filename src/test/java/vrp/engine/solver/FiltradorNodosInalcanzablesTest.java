package vrp.engine.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.plan.MotivoOmision;
import vrp.engine.plan.Omision;
import vrp.engine.routing.MatrizRuteo;
import vrp.engine.testsupport.Problemas;

class FiltradorNodosInalcanzablesTest {

    private static final Deposito D1 = Problemas.deposito("D1", -34.60, -58.50);
    private static final Entrega E1 = Problemas.entrega("E1", -34.61, -58.51, 2);
    private static final Entrega E2 = Problemas.entrega("E2", -34.62, -58.52, 3);

    private static ModeloRuteo modelo() {
        ProblemaVRP problema = new ProblemaVRP(LocalDate.of(2026, 10, 26), List.of(D1),
                List.of(E1, E2), List.of(Problemas.vehiculo("V1", 10)));
        return ModeloBuilder.construir(problema, Map.of(), null, ParametrosSolver.porDefecto());
    }

    /** D1 <-> E1 con ruta; E2 sin ninguna conexión. */
    private static MatrizRuteo matrizConE2Aislada() {
        return new MatrizRuteo(
                new double[][]{{0, 1_000, -1}, {1_000, 0, -1}, {-1, -1, -1}},
                new long[][]{{0, 600, -1}, {600, 0, -1}, {-1, -1, -1}});
    }

    private static MatrizRuteo matrizSinRutas() {
        return new MatrizRuteo(new double[][]{{-1, -1, -1}, {-1, -1, -1}, {-1, -1, -1}},
                new long[][]{{-1, -1, -1}, {-1, -1, -1}, {-1, -1, -1}});
    }

    @Test
    void eliminaLaEntregaInalcanzableYLaInforma() {
        FiltradorNodosInalcanzables.ResultadoFiltrado resultado =
                FiltradorNodosInalcanzables.filtrar(modelo(), matrizConE2Aislada(), true);

        ModeloRuteo filtrado = resultado.modeloFiltrado();
        assertEquals(2, filtrado.nodos());
        assertEquals(List.of("D1", "E1"), filtrado.idsNodo());
        assertEquals(1, filtrado.primerNodoEntrega());
        assertEquals(1, filtrado.entregas().size());
        assertEquals("E1", filtrado.entregas().get(0).id());
        assertEquals(2, filtrado.demanda()[1]);

        assertEquals(1, resultado.omisionesSinRuta().size());
        Omision omision = resultado.omisionesSinRuta().get(0);
        assertEquals("E2", omision.entregaId());
        assertEquals(MotivoOmision.SIN_RUTA, omision.motivo());
        assertTrue(omision.detalle().contains("E2"));
    }

    @Test
    void mantieneDepositosEIniciosAlFrente() {
        ModeloRuteo filtrado = FiltradorNodosInalcanzables
                .filtrar(modelo(), matrizConE2Aislada(), true).modeloFiltrado();

        assertEquals(0, filtrado.inicios()[0]);
        assertEquals(0, filtrado.fines()[0]);
        assertFalse(filtrado.esEntrega(0));
        assertTrue(filtrado.esEntrega(1));
        assertEquals(2, filtrado.coordenadas().size());
    }

    @Test
    void enModoEstrictoDevuelveElModeloOriginalConLasOmisiones() {
        ModeloRuteo original = modelo();

        FiltradorNodosInalcanzables.ResultadoFiltrado resultado =
                FiltradorNodosInalcanzables.filtrar(original, matrizConE2Aislada(), false);

        assertSame(original, resultado.modeloFiltrado());
        assertEquals(3, resultado.modeloFiltrado().nodos());
        assertEquals(1, resultado.omisionesSinRuta().size());
    }

    @Test
    void siNingunaEntregaEsAlcanzableQuedaSoloElDeposito() {
        FiltradorNodosInalcanzables.ResultadoFiltrado resultado =
                FiltradorNodosInalcanzables.filtrar(modelo(), matrizSinRutas(), true);

        ModeloRuteo filtrado = resultado.modeloFiltrado();
        assertEquals(1, filtrado.nodos());
        assertEquals(List.of("D1"), filtrado.idsNodo());
        assertTrue(filtrado.entregas().isEmpty());
        assertEquals(1, filtrado.primerNodoEntrega(),
                "sin entregas, todos los nodos son depósitos o posiciones");
        assertEquals(2, resultado.omisionesSinRuta().size());
    }

    @Test
    void unaEntregaSinRegresoAlDepositoTambienEsInalcanzable() {
        // Hay ruta D1 -> E2, pero no E2 -> D1.
        MatrizRuteo soloIda = new MatrizRuteo(
                new double[][]{{0, 1_000, 1_000}, {1_000, 0, 1_000}, {-1, 1_000, 0}},
                new long[][]{{0, 600, 600}, {600, 0, 600}, {-1, 600, 0}});

        FiltradorNodosInalcanzables.ResultadoFiltrado resultado =
                FiltradorNodosInalcanzables.filtrar(modelo(), soloIda, true);

        assertEquals(2, resultado.modeloFiltrado().nodos());
        assertEquals(1, resultado.omisionesSinRuta().size());
        assertEquals("E2", resultado.omisionesSinRuta().get(0).entregaId());
    }

    @Test
    void sinEntregasNoHayNadaQueFiltrar() {
        ProblemaVRP sinEntregas = new ProblemaVRP(LocalDate.of(2026, 10, 26), List.of(D1),
                List.of(), List.of(Problemas.vehiculo("V1", 10)));
        ModeloRuteo vacio = ModeloBuilder.construir(sinEntregas, Map.of(), null,
                ParametrosSolver.porDefecto());

        FiltradorNodosInalcanzables.ResultadoFiltrado resultado =
                FiltradorNodosInalcanzables.filtrar(vacio, matrizSinRutas(), true);

        assertEquals(1, resultado.modeloFiltrado().nodos());
        assertTrue(resultado.omisionesSinRuta().isEmpty());
    }

    @Test
    void laMatrizFiltradaQuedaAlineadaConElModelo() {
        // E1 (nodo del medio) aislada; E2 conectada con D1.
        MatrizRuteo conE1Aislada = new MatrizRuteo(
                new double[][]{{0, -1, 2_000}, {-1, -1, -1}, {2_000, -1, 0}},
                new long[][]{{0, -1, 1_200}, {-1, -1, -1}, {1_200, -1, 0}});

        FiltradorNodosInalcanzables.ResultadoFiltrado resultado =
                FiltradorNodosInalcanzables.filtrar(modelo(), conE1Aislada, true);

        assertEquals(List.of("D1", "E2"), resultado.modeloFiltrado().idsNodo());
        MatrizRuteo filtrada = resultado.matrizFiltrada();
        assertEquals(2, filtrada.tamano());
        assertEquals(1_200, filtrada.tiemposSeg()[0][1]);
        assertEquals(1_200, filtrada.tiemposSeg()[1][0]);
        assertEquals(2_000, filtrada.distanciasM()[0][1]);
    }

    @Test
    void sinOmisionesDevuelveLaMismaMatriz() {
        MatrizRuteo completa = new MatrizRuteo(
                new double[][]{{0, 1, 1}, {1, 0, 1}, {1, 1, 0}},
                new long[][]{{0, 1, 1}, {1, 0, 1}, {1, 1, 0}});

        assertSame(completa, FiltradorNodosInalcanzables.filtrar(modelo(), completa, true).matrizFiltrada());
    }

    @Test
    void inicioYFinDebenSerDelMismoVehiculo() {
        Deposito d2 = Problemas.deposito("D2", -34.55, -58.45);
        Vehiculo v1 = new Vehiculo("V1", "V1", 10, LocalTime.of(8, 0), LocalTime.of(18, 0), "D1", "D1", 1);
        Vehiculo v2 = new Vehiculo("V2", "V2", 10, LocalTime.of(8, 0), LocalTime.of(18, 0), "D2", "D2", 1);
        ProblemaVRP problema = new ProblemaVRP(LocalDate.of(2026, 10, 26), List.of(D1, d2),
                List.of(E1), List.of(v1, v2));
        ModeloRuteo m = ModeloBuilder.construir(problema, Map.of(), null, ParametrosSolver.porDefecto());
        // Nodos: D1, D2, E1. Se llega a E1 solo desde D1 y desde E1 solo se vuelve a D2.
        MatrizRuteo cruzada = new MatrizRuteo(
                new double[][]{{0, 1, 1}, {1, 0, -1}, {-1, 1, 0}},
                new long[][]{{0, 1, 1}, {1, 0, -1}, {-1, 1, 0}});

        FiltradorNodosInalcanzables.ResultadoFiltrado resultado =
                FiltradorNodosInalcanzables.filtrar(m, cruzada, true);

        assertEquals(1, resultado.omisionesSinRuta().size());
        assertEquals("E1", resultado.omisionesSinRuta().get(0).entregaId());
    }
}
