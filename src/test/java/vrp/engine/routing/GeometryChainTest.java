package vrp.engine.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Coordenada;
import vrp.engine.testsupport.GeometriaFija;

class GeometryChainTest {

    private static final List<Coordenada> TRES_PUNTOS = List.of(
            new Coordenada(-34.60, -58.50),
            new Coordenada(-34.61, -58.51),
            new Coordenada(-34.62, -58.52));

    /** Proveedor que devuelve los tramos indicados y cuenta llamadas. */
    private static final class Proveedor implements RouteGeometryProvider {

        private final List<String> tramos;
        private final String error;
        private int llamadas;

        Proveedor(List<String> tramos, String error) {
            this.tramos = tramos;
            this.error = error;
        }

        @Override
        public String nombre() {
            return "p" + llamadas;
        }

        @Override
        public List<String> tramos(List<Coordenada> puntosEnOrden) {
            llamadas++;
            if (error != null) throw new RoutingException(error);
            return tramos;
        }
    }

    @Test
    void usaElPrimerProveedorQueDevuelveTodosLosTramos() {
        Proveedor a = new Proveedor(List.of("a", "b"), null);
        Proveedor b = new Proveedor(List.of("c", "d"), null);

        List<String> tramos = new GeometryChain(List.of(a, b)).tramos(TRES_PUNTOS);

        assertEquals(List.of("a", "b"), tramos);
        assertEquals(0, b.llamadas);
    }

    @Test
    void siDevuelveMenosTramosPasaAlSiguiente() {
        Proveedor incompleto = new Proveedor(List.of("a"), null);
        Proveedor completo = new Proveedor(List.of("b", "c"), null);

        assertEquals(List.of("b", "c"),
                new GeometryChain(List.of(incompleto, completo)).tramos(TRES_PUNTOS));
    }

    @Test
    void siUnProveedorFallaPasaAlSiguiente() {
        Proveedor roto = new Proveedor(null, "sin servicio");
        Proveedor bueno = new Proveedor(List.of("b", "c"), null);

        assertEquals(List.of("b", "c"), new GeometryChain(List.of(roto, bueno)).tramos(TRES_PUNTOS));
    }

    @Test
    void siTodosFallanLanzaRoutingException() {
        RoutingException error = assertThrows(RoutingException.class,
                () -> new GeometryChain(List.of(GeometriaFija.queFalla("caido"))).tramos(TRES_PUNTOS));
        assertTrue(error.getMessage().contains("caido"));
    }

    @Test
    void conMenosDeDosPuntosNoHayTramos() {
        assertEquals(List.of(), new GeometryChain(List.of(GeometriaFija.correcta()))
                .tramos(List.of(new Coordenada(-34.6, -58.5))));
    }

    @Test
    void nombraLaCadena() {
        assertEquals("cadena", new GeometryChain(List.of()).nombre());
    }
}
