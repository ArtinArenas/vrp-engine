package vrp.engine.solver;

import com.google.ortools.Loader;
import com.google.ortools.constraintsolver.Assignment;
import com.google.ortools.constraintsolver.FirstSolutionStrategy;
import com.google.ortools.constraintsolver.IntervalVar;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import vrp.engine.routing.MatrizRuteo;

/**
 * Solver VRP basado en OR-Tools con soporte para:
 * - Capacidad heterogénea por vehículo
 * - Ventanas horarias en clientes y horario de depósitos
 * - Jornada laboral (horaSalida/horaFin)
 * - Omisión penalizada de clientes
 * - Balanceo opcional de rutas
 * - Compatibilidad vehículo / entrega (requisitos como CONGELADO), solo si alguna entrega los tiene
 * - Clases de carga incompatibles (TOXICO y ALIMENTO) que no comparten viaje, solo si el problema
 *   declara incompatibilidades
 * - <b>Múltiples viajes por vehículo (maxViajes)</b>: virtualiza vehículos en copias/turnos
 *   y encadena cada turno con el regreso del anterior más la estadía en depósito.
 */
public final class OrToolsVrpSolver implements VrpSolver {

    private static final String DIM_TIEMPO = "Tiempo";
    private static final String DIM_CAPACIDAD = "Capacidad";
    private static final String DIM_PESO = "Peso";
    private static final String DIM_VOLUMEN = "Volumen";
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
        aplicarCostoPorSalida(routing, modelo, parametros);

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

        // Peso y volumen: solo si alguna entrega los informa y algún vehículo tiene límite. Si no,
        // el modelo queda igual que antes de existir estas medidas.
        agregarMedida(routing, manager, modelo, DIM_PESO, modelo::pesoG, modelo::pesoMaxG);
        agregarMedida(routing, manager, modelo, DIM_VOLUMEN, modelo::volumenCm3, modelo::volumenMaxCm3);

        // Pausa del chofer a hora fija: corta la ruta entre paradas, nunca durante una entrega.
        agregarPausas(routing, manager, modelo, dimTiempo);

        // Balanceo opcional: penaliza la diferencia entre la ruta más larga y la más corta.
        if (parametros.coeficienteBalanceo() > 0) {
            routing.addDimension(costoCb, 0, CAPACIDAD_BALANCEO, true, DIM_BALANCEO);
            routing.getMutableDimension(DIM_BALANCEO).setGlobalSpanCostCoefficient(parametros.coeficienteBalanceo());
        }

        // Cada cliente puede omitirse pagando una penalización proporcional a su prioridad.
        for (int i = modelo.primerNodoEntrega(); i < n; i++) {
            routing.addDisjunction(new long[]{manager.nodeToIndex(i)}, modelo.penalizacion()[i]);
        }
        restringirCompatibilidad(routing, manager, modelo);
        separarIncompatibles(routing, manager, modelo);

        // Solución inicial por inserción paralela y mejora por búsqueda local guiada. Termina cuando
        // la mejor solución deja de mejorar o, como tope, al vencer el límite de tiempo.
        // No usar PATH_CHEAPEST_ARC: con varios viajes por vehículo no ve que el viaje siguiente
        // sale recién cuando vuelve el anterior y, con la jornada justa, no encuentra solución.
        RoutingSearchParameters busqueda = main.defaultRoutingSearchParameters()
                .toBuilder()
                .setFirstSolutionStrategy(FirstSolutionStrategy.Value.PARALLEL_CHEAPEST_INSERTION)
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

    /** Costo de que salga el vehículo más grande de la flota: 5 km, o 10 minutos si se optimiza por tiempo. */
    static final long COSTO_SALIDA_DISTANCIA_M = 5_000L;
    static final long COSTO_SALIDA_TIEMPO_SEG = 600L;

    /**
     * Cada salida (cada viaje) de un vehículo tiene un costo fijo, de la mitad al total de
     * {@link #COSTO_SALIDA_DISTANCIA_M} según su tamaño. Sin esto el solver solo mira los kilómetros:
     * puede sacar un vehículo más para ahorrar unos metros, o usar el grande cuando alcanza el chico.
     * Con esto prefiere menos salidas y, si da igual, el vehículo más chico que alcanza. No se carga
     * ningún dato: el tamaño sale de la capacidad, el peso y el volumen máximos.
     */
    static void aplicarCostoPorSalida(RoutingModel routing, ModeloRuteo modelo, ParametrosSolver parametros) {
        long base = parametros.objetivo() == Objetivo.TIEMPO ? COSTO_SALIDA_TIEMPO_SEG : COSTO_SALIDA_DISTANCIA_M;
        for (int v = 0; v < modelo.vehiculos().size(); v++) {
            routing.setFixedCostOfVehicle(costoPorSalida(modelo, v, base), v);
        }
    }

    /** Costo fijo de una salida del vehículo virtual: de base/2 (el más chico posible) a base (el más grande). */
    static long costoPorSalida(ModeloRuteo modelo, int vehiculo, long base) {
        return Math.round(base * (0.5 + 0.5 * tamanoRelativo(modelo, vehiculo)));
    }

    /**
     * Tamaño del vehículo respecto del mayor de la flota, entre 0 y 1: el mayor cociente entre su
     * capacidad y la mayor de la flota, en unidades, peso y volumen (estas dos solo si tiene límite).
     */
    static double tamanoRelativo(ModeloRuteo modelo, int vehiculo) {
        long maxUnidades = 0;
        long maxPeso = 0;
        long maxVolumen = 0;
        for (int v = 0; v < modelo.vehiculos().size(); v++) {
            maxUnidades = Math.max(maxUnidades, modelo.capacidad()[v]);
            maxPeso = Math.max(maxPeso, modelo.pesoMaxG(v));
            maxVolumen = Math.max(maxVolumen, modelo.volumenMaxCm3(v));
        }
        double tamano = maxUnidades > 0 ? (double) modelo.capacidad()[vehiculo] / maxUnidades : 1.0;
        long peso = modelo.pesoMaxG(vehiculo);
        if (peso != ModeloRuteo.SIN_LIMITE && maxPeso > 0) tamano = Math.max(tamano, (double) peso / maxPeso);
        long volumen = modelo.volumenMaxCm3(vehiculo);
        if (volumen != ModeloRuteo.SIN_LIMITE && maxVolumen > 0) tamano = Math.max(tamano, (double) volumen / maxVolumen);
        return Math.min(1.0, tamano);
    }

    /**
     * Agrega una medida de capacidad (peso o volumen). Un vehículo sin límite recibe como capacidad
     * la suma de todas las entregas, que nunca puede superar.
     */
    private static void agregarMedida(RoutingModel routing, RoutingIndexManager manager, ModeloRuteo modelo,
                                      String nombre, java.util.function.IntToLongFunction cargaNodo,
                                      java.util.function.IntToLongFunction limiteVehiculo) {
        final int n = modelo.nodos();
        final int nv = modelo.vehiculos().size();
        final long[] carga = new long[n];
        long total = 0;
        for (int i = modelo.primerNodoEntrega(); i < n; i++) {
            carga[i] = cargaNodo.applyAsLong(i);
            total += carga[i];
        }
        long[] limites = new long[nv];
        boolean conLimite = false;
        for (int v = 0; v < nv; v++) {
            limites[v] = limiteVehiculo.applyAsLong(v);
            if (limites[v] != ModeloRuteo.SIN_LIMITE) conLimite = true;
        }
        if (total == 0 || !conLimite) return;
        for (int v = 0; v < nv; v++) {
            if (limites[v] == ModeloRuteo.SIN_LIMITE) limites[v] = total;
        }
        final int cb = routing.registerUnaryTransitCallback((long desde) -> carga[manager.indexToNode(desde)]);
        routing.addDimensionWithVehicleCapacity(cb, 0, limites, true, nombre);
    }

    /**
     * Agrega la pausa de cada vehículo virtual que la tenga, como intervalo fijo de la dimensión de
     * tiempo. Si el viaje termina antes o sale después de la pausa, no lo afecta; si está en marcha,
     * la pausa ocupa el tiempo de un tramo o de una espera, nunca el servicio de una entrega.
     */
    private static void agregarPausas(RoutingModel routing, RoutingIndexManager manager, ModeloRuteo modelo,
                                      RoutingDimension dimTiempo) {
        long[] servicioPorIndice = null;
        for (int v = 0; v < modelo.vehiculos().size(); v++) {
            long[] pausa = modelo.pausaSeg(v);
            if (pausa == null) continue;
            if (servicioPorIndice == null) {
                servicioPorIndice = new long[(int) routing.size()];
                for (int index = 0; index < servicioPorIndice.length; index++) {
                    servicioPorIndice[index] = modelo.servicioSeg()[manager.indexToNode(index)];
                }
            }
            IntervalVar intervalo = routing.solver().makeFixedInterval(pausa[0], pausa[1] - pausa[0], "pausa-" + v);
            dimTiempo.setBreakIntervalsOfVehicle(new IntervalVar[]{intervalo}, v, servicioPorIndice);
        }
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
                // salida >= regresoAnterior + estadía, solo si este viaje se usa:
                // salida + h >= regresoAnterior + usado * (estadía + h). Un viaje sin usar queda libre
                // para salir a su hora mínima y volver directo dentro del límite de regreso.
                cp.addConstraint(cp.makeGreaterOrEqual(cp.makeSum(salida, h),
                        cp.makeSum(regresoAnterior, cp.makeProd(usado, modelo.estadiaDepositoSeg(anterior) + h))));
            }
            // Salida <= cierre del depósito solo si el vehículo se usa: salida + h * usado <= cierre + h.
            if (modelo.salidaMaxSeg()[v] != ModeloRuteo.SIN_LIMITE) {
                cp.addConstraint(cp.makeLessOrEqual(
                        cp.makeSum(salida, cp.makeProd(usado, h)), modelo.salidaMaxSeg()[v] + h));
            }
            if (modelo.limiteSeg()[v] != ModeloRuteo.SIN_LIMITE) {
                long limite = modelo.limiteSeg()[v];
                long regresoDirecto = modelo.salidaSeg()[v] + tiempo[modelo.inicios()[v]][modelo.fines()[v]];
                // Como antes: en el primer viaje el límite no baja del regreso directo, por si la
                // salida ya es tardía.
                if (anterior < 0) limite = Math.max(limite, regresoDirecto);
                if (regresoDirecto <= limite) {
                    // Un viaje sin entregas siempre puede volver directo a tiempo, así que el límite va
                    // como tope del regreso. La heurística inicial de OR-Tools ve este tope y deja de
                    // cargar un vehículo cuando ya no entra en la jornada; con la restricción
                    // condicional de abajo no lo ve y, con muchas entregas, no encontraba solución.
                    regreso.setMax(limite);
                } else {
                    // Caso borde (viaje siguiente que ni vacío vuelve a tiempo): el límite aplica solo
                    // si se usa. regreso + h * usado <= límite + h.
                    cp.addConstraint(cp.makeLessOrEqual(
                            cp.makeSum(regreso, cp.makeProd(usado, h)), limite + h));
                }
            }
        }
    }

    /**
     * Cada entrega con requisitos solo puede ir en un vehículo que los cumpla. Las entregas sin
     * requisitos no se tocan, así que un problema sin requisitos arma exactamente el mismo modelo
     * que antes. El valor -1 (sin vehículo) nunca se quita: si ningún vehículo sirve, la
     * entrega se omite pagando su penalización en lugar de dejar el problema sin solución.
     */
    private static void restringirCompatibilidad(RoutingModel routing, RoutingIndexManager manager,
                                                 ModeloRuteo modelo) {
        for (int i = modelo.primerNodoEntrega(); i < modelo.nodos(); i++) {
            if (modelo.entregaDeNodo(i).requisitos().isEmpty()) continue;
            List<Long> prohibidos = new ArrayList<>();
            for (int v = 0; v < modelo.vehiculos().size(); v++) {
                if (!modelo.puedeLlevar(v, i)) prohibidos.add((long) v);
            }
            if (prohibidos.isEmpty()) continue;
            routing.vehicleVar(manager.nodeToIndex(i))
                    .removeValues(prohibidos.stream().mapToLong(Long::longValue).toArray());
        }
    }

    /**
     * Las entregas con clases incompatibles (TOXICO y ALIMENTO) no comparten viaje. Cada vehículo
     * virtual es un viaje, así que un mismo camión puede llevarlas en viajes distintos, descargando
     * en el medio.
     *
     * <p>Usa los tipos de visita de OR-Tools: cada combinación distinta de clases que aparece en un
     * par incompatible es un tipo, y dos tipos son incompatibles si alguna clase de uno choca con
     * alguna del otro. Las entregas sin clases en conflicto no reciben tipo. Sin incompatibilidades
     * el modelo queda igual que antes.
     */
    private static void separarIncompatibles(RoutingModel routing, RoutingIndexManager manager,
                                             ModeloRuteo modelo) {
        if (modelo.incompatibilidades().isEmpty()) return;
        Map<Set<String>, Integer> tipos = new LinkedHashMap<>();
        for (int i = modelo.primerNodoEntrega(); i < modelo.nodos(); i++) {
            Set<String> clases = modelo.entregaDeNodo(i).clases();
            boolean enConflicto = modelo.incompatibilidades().stream().anyMatch(x -> x.involucra(clases));
            if (!enConflicto) continue;
            int tipo = tipos.computeIfAbsent(clases, c -> tipos.size());
            routing.setVisitType(manager.nodeToIndex(i), tipo, RoutingModel.TYPE_ADDED_TO_VEHICLE);
        }
        List<Set<String>> combinaciones = new ArrayList<>(tipos.keySet());
        for (int a = 0; a < combinaciones.size(); a++) {
            for (int b = a + 1; b < combinaciones.size(); b++) {
                Set<String> x = combinaciones.get(a);
                Set<String> y = combinaciones.get(b);
                if (modelo.incompatibilidades().stream().anyMatch(inc -> inc.separa(x, y))) {
                    routing.addHardTypeIncompatibility(a, b);
                }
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