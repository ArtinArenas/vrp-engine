package vrp.engine.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MatrizRuteoTest {

    private static MatrizRuteo matriz(double[][] d, long[][] t) {
        return new MatrizRuteo(d, t);
    }

    @Test
    void hayRutaSoloSiTiempoYDistanciaSonValidos() {
        MatrizRuteo m = matriz(
                new double[][]{{0, 100}, {100, -1}},
                new long[][]{{0, 60}, {-1, -1}});
        assertTrue(m.hayRuta(0, 0), "cero es un valor valido");
        assertTrue(m.hayRuta(0, 1));
        assertFalse(m.hayRuta(1, 0), "tiempo -1 significa sin ruta");
        assertFalse(m.hayRuta(1, 1), "distancia -1 significa sin ruta");
    }

    @Test
    void sinHuecosRecorreTodaLaMatriz() {
        assertTrue(MatrizRuteoTest.completa().sinHuecos());
        assertFalse(matriz(new double[][]{{0, -1}, {1, 0}}, new long[][]{{0, 1}, {1, 0}}).sinHuecos());
    }

    @Test
    void completarConRellenaSoloLosParesSinRuta() {
        MatrizRuteo primaria = matriz(new double[][]{{0, -1}, {5, 0}}, new long[][]{{0, -1}, {50, 0}});
        MatrizRuteo respaldo = matriz(new double[][]{{9, 7}, {9, 9}}, new long[][]{{90, 70}, {90, 90}});

        MatrizRuteo resultado = primaria.completarCon(respaldo);

        assertEquals(0, resultado.distanciasM()[0][0], "lo que ya existía no se toca");
        assertEquals(7, resultado.distanciasM()[0][1]);
        assertEquals(70, resultado.tiemposSeg()[0][1]);
        assertEquals(5, resultado.distanciasM()[1][0]);
        assertEquals(50, resultado.tiemposSeg()[1][0]);
    }

    @Test
    void completarConExigeElMismoTamano() {
        assertThrows(IllegalArgumentException.class,
                () -> completa().completarCon(MatrizRuteoTest.matriz(new double[][]{{0}}, new long[][]{{0}})));
        assertThrows(IllegalArgumentException.class, () -> completa().completarCon(null));
    }

    @Test
    void elTamanoSaleDeLaMatrizDeTiempos() {
        assertEquals(3, matriz(new double[3][3], new long[3][3]).tamano());
    }

    private static MatrizRuteo completa() {
        return matriz(new double[][]{{0, 1}, {1, 0}}, new long[][]{{0, 1}, {1, 0}});
    }

    @Test
    void laConstanteSinRutaEsNegativa() {
        assertTrue(MatrizRuteo.NO_RUTA < 0);
    }
}
