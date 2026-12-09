package vrp.engine.testsupport;

import java.util.List;
import vrp.engine.model.Coordenada;
import vrp.engine.routing.MatrizRuteo;
import vrp.engine.routing.RoutingMatrixProvider;

/**
 * Matriz de prueba cuyo tamaño se adapta a los puntos pedidos. Útil cuando el número de nodos
 * depende del modelo (por ejemplo, en reoptimización de un solo vehículo).
 */
public final class MatrizUniforme implements RoutingMatrixProvider {

    private final double metros;
    private final long segundos;

    private MatrizUniforme(double metros, long segundos) {
        this.metros = metros;
        this.segundos = segundos;
    }

    public static MatrizUniforme de(double metros, long segundos) {
        return new MatrizUniforme(metros, segundos);
    }

    @Override
    public String nombre() {
        return "uniforme";
    }

    @Override
    public MatrizRuteo calcular(List<Coordenada> puntos) {
        return MatrizFija.uniforme(puntos.size(), metros, segundos).calcular(puntos);
    }
}
