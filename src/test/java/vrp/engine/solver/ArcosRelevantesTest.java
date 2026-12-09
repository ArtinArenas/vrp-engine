package vrp.engine.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Coordenada;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.resultado.ErrorRuta;
import vrp.engine.routing.MatrizRuteo;
import vrp.engine.testsupport.Problemas;

class ArcosRelevantesTest {

    private static final Deposito D1 = Problemas.deposito("D1", -34.60, -58.50);
    private static final Deposito D2 = Problemas.deposito("D2", -34.55, -58.45);
    private static final Entrega E1 = Problemas.entrega("E1", -34.61, -58.51);
    private static final Entrega E2 = Problemas.entrega("E2", -34.62, -58.52);
    private static final Vehiculo V1 = Problemas.vehiculo("V1", 10);

    private static ModeloRuteo modelo(List<Deposito> depositos, List<Entrega> entregas,
            Map<String, Coordenada> posiciones, Vehiculo... vehiculos) {
        ProblemaVRP problema = new ProblemaVRP(LocalDate.of(2026, 10, 26), depositos, entregas,
                List.of(vehiculos));
        return ModeloBuilder.construir(problema, posiciones, null, ParametrosSolver.porDefecto());
    }

    private static ModeloRuteo modeloSimple() {
        return modelo(List.of(D1), List.of(E1, E2), Map.of(), V1);
    }

    @Test
    void losArcosQuePuedeRecorrerUnVehiculoSonRelevantes() {
        ModeloRuteo m = modeloSimple();

        assertTrue(ArcosRelevantes.relevante(m, 0, 1), "deposito -> cliente");
        assertTrue(ArcosRelevantes.relevante(m, 1, 0), "cliente -> deposito");
        assertTrue(ArcosRelevantes.relevante(m, 1, 2), "cliente -> cliente");
        assertTrue(ArcosRelevantes.relevante(m, 2, 1));
        assertFalse(ArcosRelevantes.relevante(m, 0, 0), "un nodo consigo mismo nunca importa");
        assertFalse(ArcosRelevantes.relevante(m, 1, 1));
    }

    @Test
    void unDepositoQueNingunVehiculoUsaNoGeneraArcosRelevantes() {
        // Hay dos depósitos, pero el único vehículo sale y vuelve al primero (D1).
        ModeloRuteo m = modelo(List.of(D1, D2), List.of(E1), Map.of(), V1);

        assertFalse(ArcosRelevantes.relevante(m, 0, 1), "no se puede llegar a un deposito ajeno");
        assertFalse(ArcosRelevantes.relevante(m, 1, 2), "no se puede salir de un deposito ajeno");
        assertFalse(ArcosRelevantes.relevante(m, 2, 1));
        assertTrue(ArcosRelevantes.relevante(m, 0, 2));
        assertTrue(ArcosRelevantes.relevante(m, 2, 0));
    }

    @Test
    void laPosicionGpsDelChoferEsUnInicioValidoPeroNoUnaSalidaDeDeposito() {
        Coordenada posicion = Problemas.c(-34.59, -58.49);
        ModeloRuteo m = modelo(List.of(D1), List.of(E1), Map.of("V1", posicion), V1);

        assertEquals(1, m.inicios()[0], "el viaje arranca en la posición reportada");
        assertTrue(ArcosRelevantes.relevante(m, 1, 2), "posición -> cliente");
        assertTrue(ArcosRelevantes.relevante(m, 2, 0), "cliente -> deposito");
        assertFalse(ArcosRelevantes.relevante(m, 0, 2), "el depósito ya no es un inicio");
    }

    @Test
    void huecosListaLosParesRelevantesSinRuta() {
        MatrizRuteo matriz = new MatrizRuteo(
                new double[][]{{0, 1_000, 1_000}, {1_000, 0, -1}, {1_000, -1, 0}},
                new long[][]{{0, 600, 600}, {600, 0, -1}, {600, -1, 0}});

        List<ErrorRuta> huecos = ArcosRelevantes.huecos(modeloSimple(), matriz);

        assertEquals(2, huecos.size());
        assertTrue(huecos.contains(new ErrorRuta("E1", "E2")));
        assertTrue(huecos.contains(new ErrorRuta("E2", "E1")));
    }

    @Test
    void unParSinRutaQueNoImportaNoSeInforma() {
        // Falta D1 <-> D2, pero ningún vehículo los usa.
        MatrizRuteo matriz = new MatrizRuteo(
                new double[][]{{0, -1, 1_000}, {-1, 0, 1_000}, {1_000, 1_000, 0}},
                new long[][]{{0, -1, 600}, {-1, 0, 600}, {600, 600, 0}});

        assertTrue(ArcosRelevantes.huecos(modelo(List.of(D1, D2), List.of(E1), Map.of(), V1), matriz)
                .isEmpty());
    }

    @Test
    void sanearRellenaConCeroLosParesSinRutaYRespetaLosValidos() {
        MatrizRuteo matriz = new MatrizRuteo(
                new double[][]{{0, 1_000, -1}, {1_000, 0, -1}, {-1, -1, -1}},
                new long[][]{{0, 600, -1}, {600, 0, -1}, {-1, -1, -1}});

        MatrizRuteo saneada = ArcosRelevantes.sanear(modeloSimple(), matriz);

        assertTrue(saneada.sinHuecos());
        assertEquals(1_000, saneada.distanciasM()[0][1]);
        assertEquals(600, saneada.tiemposSeg()[0][1]);
        assertEquals(0, saneada.distanciasM()[0][2]);
        assertEquals(0, saneada.tiemposSeg()[2][0]);
    }
}
