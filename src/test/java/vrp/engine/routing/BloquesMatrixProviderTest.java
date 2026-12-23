package vrp.engine.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Coordenada;

class BloquesMatrixProviderTest {

    private static final List<Coordenada> PUNTOS = List.of(
            new Coordenada(-34.60, -58.50),
            new Coordenada(-34.61, -58.51),
            new Coordenada(-34.62, -58.52));

    /** Proveedor que registra el tamaño de cada bloque pedido. */
    private static final class PorBloques extends BloquesMatrixProvider {

        private final List<String> bloques = new ArrayList<>();
        private final boolean dimensionesRotas;

        PorBloques(int tamanoBloque, boolean dimensionesRotas) {
            super(tamanoBloque);
            this.dimensionesRotas = dimensionesRotas;
        }

        @Override
        public String nombre() {
            return "bloques";
        }

        @Override
        protected BloqueMatriz pedirBloque(List<Coordenada> origenes, List<Coordenada> destinos) throws IOException {
            bloques.add(origenes.size() + "x" + destinos.size());
            int filas = dimensionesRotas ? origenes.size() + 1 : origenes.size();
            double[][] d = new double[filas][destinos.size()];
            long[][] t = new long[filas][destinos.size()];
            for (int i = 0; i < origenes.size(); i++) {
                for (int j = 0; j < destinos.size(); j++) {
                    d[i][j] = 100;
                    t[i][j] = 60;
                }
            }
            return new BloqueMatriz(d, t);
        }
    }

    @Test
    void pideLaMatrizPorBloques() {
        PorBloques proveedor = new PorBloques(2, false);

        MatrizRuteo matriz = proveedor.calcular(PUNTOS);

        assertEquals(4, proveedor.bloques.size(), "3 puntos en bloques de 2 dan 2x2 bloques");
        assertEquals(3, matriz.tamano());
        assertEquals(100, matriz.distanciasM()[0][1]);
        assertEquals(60, matriz.tiemposSeg()[2][0]);
    }

    @Test
    void laDiagonalSiempreEsCero() {
        MatrizRuteo matriz = new PorBloques(2, false).calcular(PUNTOS);
        for (int i = 0; i < matriz.tamano(); i++) {
            assertEquals(0, matriz.distanciasM()[i][i]);
            assertEquals(0, matriz.tiemposSeg()[i][i]);
        }
    }

    @Test
    void unBloqueConDimensionesInesperadasFalla() {
        RoutingException error = assertThrows(RoutingException.class,
                () -> new PorBloques(2, true).calcular(PUNTOS));
        assertEquals("bloques: Bloque de matriz con dimensiones inesperadas", error.getMessage());
    }

    @Test
    void elTamanoDeBloqueSeNormalizaAUno() {
        PorBloques proveedor = new PorBloques(0, false);
        proveedor.calcular(List.of(PUNTOS.get(0), PUNTOS.get(1)));
        assertEquals(4, proveedor.bloques.size(), "2x2 bloques de 1x1");
    }

    /** Proveedor simultaneo: la distancia identifica el par y cuenta cuantos pedidos hay a la vez. */
    private static final class Simultaneo extends BloquesMatrixProvider {

        private final AtomicInteger enCurso = new AtomicInteger();
        private final AtomicInteger maximo = new AtomicInteger();
        private final AtomicInteger pares = new AtomicInteger();
        private final boolean falla;

        Simultaneo(int simultaneos, double multiplicador, boolean falla) {
            super(2, simultaneos, multiplicador);
            this.falla = falla;
        }

        @Override
        public String nombre() {
            return "simultaneo";
        }

        @Override
        protected BloqueMatriz pedirBloque(List<Coordenada> origenes, List<Coordenada> destinos) throws IOException {
            maximo.accumulateAndGet(enCurso.incrementAndGet(), Math::max);
            try {
                Thread.sleep(20);
                if (falla) throw new IOException("sin servicio");
                pares.addAndGet(origenes.size() * destinos.size());
                double[][] d = new double[origenes.size()][destinos.size()];
                long[][] t = new long[origenes.size()][destinos.size()];
                for (int i = 0; i < origenes.size(); i++) {
                    for (int j = 0; j < destinos.size(); j++) {
                        d[i][j] = origenes.get(i).lat() * 1000 + destinos.get(j).lat();
                        t[i][j] = 100;
                    }
                }
                return new BloqueMatriz(d, t);
            } catch (InterruptedException e) {
                throw new IOException(e);
            } finally {
                enCurso.decrementAndGet();
            }
        }
    }

    private static List<Coordenada> puntos(int n) {
        return IntStream.range(0, n).mapToObj(i -> new Coordenada(i, 0)).toList();
    }

    @Test
    void variosPedidosALaVezArmanLaMismaMatrizSinPasarElMaximo() throws Exception {
        Simultaneo proveedor = new Simultaneo(3, 1.0, false);
        // Dos planes a la vez comparten el maximo.
        try (var hilos = Executors.newFixedThreadPool(2)) {
            var a = hilos.submit(() -> proveedor.calcular(puntos(9)));
            var b = hilos.submit(() -> proveedor.calcular(puntos(9)));
            for (MatrizRuteo m : List.of(a.get(), b.get())) {
                for (int i = 0; i < 9; i++) {
                    for (int j = 0; j < 9; j++) assertEquals(i == j ? 0 : i * 1000 + j, m.distanciasM()[i][j]);
                }
            }
        }
        assertEquals(3, proveedor.maximo.get());
    }

    @Test
    void siUnPedidoSimultaneoFallaFallaLaMatriz() {
        RoutingException error = assertThrows(RoutingException.class,
                () -> new Simultaneo(3, 1.0, true).calcular(puntos(9)));
        assertEquals("simultaneo: sin servicio", error.getMessage());
    }

    @Test
    void elMultiplicadorCorrigeLosTiemposYNoLasDistancias() {
        MatrizRuteo m = new Simultaneo(1, 1.5, false).calcular(puntos(3));

        assertEquals(150, m.tiemposSeg()[0][1]);
        assertEquals(2001, m.distanciasM()[2][1]);
        assertEquals(List.of(new FuenteTiempos("simultaneo", 1.5, 6)), m.fuentes());
    }

    @Test
    void alCompletarPideSoloLosParesQueFaltan() {
        double[][] d = new double[8][8];
        long[][] t = new long[8][8];
        for (int i = 0; i < 8; i++) {
            for (int j = 0; j < 8; j++) {
                boolean hueco = i == 5 && j != 5;
                d[i][j] = hueco ? -1 : 7;
                t[i][j] = hueco ? -1 : 7;
            }
        }
        MatrizRuteo parcial = new MatrizRuteo(d, t, List.of(new FuenteTiempos("primero", 1, 49)));
        Simultaneo proveedor = new Simultaneo(2, 2.0, false);

        MatrizRuteo m = proveedor.completar(puntos(8), parcial);

        assertTrue(m.sinHuecos());
        assertEquals(7, proveedor.pares.get());
        assertEquals(200, m.tiemposSeg()[5][0]);
        assertEquals(7, m.tiemposSeg()[0][5], "lo que ya estaba no se toca");
        assertEquals(List.of(new FuenteTiempos("primero", 1, 49), new FuenteTiempos("simultaneo", 2.0, 7)), m.fuentes());
    }

    /** Rechaza los bloques con algun par a mas de 1 grado, como Valhalla con su distancia maxima. */
    private static final class ConLimite extends BloquesMatrixProvider {

        private final AtomicInteger pedidos = new AtomicInteger();
        private final boolean nada;

        ConLimite(boolean nada) {
            super(50, 4, 1.0);
            this.nada = nada;
        }

        @Override
        public String nombre() {
            return "limite";
        }

        @Override
        protected BloqueMatriz pedirBloque(List<Coordenada> origenes, List<Coordenada> destinos) throws IOException {
            pedidos.incrementAndGet();
            double[][] d = new double[origenes.size()][destinos.size()];
            long[][] t = new long[origenes.size()][destinos.size()];
            for (int i = 0; i < origenes.size(); i++) {
                for (int j = 0; j < destinos.size(); j++) {
                    if (nada || Math.abs(origenes.get(i).lat() - destinos.get(j).lat()) > 1) {
                        throw new BloqueRechazadoException("HTTP 400: muy lejos");
                    }
                    d[i][j] = 100;
                    t[i][j] = 60;
                }
            }
            return new BloqueMatriz(d, t);
        }
    }

    private static List<Coordenada> dosCiudades() {
        List<Coordenada> puntos = new ArrayList<>();
        for (int i = 0; i < 8; i++) puntos.add(new Coordenada(-34.6 - i * 0.01, -58.5));
        for (int i = 0; i < 8; i++) puntos.add(new Coordenada(-41.1 - i * 0.01, -71.3));
        return puntos;
    }

    @Test
    void soloLosParesLejanosPasanAlProximoProveedor() {
        MatrizRuteo m = new MatrixChain(List.of(new ConLimite(false), new PorBloques(50, false))).calcular(dosCiudades());
        assertEquals(true, m.sinHuecos());
        assertEquals(List.of("limite", "bloques"), m.fuentes().stream().map(f -> f.proveedor()).toList());
        assertEquals(2 * 8 * 7, m.fuentes().get(0).pares());
    }

    @Test
    void siNoAceptaNadaCortaConPocosPedidos() {
        List<Coordenada> puntos = new ArrayList<>();
        for (int i = 0; i < 100; i++) puntos.add(new Coordenada(-30 - i * 0.1, -60));
        ConLimite proveedor = new ConLimite(true);
        RoutingException error = assertThrows(RoutingException.class, () -> proveedor.calcular(puntos));
        assertEquals("limite: HTTP 400: muy lejos", error.getMessage());
        assertEquals(true, proveedor.pedidos.get() <= 410, "pedidos: " + proveedor.pedidos.get());
    }

    @Test
    void unaMatrizChicaNoEsperaALosBloquesDeUnaGrande() throws Exception {
        var grandeTrabada = new java.util.concurrent.CountDownLatch(1);
        var soltar = new java.util.concurrent.CountDownLatch(1);
        BloquesMatrixProvider proveedor = new BloquesMatrixProvider(2, 1, 1.0) {
            private final AtomicInteger pedidos = new AtomicInteger();

            @Override
            public String nombre() {
                return "lento";
            }

            @Override
            protected BloqueMatriz pedirBloque(List<Coordenada> origenes, List<Coordenada> destinos) throws IOException {
                if (pedidos.incrementAndGet() == 1) {
                    grandeTrabada.countDown();
                    try {
                        soltar.await();
                    } catch (InterruptedException e) {
                        throw new IOException(e);
                    }
                }
                return new BloqueMatriz(new double[origenes.size()][destinos.size()],
                        new long[origenes.size()][destinos.size()]);
            }
        };
        try (var hilos = Executors.newFixedThreadPool(2)) {
            var grande = hilos.submit(() -> proveedor.calcular(PUNTOS));
            grandeTrabada.await();
            try {
                hilos.submit(() -> proveedor.calcular(PUNTOS.subList(0, 2)))
                        .get(5, java.util.concurrent.TimeUnit.SECONDS);
            } finally {
                soltar.countDown();
            }
            grande.get(5, java.util.concurrent.TimeUnit.SECONDS);
        }
    }
}
