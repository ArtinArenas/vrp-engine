package vrp.engine.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.ortools.Loader;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.routing.MatrizRuteo;
import vrp.engine.testsupport.MatrizFija;
import vrp.engine.testsupport.Problemas;

/**
 * Pruebas del solver real. Se saltean si la librería nativa de OR-Tools no está disponible para
 * la plataforma (por ejemplo, en un contenedor sin la dependencia nativa).
 */
class OrToolsVrpSolverTest {

    private static final Deposito D1 = Problemas.deposito("D1", -34.60, -58.50);
    private static boolean nativosDisponibles;

    @BeforeAll
    static void cargarNativos() {
        try {
            Loader.loadNativeLibraries();
            nativosDisponibles = true;
        } catch (Throwable error) {
            nativosDisponibles = false;
        }
    }

    @BeforeEach
    void requiereNativos() {
        Assumptions.assumeTrue(nativosDisponibles, "OR-Tools nativo no disponible en esta plataforma");
    }

    private static ParametrosSolver parametros() {
        return new ParametrosSolver(Objetivo.DISTANCIA, 1, 10_000_000L, 0L, true);
    }

    private static ModeloRuteo modelo(List<Entrega> entregas, int capacidad, int maxViajes) {
        ProblemaVRP problema = new ProblemaVRP(LocalDate.of(2026, 10, 26), List.of(D1), entregas,
                List.of(Problemas.vehiculo("V1", capacidad, java.time.LocalTime.of(8, 0),
                        java.time.LocalTime.of(18, 0), maxViajes)));
        return ModeloBuilder.construir(problema, Map.of(), null, parametros());
    }

    private static MatrizRuteo matriz(ModeloRuteo modelo) {
        return MatrizFija.uniforme(modelo.nodos(), 1_000, 600).calcular(modelo.coordenadas());
    }

    private static List<Integer> nodosVisitados(SolucionVrp solucion) {
        List<Integer> nodos = new ArrayList<>();
        for (RutaNodos ruta : solucion.rutas()) nodos.addAll(ruta.nodos());
        return nodos;
    }

    @Test
    void asignaTodasLasEntregasCuandoEntranEnLaCapacidad() {
        ModeloRuteo modelo = modelo(List.of(
                Problemas.entrega("E1", -34.61, -58.51, 1),
                Problemas.entrega("E2", -34.62, -58.52, 1)), 10, 1);

        SolucionVrp solucion = new OrToolsVrpSolver().resolver(modelo, matriz(modelo), parametros());

        assertFalse(solucion.sinSolucion());
        assertTrue(solucion.omitidos().isEmpty());
        assertEquals(1, solucion.rutas().size());
        assertEquals(Set.of(1, 2), Set.copyOf(nodosVisitados(solucion)),
                "visita ambas entregas; el orden depende del solver");
    }

    @Test
    void unProblemaChicoNoEsperaElLimiteDeTiempo() {
        ModeloRuteo modelo = modelo(List.of(
                Problemas.entrega("E1", -34.61, -58.51, 1),
                Problemas.entrega("E2", -34.62, -58.52, 1)), 10, 1);
        ParametrosSolver conLimiteAmplio = new ParametrosSolver(Objetivo.DISTANCIA, 10, 10_000_000L, 0L, true);

        long inicio = System.nanoTime();
        SolucionVrp solucion = new OrToolsVrpSolver().resolver(modelo, matriz(modelo), conLimiteAmplio);
        long ms = (System.nanoTime() - inicio) / 1_000_000;

        assertTrue(solucion.omitidos().isEmpty());
        assertTrue(ms < 3_000, "la búsqueda debe cortar al dejar de mejorar, no a los 10 s; tardó " + ms + " ms");
    }

    /** Matriz en línea recta entre las coordenadas del modelo, a 10 m/s. */
    private static MatrizRuteo euclidea(ModeloRuteo modelo) {
        int n = modelo.nodos();
        double[][] d = new double[n][n];
        long[][] t = new long[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                var a = modelo.coordenadas().get(i);
                var b = modelo.coordenadas().get(j);
                d[i][j] = Math.hypot(a.lat() - b.lat(), a.lon() - b.lon()) * 111_000;
                t[i][j] = Math.round(d[i][j] / 10);
            }
        }
        return new MatrizRuteo(d, t);
    }

    /** 100 entregas al azar (semilla fija) y 5 vehículos de 08:00 a 18:00. */
    private static SolucionVrp resolverCienEntregas(int maxViajes) {
        Random azar = new Random(4);
        List<Entrega> entregas = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            entregas.add(Problemas.entrega("E" + i, -34.6 + azar.nextDouble() * 0.1, -58.5 + azar.nextDouble() * 0.1));
        }
        List<vrp.engine.model.Vehiculo> vehiculos = new ArrayList<>();
        for (int v = 0; v < 5; v++) {
            vehiculos.add(Problemas.vehiculo("V" + v, 1_000, java.time.LocalTime.of(8, 0),
                    java.time.LocalTime.of(18, 0), maxViajes));
        }
        ProblemaVRP problema = Problemas.problema(List.of(Problemas.deposito("D1", -34.55, -58.45)), entregas, vehiculos);
        ParametrosSolver parametros = new ParametrosSolver(Objetivo.DISTANCIA, 5, 10_000_000L, 0L, true);
        ModeloRuteo modelo = ModeloBuilder.construir(problema, Map.of(), null, parametros);
        return new OrToolsVrpSolver().resolver(modelo, euclidea(modelo), parametros);
    }

    @Test
    void conMuchasEntregasYFinDeJornadaEncuentraSolucion() {
        SolucionVrp solucion = resolverCienEntregas(1);

        assertFalse(solucion.sinSolucion());
        assertTrue(solucion.omitidos().isEmpty(), "las 100 entregas entran en 5 jornadas; omitidas: "
                + solucion.omitidos().size());
    }

    @Test
    void conMuchasEntregasYVariosViajesEncuentraSolucion() {
        SolucionVrp solucion = resolverCienEntregas(2);

        assertFalse(solucion.sinSolucion());
        assertTrue(solucion.omitidos().isEmpty(), "las 100 entregas entran en 5 jornadas; omitidas: "
                + solucion.omitidos().size());
    }

    /**
     * Jornada de 08:00 a 10:00 con tramos de 10 min y 5 min de servicio: un viaje con k entregas
     * vuelve a las 08:00 + 15k + 10 min, así que entran 7 y el primer viaje ocupa toda la jornada.
     */
    private static SolucionVrp resolverJornadaCorta(int entregas) {
        List<Entrega> lista = new ArrayList<>();
        for (int i = 0; i < entregas; i++) lista.add(Problemas.entrega("E" + i, -34.61 - i * 0.01, -58.51, 1));
        ProblemaVRP problema = new ProblemaVRP(LocalDate.of(2026, 10, 26), List.of(D1), lista,
                List.of(Problemas.vehiculo("V1", 100, java.time.LocalTime.of(8, 0),
                        java.time.LocalTime.of(10, 0), 2)));
        ParametrosSolver parametros = new ParametrosSolver(Objetivo.DISTANCIA, 2, 10_000_000L, 0L, true);
        ModeloRuteo modelo = ModeloBuilder.construir(problema, Map.of(), null, parametros);
        return new OrToolsVrpSolver().resolver(modelo, matriz(modelo), parametros);
    }

    @Test
    void elPrimerViajeOcupaLaJornadaYElSegundoQuedaSinUsar() {
        SolucionVrp solucion = resolverJornadaCorta(7);

        assertFalse(solucion.sinSolucion());
        assertTrue(solucion.omitidos().isEmpty());
        assertEquals(7, solucion.rutas().get(0).nodos().size(), "el primer viaje lleva todo");
        assertTrue(solucion.rutas().get(1).nodos().isEmpty(), "el segundo viaje no tiene tiempo");
    }

    @Test
    void elFinDeJornadaSigueSiendoUnLimiteDuroEnElSegundoViaje() {
        SolucionVrp solucion = resolverJornadaCorta(8);

        assertFalse(solucion.sinSolucion());
        assertEquals(1, solucion.omitidos().size(), "solo 7 entregas entran antes de las 10:00");
        assertTrue(solucion.rutas().get(1).nodos().isEmpty(), "el segundo viaje volvería tarde");
    }

    @Test
    void omiteLaEntregaQueNoEntraEnLaCapacidad() {
        ModeloRuteo modelo = modelo(List.of(
                Problemas.entrega("E1", -34.61, -58.51, 2),
                Problemas.entrega("E2", -34.62, -58.52, 2)), 2, 1);

        SolucionVrp solucion = new OrToolsVrpSolver().resolver(modelo, matriz(modelo), parametros());

        assertFalse(solucion.sinSolucion());
        assertEquals(1, solucion.omitidos().size());
        assertEquals(1, nodosVisitados(solucion).size());
        int omitido = solucion.omitidos().get(0);
        assertTrue(omitido == 1 || omitido == 2, "el nodo omitido debe ser una entrega");
    }

    @Test
    void conVariosViajesReparteLasEntregasEntreLosTurnos() {
        ModeloRuteo modelo = modelo(List.of(
                Problemas.entrega("E1", -34.61, -58.51, 2),
                Problemas.entrega("E2", -34.62, -58.52, 2)), 2, 2);

        SolucionVrp solucion = new OrToolsVrpSolver().resolver(modelo, matriz(modelo), parametros());

        assertFalse(solucion.sinSolucion());
        assertTrue(solucion.omitidos().isEmpty(), "dos viajes de capacidad 2 alcanzan para ambas entregas");
        assertEquals(2, solucion.rutas().size(), "una ruta por viaje virtual");
        assertEquals(2, nodosVisitados(solucion).size());
    }

    @Test
    void sinEntregasDevuelveUnaRutaVaciaPorVehiculo() {
        ModeloRuteo modelo = modelo(List.of(), 10, 1);

        SolucionVrp solucion = new OrToolsVrpSolver().resolver(modelo, matriz(modelo), parametros());

        assertFalse(solucion.sinSolucion());
        assertTrue(solucion.omitidos().isEmpty());
        assertEquals(1, solucion.rutas().size());
        assertTrue(solucion.rutas().get(0).nodos().isEmpty());
    }

    @Test
    void unaMatrizDeTamanoIncorrectoEsUnError() {
        ModeloRuteo modelo = modelo(List.of(Problemas.entrega("E1", -34.61, -58.51)), 10, 1);
        MatrizRuteo incorrecta = MatrizFija.uniforme(modelo.nodos() + 1, 1_000, 600)
                .calcular(modelo.coordenadas());

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new OrToolsVrpSolver().resolver(modelo, incorrecta, parametros()));
        assertTrue(error.getMessage().contains("no coincide"));
    }

    @Test
    void unaMatrizConHuecosEsUnError() {
        ModeloRuteo modelo = modelo(List.of(Problemas.entrega("E1", -34.61, -58.51)), 10, 1);
        MatrizRuteo conHueco = new MatrizRuteo(
                new double[][]{{0, -1}, {-1, 0}}, new long[][]{{0, -1}, {-1, 0}});

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new OrToolsVrpSolver().resolver(modelo, conHueco, parametros()));
        assertTrue(error.getMessage().contains("pares sin ruta"));
    }
}
