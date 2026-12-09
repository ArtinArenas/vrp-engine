package vrp.engine.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Coordenada;
import vrp.engine.testsupport.MatrizFija;

class MatrixChainTest {

    private static final List<Coordenada> PUNTOS = List.of(
            new Coordenada(-34.6, -58.5), new Coordenada(-34.61, -58.51));

    /** Proveedor que cuenta llamadas y devuelve una matriz o falla. */
    private static final class Proveedor implements RoutingMatrixProvider {

        private final String nombre;
        private final MatrizRuteo matriz;
        private final String error;
        private int llamadas;

        Proveedor(String nombre, MatrizRuteo matriz, String error) {
            this.nombre = nombre;
            this.matriz = matriz;
            this.error = error;
        }

        @Override
        public String nombre() {
            return nombre;
        }

        @Override
        public MatrizRuteo calcular(List<Coordenada> puntos) {
            llamadas++;
            if (error != null) throw new RoutingException(error);
            return matriz;
        }
    }

    private static MatrizRuteo conHueco() {
        return new MatrizRuteo(new double[][]{{0, -1}, {10, 0}}, new long[][]{{0, -1}, {60, 0}});
    }

    private static MatrizRuteo completa(double valor) {
        return new MatrizRuteo(new double[][]{{0, valor}, {valor, 0}},
                new long[][]{{0, (long) valor}, {(long) valor, 0}});
    }

    @Test
    void devuelveLaPrimeraMatrizCompletaSinConsultarElResto() {
        Proveedor a = new Proveedor("a", completa(1), null);
        Proveedor b = new Proveedor("b", completa(2), null);

        MatrizRuteo resultado = new MatrixChain(List.of(a, b)).calcular(PUNTOS);

        assertEquals(1, a.llamadas);
        assertEquals(0, b.llamadas);
        assertEquals(1, resultado.distanciasM()[0][1]);
    }

    @Test
    void completaLosHuecosConElSiguienteProveedor() {
        Proveedor a = new Proveedor("a", conHueco(), null);
        Proveedor b = new Proveedor("b", completa(7), null);

        MatrizRuteo resultado = new MatrixChain(List.of(a, b)).calcular(PUNTOS);

        assertTrue(resultado.sinHuecos());
        assertEquals(7, resultado.distanciasM()[0][1]);
        assertEquals(10, resultado.distanciasM()[1][0], "lo que trajo el primero se respeta");
    }

    @Test
    void siUnProveedorFallaPasaAlSiguiente() {
        Proveedor a = new Proveedor("a", null, "servicio caido");
        Proveedor b = new Proveedor("b", completa(3), null);

        MatrizRuteo resultado = new MatrixChain(List.of(a, b)).calcular(PUNTOS);

        assertEquals(1, a.llamadas);
        assertEquals(3, resultado.distanciasM()[0][1]);
    }

    @Test
    void siTodosFallaInformaTodosLosMotivos() {
        Proveedor a = new Proveedor("a", null, "timeout");
        Proveedor b = new Proveedor("b", null, "http 500");

        RoutingException error = assertThrows(RoutingException.class,
                () -> new MatrixChain(List.of(a, b)).calcular(PUNTOS));

        assertTrue(error.getMessage().contains("timeout"));
        assertTrue(error.getMessage().contains("http 500"));
    }

    @Test
    void unaMatrizDeTamanoIncorrectoSeDescarta() {
        Proveedor roto = new Proveedor("roto", new MatrizRuteo(new double[1][1], new long[1][1]), null);
        Proveedor bueno = new Proveedor("bueno", completa(5), null);

        MatrizRuteo resultado = new MatrixChain(List.of(roto, bueno)).calcular(PUNTOS);

        assertEquals(5, resultado.distanciasM()[0][1]);
    }

    @Test
    void siNadieRespondeFalla() {
        RoutingException error = assertThrows(RoutingException.class,
                () -> new MatrixChain(List.of()).calcular(PUNTOS));
        assertTrue(error.getMessage().contains("Ningun proveedor"));
    }

    @Test
    void unaSolaMatrizConHuecosSeDevuelveTalCual() {
        MatrizFija proveedor = MatrizFija.de(conHueco());
        MatrizRuteo resultado = new MatrixChain(List.of(proveedor)).calcular(PUNTOS);
        assertEquals(-1, resultado.distanciasM()[0][1], "no se inventan datos");
        assertEquals(-1, resultado.tiemposSeg()[0][1]);
    }

    @Test
    void nombraLaCadena() {
        assertEquals("cadena", new MatrixChain(new ArrayList<>()).nombre());
    }
}
