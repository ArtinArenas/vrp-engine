package vrp.engine.testsupport;

import java.util.List;
import vrp.engine.model.Coordenada;
import vrp.engine.routing.FuenteTiempos;
import vrp.engine.routing.MatrizRuteo;
import vrp.engine.routing.RoutingMatrixProvider;

/** Matriz de ruteo armada a mano para tests deterministas. */
public final class MatrizFija implements RoutingMatrixProvider {

    private final double[][] distancias;
    private final long[][] tiempos;
    private final List<FuenteTiempos> fuentes;

    public MatrizFija(double[][] distancias, long[][] tiempos) {
        this(distancias, tiempos, List.of());
    }

    private MatrizFija(double[][] distancias, long[][] tiempos, List<FuenteTiempos> fuentes) {
        this.distancias = distancias;
        this.tiempos = tiempos;
        this.fuentes = fuentes;
    }

    /** Matriz n×n con todos los pares al mismo costo y diagonal en cero. */
    public static MatrizFija uniforme(int n, double metros, long segundos) {
        double[][] d = new double[n][n];
        long[][] t = new long[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                d[i][j] = i == j ? 0 : metros;
                t[i][j] = i == j ? 0 : segundos;
            }
        }
        return new MatrizFija(d, t);
    }

    /** Devuelve la matriz indicada sin importar los puntos pedidos. */
    public static MatrizFija de(MatrizRuteo matriz) {
        return new MatrizFija(matriz.distanciasM(), matriz.tiemposSeg(), matriz.fuentes());
    }

    @Override
    public String nombre() {
        return "fija";
    }

    @Override
    public MatrizRuteo calcular(List<Coordenada> puntos) {
        return new MatrizRuteo(distancias, tiempos, fuentes);
    }
}
