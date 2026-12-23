package vrp.engine.routing;

import java.util.List;
import vrp.engine.model.Coordenada;

public interface RoutingMatrixProvider {

    /** Nombre del proveedor, para informar errores. */
    String nombre();

    /** Calcula distancias y tiempos entre todos los pares de puntos. */
    MatrizRuteo calcular(List<Coordenada> puntos);

    /** Completa los pares sin ruta de una matriz parcial; los que ya tienen ruta no cambian. */
    default MatrizRuteo completar(List<Coordenada> puntos, MatrizRuteo parcial) {
        return parcial.completarCon(calcular(puntos));
    }
}
