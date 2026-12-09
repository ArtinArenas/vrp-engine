package vrp.engine.solver;

import java.util.ArrayList;
import java.util.List;
import vrp.engine.resultado.ErrorRuta;
import vrp.engine.routing.MatrizRuteo;

public final class ArcosRelevantes {

    /**
     * Tiempo que se asigna a un arco prohibido. Supera el horizonte de la dimensión de tiempo del
     * solver, así que ninguna ruta puede usarlo.
     */
    public static final long TIEMPO_PROHIBIDO = ModeloRuteo.HORIZONTE_SEG + 1;
    /** Distancia que se asigna a un arco prohibido, para que además sea muy caro. */
    public static final double DISTANCIA_PROHIBIDA = 1_000_000_000d;

    private ArcosRelevantes() {
    }

    /** Un arco importa solo si algún vehículo puede recorrerlo: sale de un inicio o cliente y llega a un fin o cliente. */
    public static boolean relevante(ModeloRuteo m, int desde, int hasta) {
        if (desde == hasta) return false;
        return puedeSalir(m, desde) && puedeLlegar(m, hasta);
    }

    /** Lista los pares sin ruta que sí importan para el ruteo. */
    public static List<ErrorRuta> huecos(ModeloRuteo m, MatrizRuteo matriz) {
        List<ErrorRuta> errores = new ArrayList<>();
        for (int i = 0; i < m.nodos(); i++) {
            for (int j = 0; j < m.nodos(); j++) {
                if (relevante(m, i, j) && !matriz.hayRuta(i, j)) {
                    errores.add(new ErrorRuta(m.idsNodo().get(i), m.idsNodo().get(j)));
                }
            }
        }
        return errores;
    }

    /**
     * Prohíbe los arcos relevantes sin ruta que tocan una entrega, en vez de tratarlos como error.
     * El solver nunca los recorre: si una entrega solo es alcanzable por un arco prohibido, la omite
     * y se informa como omisión. Los arcos sin ruta entre inicio y fin de un vehículo no se tocan.
     */
    public static MatrizRuteo prohibirHuecosDeEntregas(ModeloRuteo m, MatrizRuteo matriz) {
        int n = matriz.tamano();
        double[][] d = new double[n][n];
        long[][] t = new long[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                boolean prohibir = !matriz.hayRuta(i, j) && relevante(m, i, j)
                        && (m.esEntrega(i) || m.esEntrega(j));
                d[i][j] = prohibir ? DISTANCIA_PROHIBIDA : matriz.distanciasM()[i][j];
                t[i][j] = prohibir ? TIEMPO_PROHIBIDO : matriz.tiemposSeg()[i][j];
            }
        }
        return new MatrizRuteo(d, t);
    }

    /** Verdadero si el arco fue prohibido por {@link #prohibirHuecosDeEntregas}. */
    public static boolean prohibido(MatrizRuteo matriz, int desde, int hasta) {
        return matriz.tiemposSeg()[desde][hasta] >= TIEMPO_PROHIBIDO;
    }

    /** Rellena con 0 los pares sin ruta que no importan, para que el solver los ignore. */
    public static MatrizRuteo sanear(ModeloRuteo m, MatrizRuteo matriz) {
        int n = matriz.tamano();
        double[][] d = new double[n][n];
        long[][] t = new long[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                boolean usable = matriz.hayRuta(i, j);
                d[i][j] = usable ? matriz.distanciasM()[i][j] : 0;
                t[i][j] = usable ? matriz.tiemposSeg()[i][j] : 0;
            }
        }
        return new MatrizRuteo(d, t);
    }

    /** Un vehículo puede salir de un cliente o de un nodo de inicio. */
    private static boolean puedeSalir(ModeloRuteo m, int nodo) {
        return m.esEntrega(nodo) || contiene(m.inicios(), nodo);
    }

    /** Un vehículo puede llegar a un cliente o a un nodo de fin. */
    private static boolean puedeLlegar(ModeloRuteo m, int nodo) {
        return m.esEntrega(nodo) || contiene(m.fines(), nodo);
    }

    /** Verdadero si el nodo figura en el arreglo. */
    private static boolean contiene(int[] nodos, int nodo) {
        for (int n : nodos) {
            if (n == nodo) return true;
        }
        return false;
    }
}
