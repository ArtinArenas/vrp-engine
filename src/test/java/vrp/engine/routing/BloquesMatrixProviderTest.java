package vrp.engine.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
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
}
