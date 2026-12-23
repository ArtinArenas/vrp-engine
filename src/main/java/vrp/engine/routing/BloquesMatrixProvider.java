package vrp.engine.routing;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vrp.engine.model.Coordenada;

public abstract class BloquesMatrixProvider implements RoutingMatrixProvider {

    private static final Logger LOG = LoggerFactory.getLogger(BloquesMatrixProvider.class);

    private final int tamanoBloque;
    private final int simultaneos;
    private final double multiplicador;
    /**
     * Pedidos en curso al servicio, entre todos los planes que se calculan a la vez. Es por orden de
     * llegada: un plan chico no espera a que termine la matriz completa de uno grande.
     */
    private final Semaphore turnos;
    /**
     * Turnos aparte para las matrices que entran en un solo bloque: el recalculo de una ruta en curso, con
     * el chofer esperando, no hace fila detras de los bloques de un plan grande.
     */
    private final Semaphore turnosChicas;

    protected BloquesMatrixProvider(int tamanoBloque) {
        this(tamanoBloque, 1, 1.0);
    }

    /**
     * @param simultaneos   pedidos a la vez que se le hacen al servicio
     * @param multiplicador factor que corrige los tiempos del servicio (1 = sin corregir)
     */
    protected BloquesMatrixProvider(int tamanoBloque, int simultaneos, double multiplicador) {
        if (!(multiplicador > 0) || Double.isInfinite(multiplicador)) {
            throw new IllegalArgumentException("El multiplicador de tiempos debe ser mayor a 0: " + multiplicador);
        }
        this.tamanoBloque = Math.max(1, tamanoBloque);
        this.simultaneos = Math.max(1, simultaneos);
        this.multiplicador = multiplicador;
        this.turnos = new Semaphore(this.simultaneos, true);
        this.turnosChicas = new Semaphore(this.simultaneos, true);
    }

    /** Pide al servicio la matriz entre un grupo de orígenes y un grupo de destinos. */
    protected abstract BloqueMatriz pedirBloque(List<Coordenada> origenes, List<Coordenada> destinos)
            throws IOException;

    /** Arma la matriz completa pidiendo bloques de tamaño acotado. */
    @Override
    public MatrizRuteo calcular(List<Coordenada> puntos) {
        return pedir(puntos, null);
    }

    /** Pide solo los pares que le faltan a {@code parcial}. */
    @Override
    public MatrizRuteo completar(List<Coordenada> puntos, MatrizRuteo parcial) {
        return parcial.completarCon(pedir(puntos, parcial));
    }

    private MatrizRuteo pedir(List<Coordenada> puntos, MatrizRuteo parcial) {
        int n = puntos.size();
        double[][] distancias = new double[n][n];
        long[][] tiempos = new long[n][n];
        for (int i = 0; i < n; i++) {
            Arrays.fill(distancias[i], MatrizRuteo.NO_RUTA);
            Arrays.fill(tiempos[i], MatrizRuteo.NO_RUTA);
        }

        Rechazos rechazos = new Rechazos();
        try {
            resolver(puntos, bloques(n, parcial), distancias, tiempos, rechazos);
        } catch (IOException | RuntimeException e) {
            throw new RoutingException(nombre() + ": " + e.getMessage(), e);
        }

        long pares = 0;
        for (int i = 0; i < n; i++) {
            // La distancia de un punto a sí mismo es siempre 0.
            distancias[i][i] = 0;
            tiempos[i][i] = 0;
            for (int j = 0; j < n; j++) {
                if (i != j && tiempos[i][j] >= 0 && distancias[i][j] >= 0) pares++;
            }
        }
        if (rechazos.pares.get() > 0) {
            // Sin ningun par, este proveedor no aporta nada.
            if (pares == 0) throw new RoutingException(nombre() + ": " + rechazos.motivo);
            LOG.warn("{} no acepto {} pares de una matriz de {} puntos y quedan para el proximo proveedor: {}",
                    nombre(), rechazos.pares.get(), n, rechazos.motivo);
        }
        return new MatrizRuteo(distancias, tiempos, List.of(new FuenteTiempos(nombre(), multiplicador, pares)));
    }

    /** Filas y columnas de la matriz que se piden juntas. */
    private record Bloque(int[] filas, int[] columnas) {

        /** El bloque partido al medio por su lado mas largo. */
        List<Bloque> mitades() {
            boolean porFilas = filas.length >= columnas.length;
            int[] largo = porFilas ? filas : columnas;
            int[] a = Arrays.copyOfRange(largo, 0, largo.length / 2);
            int[] b = Arrays.copyOfRange(largo, largo.length / 2, largo.length);
            return porFilas ? List.of(new Bloque(a, columnas), new Bloque(b, columnas))
                    : List.of(new Bloque(filas, a), new Bloque(filas, b));
        }
    }

    /** Veces que se parten bloques rechazados en una matriz: acota los pedidos si no acepta nada. */
    private static final int DIVISIONES_MAXIMAS = 200;

    /** Pares que el servicio no acepto en una matriz. */
    private static final class Rechazos {
        private final AtomicInteger divisiones = new AtomicInteger();
        private final AtomicInteger pares = new AtomicInteger();
        private volatile String motivo;
    }

    /**
     * La matriz se pide por bloques para respetar los límites de los servidores. Con una matriz
     * parcial, de cada bloque se piden solo las filas y columnas donde falta algún par.
     */
    private List<Bloque> bloques(int n, MatrizRuteo parcial) {
        List<Bloque> bloques = new ArrayList<>();
        for (int i = 0; i < n; i += tamanoBloque) {
            for (int j = 0; j < n; j += tamanoBloque) {
                int[] filas = IntStream.range(i, Math.min(i + tamanoBloque, n)).toArray();
                int[] columnas = IntStream.range(j, Math.min(j + tamanoBloque, n)).toArray();
                if (parcial != null) {
                    int[] todas = filas;
                    int[] destinos = columnas;
                    filas = Arrays.stream(todas)
                            .filter(f -> Arrays.stream(destinos).anyMatch(c -> !parcial.hayRuta(f, c))).toArray();
                    columnas = Arrays.stream(destinos)
                            .filter(c -> Arrays.stream(todas).anyMatch(f -> !parcial.hayRuta(f, c))).toArray();
                    if (filas.length == 0) continue;
                }
                bloques.add(new Bloque(filas, columnas));
            }
        }
        return bloques;
    }

    private void resolver(List<Coordenada> puntos, List<Bloque> bloques, double[][] distancias, long[][] tiempos,
                          Rechazos rechazos) throws IOException {
        if (bloques.size() <= 1 || simultaneos == 1) {
            for (Bloque b : bloques) resolver(puntos, b, distancias, tiempos, rechazos);
            return;
        }
        ExecutorService hilos = Executors.newFixedThreadPool(Math.min(simultaneos, bloques.size()),
                Thread.ofVirtual().factory());
        try {
            ExecutorCompletionService<Void> pedidos = new ExecutorCompletionService<>(hilos);
            for (Bloque b : bloques) {
                pedidos.submit(() -> {
                    // Cada bloque escribe celdas distintas.
                    resolver(puntos, b, distancias, tiempos, rechazos);
                    return null;
                });
            }
            for (int i = 0; i < bloques.size(); i++) pedidos.take().get();
        } catch (ExecutionException e) {
            // Con un bloque fallido la matriz no sirve: se cancela el resto.
            if (e.getCause() instanceof IOException io) throw io;
            if (e.getCause() instanceof RuntimeException re) throw re;
            throw new IOException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Calculo de la matriz interrumpido", e);
        } finally {
            hilos.shutdownNow();
        }
    }

    private void resolver(List<Coordenada> puntos, Bloque bloque, double[][] distancias, long[][] tiempos,
                          Rechazos rechazos) throws IOException {
        int[] filas = bloque.filas();
        int[] columnas = bloque.columnas();
        BloqueMatriz b;
        Semaphore fila = puntos.size() <= tamanoBloque ? turnosChicas : turnos;
        try {
            fila.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Calculo de la matriz interrumpido", e);
        }
        try {
            b = pedirBloque(elegir(puntos, filas), elegir(puntos, columnas));
        } catch (BloqueRechazadoException e) {
            // Alcanza un par lejano para que rechace todo el bloque: se parte hasta aislarlo.
            rechazos.motivo = e.getMessage();
            b = null;
        } finally {
            fila.release();
        }
        if (b == null) {
            if (filas.length * columnas.length > 1 && rechazos.divisiones.incrementAndGet() <= DIVISIONES_MAXIMAS) {
                for (Bloque mitad : bloque.mitades()) resolver(puntos, mitad, distancias, tiempos, rechazos);
            } else {
                rechazos.pares.addAndGet(filas.length * columnas.length);
            }
            return;
        }
        if (b.tiemposSeg().length != filas.length || b.distanciasM().length != filas.length) {
            throw new IOException("Bloque de matriz con dimensiones inesperadas");
        }
        for (int a = 0; a < filas.length; a++) {
            if (b.tiemposSeg()[a].length != columnas.length || b.distanciasM()[a].length != columnas.length) {
                throw new IOException("Bloque de matriz con dimensiones inesperadas");
            }
            for (int c = 0; c < columnas.length; c++) {
                long t = b.tiemposSeg()[a][c];
                distancias[filas[a]][columnas[c]] = b.distanciasM()[a][c];
                tiempos[filas[a]][columnas[c]] = t < 0 ? t : Math.round(t * multiplicador);
            }
        }
    }

    private static List<Coordenada> elegir(List<Coordenada> puntos, int[] indices) {
        return Arrays.stream(indices).mapToObj(puntos::get).toList();
    }
}
