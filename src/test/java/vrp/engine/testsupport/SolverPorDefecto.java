package vrp.engine.testsupport;

import java.util.ArrayList;
import java.util.List;
import vrp.engine.routing.MatrizRuteo;
import vrp.engine.solver.ModeloRuteo;
import vrp.engine.solver.ParametrosSolver;
import vrp.engine.solver.RutaNodos;
import vrp.engine.solver.SolucionVrp;
import vrp.engine.solver.VrpSolver;

/**
 * Solver de prueba determinista: asigna todas las entregas al primer vehículo, en el orden del
 * modelo. Permite forzar omisiones por id para probar la confirmación.
 */
public final class SolverPorDefecto implements VrpSolver {

    private final List<String> omitir;

    private SolverPorDefecto(List<String> omitir) {
        this.omitir = omitir;
    }

    public static SolverPorDefecto todos() {
        return new SolverPorDefecto(List.of());
    }

    public static SolverPorDefecto omitiendo(String... ids) {
        return new SolverPorDefecto(List.of(ids));
    }

    @Override
    public SolucionVrp resolver(ModeloRuteo modelo, MatrizRuteo matriz, ParametrosSolver parametros) {
        List<RutaNodos> rutas = new ArrayList<>();
        List<Integer> omitidos = new ArrayList<>();
        for (int i = 0; i < modelo.vehiculos().size(); i++) rutas.add(new RutaNodos(i, List.of()));
        List<Integer> primera = new ArrayList<>();
        for (int nodo = modelo.primerNodoEntrega(); nodo < modelo.nodos(); nodo++) {
            if (omitir.contains(modelo.entregaDeNodo(nodo).id())) {
                omitidos.add(nodo);
            } else {
                primera.add(nodo);
            }
        }
        if (!rutas.isEmpty()) rutas.set(0, new RutaNodos(0, List.copyOf(primera)));
        return new SolucionVrp(rutas, omitidos, false);
    }
}
