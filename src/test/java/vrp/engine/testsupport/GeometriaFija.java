package vrp.engine.testsupport;

import java.util.ArrayList;
import java.util.List;
import vrp.engine.model.Coordenada;
import vrp.engine.routing.RouteGeometryProvider;
import vrp.engine.routing.RoutingException;

/** Proveedor de geometría de prueba: devuelve una polilínea vacía por tramo o falla a pedido. */
public final class GeometriaFija implements RouteGeometryProvider {

    private final String error;
    private final Integer tramosFijos;
    private final String polilinea;

    private GeometriaFija(String error, Integer tramosFijos) {
        this(error, tramosFijos, "");
    }

    private GeometriaFija(String error, Integer tramosFijos, String polilinea) {
        this.error = error;
        this.tramosFijos = tramosFijos;
        this.polilinea = polilinea;
    }

    /** Un tramo por par de puntos, todos con una polilínea truncada que no se puede decodificar. */
    public static GeometriaFija conPolilineaInvalida() {
        return new GeometriaFija(null, null, "_");
    }

    /** Un tramo vacío por cada par de puntos. */
    public static GeometriaFija correcta() {
        return new GeometriaFija(null, null);
    }

    /** Falla con el mensaje indicado. */
    public static GeometriaFija queFalla(String mensaje) {
        return new GeometriaFija(mensaje, null);
    }

    /** Devuelve siempre la cantidad de tramos indicada (aunque no coincida con los puntos). */
    public static GeometriaFija conTramos(int cantidad) {
        return new GeometriaFija(null, cantidad);
    }

    @Override
    public String nombre() {
        return "fija";
    }

    @Override
    public List<String> tramos(List<Coordenada> puntosEnOrden) {
        if (error != null) throw new RoutingException(error);
        int cantidad = tramosFijos != null ? tramosFijos : Math.max(0, puntosEnOrden.size() - 1);
        List<String> salida = new ArrayList<>(cantidad);
        for (int i = 0; i < cantidad; i++) salida.add(polilinea);
        return salida;
    }
}
