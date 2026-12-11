package vrp.engine.solver;

import com.google.ortools.Loader;
import com.google.ortools.constraintsolver.Assignment;
import com.google.ortools.constraintsolver.FirstSolutionStrategy;
import com.google.ortools.constraintsolver.IntVar;
import com.google.ortools.constraintsolver.LocalSearchMetaheuristic;
import com.google.ortools.constraintsolver.RoutingDimension;
import com.google.ortools.constraintsolver.RoutingIndexManager;
import com.google.ortools.constraintsolver.RoutingModel;
import com.google.ortools.constraintsolver.RoutingSearchParameters;
import com.google.ortools.constraintsolver.SearchLimit;
import com.google.ortools.constraintsolver.Solver;
import com.google.ortools.constraintsolver.main;
import com.google.protobuf.Duration;
import java.lang.ref.Reference;
import java.util.ArrayList;
import java.util.List;
import vrp.engine.routing.MatrizRuteo;

/**
 * Solver VRP basado en OR-Tools con soporte para:
 * - Capacidad heterogénea por vehículo
 * - Ventanas horarias en clientes y horario de depósitos
 * - Jornada laboral (horaSalida/horaFin)
 * - Omisión penalizada de clientes
 * - Balanceo opcional de rutas
 * - <b>Múltiples viajes por vehículo (maxViajes)</b>: virtualiza vehículos en copias/turnos
 *   y encadena cada turno con el regreso del anterior más la estadía en depósito.
 */
public final class OrToolsVrpSolver implements VrpSolver {

    private static final String DIM_TIEMPO = "Tiempo";
    private static final String DIM_CAPACIDAD = "Capacidad";
    private static final String DIM_BALANCEO = "Balanceo";
    private static final long CAPACIDAD_BALANCEO = 1_000_000_000_000L;

    /**
     * Espera sin mejora antes de cortar la búsqueda, por entrega del problema. La búsqueda guiada
     * no termina sola: sin este corte corre siempre hasta el límite de tiempo, aunque el mejor
     * resultado aparezca en milisegundos. Con 100 ms por entrega, 2 entregas responden en ~0,3 s y
     * 30 en unos pocos segundos sin perder calidad (medido contra corridas completas de 10 s).
     */
    private static final long ESPERA_POR_ENTREGA_MS = 100;
    private static final long ESPERA_MINIMA_MS = 100;

    /** Resuelve el VRP con OR-Tools: capacidad, ventanas, jornada y omisión penalizada. */
    @Override
    public SolucionVrp resolver(ModeloRuteo modelo, MatrizRuteo matriz, ParametrosSolver parametros) {
        Loader.loadNativeLibraries();

        final int n = modelo.nodos();
        final int nv = modelo.vehiculos().size();
        validar(modelo, matriz);

        final long[][] costo = costos(matriz, parametros);
        final long[][] tiempo = matriz.tiemposSeg();

        // Cada vehículo tiene su nodo de inicio y de fin; pueden ser depósitos distintos.
        RoutingIndexManager manager = new RoutingIndexManager(n, nv, modelo.inicios(), modelo.fines());
        RoutingModel routing = new RoutingModel(manager);

        final int costoCb = routing.registerTransitCallback((long desde, long hasta) ->
                costo[manager.indexToNode(desde)][manager.indexToNode(hasta)]);
        routing.setArcCostEvaluatorOfAllVehicles(costoCb);

        // Tiempo de tránsito: viaje más el servicio en el nodo de origen.
        final int tiempoCb = routing.registerTransitCallback((long desde, long hasta) -> {
            int a = manager.indexToNode(desde);
            int b = manager.indexToNode(hasta);
            return tiempo[a][b] + modelo.servicioSeg()[a];
        });
        routing.addDimension(tiempoCb, ModeloRuteo.HORIZONTE_SEG, ModeloRuteo.HORIZONTE_SEG, false, DIM_TIEMPO);
        RoutingDimension dimTiempo = routing.getMutableDimension(DIM_TIEMPO);

        // Ventana horaria de cada cliente.
        for (int i = modelo.primerNodoEntrega(); i < n; i++) {
            long index = manager.nodeToIndex(i);
            dimTiempo.cumulVar(index).setRange(modelo.desdeSeg()[i], modelo.hastaSeg()[i]);
        }
        restringirHorarios(routing, dimTiempo, modelo, tiempo);

        // Capacidad por vehículo (la flota es heterogénea).
        final int demandaCb = routing.registerUnaryTransitCallback((long desde) ->
                modelo.demanda()[manager.indexToNode(desde)]);
        routing.addDimensionWithVehicleCapacity(demandaCb, 0, modelo.capacidad(), true, DIM_CAPACIDAD);

        // Balanceo opcional: penaliza la diferencia entre la ruta más larga y la más corta.
        if (parametros.coeficienteBalanceo() > 0) {
            routing.addDimension(costoCb, 0, CAPACIDAD_BALANCEO, true, DIM_BALANCEO);
            routing.getMutableDimension(DIM_BALANCEO).setGlobalSpanCostCoefficient(parametros.coeficienteBalanceo());
        }

        // Cada cliente puede omitirse pagando una penalización proporcional a su prioridad.
        for (int i = modelo.primerNodoEntrega(); i < n; i++) {
            routing.addDisjunction(new long[]{manager.nodeToIndex(i)}, modelo.penalizacion()[i]);
        }

        // Solución inicial rápida y mejora por búsqueda local guiada. Termina cuando la mejor
        // solución deja de mejorar o, como tope, al vencer el límite de tiempo.
        RoutingSearchParameters busqueda = main.defaultRoutingSearchParameters()
                .toBuilder()
                .setFirstSolutionStrategy(FirstSolutionStrategy.Value.PATH_CHEAPEST_ARC)
                .setLocalSearchMetaheuristic(LocalSearchMetaheuristic.Value.GUIDED_LOCAL_SEARCH)
                .setTimeLimit(Duration.newBuilder().setSeconds(parametros.tiempoLimiteSeg()).build())
                .build();
        SearchLimit sinMejora = cortarSinMejora(routing, n - modelo.primerNodoEntrega());

        Assignment solucion = routing.solveWithParameters(busqueda);
        // El límite envuelve una lambda que usa el código nativo: debe seguir vivo hasta acá.
        Reference.reachabilityFence(sinMejora);
        // Sin solución factible, todas las entregas se informan como omitidas.
        if (solucion == null) return SolucionVrp.sinSolucion(modelo);

        List<RutaNodos> rutas = new ArrayList<>();
        for (int v = 0; v < nv; v++) {
            List<Integer> nodos = new ArrayList<>();
            long index = solucion.value(routing.nextVar(routing.start(v)));
            while (!routing.isEnd(index)) {
                nodos.add(manager.indexToNode(index));
                index = solucion.value(routing.nextVar(index));
            }
            rutas.add(new RutaNodos(v, nodos));
        }

        // Un cliente omitido es el que queda enlazado consigo mismo.
        List<Integer> omitidos = new ArrayList<>();
        for (int i = modelo.primerNodoEntrega(); i < n; i++) {
            long index = manager.nodeToIndex(i);
            if (solucion.value(routing.nextVar(index)) == index) omitidos.add(i);
        }
        return new SolucionVrp(rutas, omitidos, false);
    }

    /**
     * Corta la búsqueda cuando pasa {@link #ESPERA_POR_ENTREGA_MS} por entrega sin que mejore la
     * mejor solución. Antes de la primera solución no corta: ahí manda solo el límite de tiempo.
     */
    private static SearchLimit cortarSinMejora(RoutingModel routing, int entregas) {
        final long esperaNs = Math.max(ESPERA_MINIMA_MS, ESPERA_POR_ENTREGA_MS * entregas) * 1_000_000L;
        final long[] mejorCosto = {Long.MAX_VALUE};
        final long[] ultimaMejora = {-1L};
        routing.addAtSolutionCallback(() -> {
            long costo = routing.costVar().value();
            if (costo < mejorCosto[0]) {
                mejorCosto[0] = costo;
                ultimaMejora[0] = System.nanoTime();
            }
        });
        SearchLimit limite = routing.solver().makeCustomLimit(() ->
                ultimaMejora[0] >= 0 && System.nanoTime() - ultimaMejora[0] > esperaNs);
        routing.addSearchMonitor(limite);
        return limite;
    }

    /**
     * Horarios de cada vehículo virtual:
     * <ul>
     *   <li>el primer viaje sale a su salida más temprana; los siguientes, no antes de ella;</li>
     *   <li>un vehículo usado no sale después de {@code salidaMaxSeg} ni vuelve después de
     *       {@code limiteSeg}; uno sin entregas no queda atado a esos límites;</li>
     *   <li>un viaje solo se usa si se usó el anterior, y sale recién cuando el anterior volvió
     *       y pasó la estadía en el depósito.</li>
     * </ul>
     */
    private static void restringirHorarios(RoutingModel routing, RoutingDimension dimTiempo, ModeloRuteo modelo,
                                           long[][] tiempo) {
        Solver cp = routing.solver();
        final long h = ModeloRuteo.HORIZONTE_SEG;
        for (int v = 0; v < modelo.vehiculos().size(); v++) {
            IntVar salida = dimTiempo.cumulVar(routing.start(v));
            IntVar regreso = dimTiempo.cumulVar(routing.end(v));
            IntVar usado = routing.activeVehicleVar(v);
            int anterior = modelo.viajeAnterior()[v];

            if (anterior < 0) {
                salida.setRange(modelo.salidaSeg()[v], modelo.salidaSeg()[v]);
            } else {
                salida.setMin(modelo.salidaSeg()[v]);
                IntVar usadoAnterior = routing.activeVehicleVar(anterior);
                IntVar regresoAnterior = dimTiempo.cumulVar(routing.end(anterior));
                // Sin usar el viaje anterior no se usa este.
                cp.addConstraint(cp.makeLessOrEqual(usado, usadoAnterior));
                // salida >= regresoAnterior + estadía, si este viaje se usa.
                cp.addConstraint(cp.makeGreaterOrEqual(salida,
                        cp.makeSum(regresoAnterior, cp.makeProd(usado, modelo.estadiaDepositoSeg(anterior)))));
            }
            // valor <= límite solo si el vehículo se usa: valor + h * usado <= límite + h.
            if (modelo.salidaMaxSeg()[v] != ModeloRuteo.SIN_LIMITE) {
                cp.addConstraint(cp.makeLessOrEqual(
                        cp.makeSum(salida, cp.makeProd(usado, h)), modelo.salidaMaxSeg()[v] + h));
            }
            if (modelo.limiteSeg()[v] != ModeloRuteo.SIN_LIMITE) {
                long limite = modelo.limiteSeg()[v];
                // Como antes: en el primer viaje el límite no baja del regreso directo, por si la
                // salida ya es tardía.
                if (anterior < 0) {
                    long tiempoDirecto = modelo.salidaSeg()[v] + tiempo[modelo.inicios()[v]][modelo.fines()[v]];
                    limite = Math.max(limite, tiempoDirecto);
                }
                cp.addConstraint(cp.makeLessOrEqual(
                        cp.makeSum(regreso, cp.makeProd(usado, h)), limite + h));
            }
        }
    }

    /** Matriz de costo del arco: distancia en metros o tiempo en segundos. */
    private static long[][] costos(MatrizRuteo matriz, ParametrosSolver parametros) {
        int n = matriz.tamano();
        long[][] costo = new long[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                costo[i][j] = parametros.objetivo() == Objetivo.DISTANCIA
                        ? Math.round(matriz.distanciasM()[i][j])
                        : matriz.tiemposSeg()[i][j];
            }
        }
        return costo;
    }

    /** Verifica que la matriz coincida con el modelo y no tenga pares sin ruta. */
    private static void validar(ModeloRuteo modelo, MatrizRuteo matriz) {
        if (matriz.tamano() != modelo.nodos()) {
            throw new IllegalArgumentException("La matriz (" + matriz.tamano()
                    + ") no coincide con los nodos del modelo (" + modelo.nodos() + ")");
        }
        if (!matriz.sinHuecos()) {
            throw new IllegalArgumentException("La matriz contiene pares sin ruta");
        }
    }
}