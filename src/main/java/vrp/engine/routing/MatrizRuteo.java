package vrp.engine.routing;

import java.util.ArrayList;
import java.util.List;

/**
 * @param fuentes proveedores que aportaron los pares; vacía si no se sabe
 */
public record MatrizRuteo(double[][] distanciasM, long[][] tiemposSeg, List<FuenteTiempos> fuentes) {

    public static final long NO_RUTA = -1L;

    public MatrizRuteo {
        fuentes = fuentes == null ? List.of() : List.copyOf(fuentes);
    }

    /** Matriz sin datos de su origen. */
    public MatrizRuteo(double[][] distanciasM, long[][] tiemposSeg) {
        this(distanciasM, tiemposSeg, List.of());
    }

    /** Cantidad de puntos de la matriz. */
    public int tamano() {
        return tiemposSeg.length;
    }

    /** Indica si existe ruta entre dos puntos (tiempo y distancia no negativos). */
    public boolean hayRuta(int desde, int hasta) {
        return tiemposSeg[desde][hasta] >= 0 && distanciasM[desde][hasta] >= 0;
    }

    /** Verdadero si todos los pares tienen ruta. */
    public boolean sinHuecos() {
        for (int i = 0; i < tamano(); i++) {
            for (int j = 0; j < tamano(); j++) {
                if (!hayRuta(i, j)) return false;
            }
        }
        return true;
    }

    /** Rellena los pares sin ruta con los valores de otra matriz. */
    public MatrizRuteo completarCon(MatrizRuteo otra) {
        int n = tamano();
        if (otra == null || otra.tamano() != n) {
            throw new IllegalArgumentException("Las matrices deben tener el mismo tamano");
        }
        double[][] d = new double[n][n];
        long[][] t = new long[n][n];
        long completados = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                MatrizRuteo fuente = hayRuta(i, j) ? this : otra;
                if (fuente == otra && i != j && otra.hayRuta(i, j)) completados++;
                d[i][j] = fuente.distanciasM[i][j];
                t[i][j] = fuente.tiemposSeg[i][j];
            }
        }
        List<FuenteTiempos> todas = new ArrayList<>(fuentes);
        if (completados > 0 && !otra.fuentes.isEmpty()) {
            FuenteTiempos f = otra.fuentes.get(0);
            todas.add(new FuenteTiempos(f.proveedor(), f.multiplicador(), completados));
        }
        return new MatrizRuteo(d, t, todas);
    }
}
