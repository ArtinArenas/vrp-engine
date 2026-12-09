package vrp.engine.solver;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import vrp.engine.model.Coordenada;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;

/**
 * Construye el modelo numérico para OR-Tools a partir del problema VRP.
 * <p>
 * SOPORTE MULTI-VIAJE: Si un vehículo tiene {@code maxViajes > 1}, se crean
 * copias virtuales del vehículo (una por viaje). Cada copia comparte la misma
 * capacidad y depósitos, pero tiene su propia ventana temporal. Entre viajes
 * consecutivos se incluye el tiempo de estadía en el depósito
 * ({@link Deposito#estadiaMin()}) para carga/descarga.
 */
public final class ModeloBuilder {

    /** Prefijo de los nodos virtuales que representan la posición GPS del chofer. */
    public static final String PREFIJO_POSICION = "P:";

    private ModeloBuilder() {
    }

    /** Traduce el problema a nodos y arreglos numéricos que entiende el solver. */
    public static ModeloRuteo construir(ProblemaVRP problema,
                                        Map<String, Coordenada> posiciones,
                                        Long ahoraSeg,
                                        ParametrosSolver parametros) {
        List<String> ids = new ArrayList<>();
        List<Coordenada> coordenadas = new ArrayList<>();
        Map<String, Integer> nodoDeposito = new HashMap<>();

        // 1. Nodos de depósitos (se crean una sola vez, se referencian desde vehículos virtuales)
        for (Deposito d : problema.depositos()) {
            nodoDeposito.put(d.id(), ids.size());
            ids.add(d.id());
            coordenadas.add(d.coordenada());
        }

        // 2. Nodos de posición del chofer (reoptimización a mitad de jornada).
        //    Se crea un nodo por vehículo con posición reportada; los viajes virtuales de ese
        //    vehículo arrancan desde aquí en lugar de hacerlo desde el depósito.
        Map<String, Integer> nodoPosicion = new HashMap<>();
        if (posiciones != null) {
            for (Vehiculo v : problema.vehiculos()) {
                Coordenada posicion = posiciones.get(v.id());
                if (posicion != null) {
                    nodoPosicion.put(v.id(), ids.size());
                    ids.add(PREFIJO_POSICION + v.id());
                    coordenadas.add(posicion);
                }
            }
        }

        // 3. Expandir vehículos en copias virtuales por viaje
        List<VehiculoVirtual> vehiculosVirtuales = expandirVehiculosVirtuales(
                problema, nodoDeposito, nodoPosicion, posiciones, ahoraSeg);
        int nvVirtual = vehiculosVirtuales.size();

        int[] inicios = new int[nvVirtual];
        int[] fines = new int[nvVirtual];
        long[] salida = new long[nvVirtual];
        long[] limite = new long[nvVirtual];
        long[] capacidad = new long[nvVirtual];

        for (int v = 0; v < nvVirtual; v++) {
            VehiculoVirtual vv = vehiculosVirtuales.get(v);
            inicios[v] = vv.inicio();
            fines[v] = vv.fin();
            salida[v] = vv.salidaSeg();
            limite[v] = vv.limiteSeg();
            capacidad[v] = vv.capacidad();
        }

        // 4. Nodos de entregas (clientes)
        int primerNodoEntrega = ids.size();
        for (Entrega e : problema.entregas()) {
            ids.add(e.id());
            coordenadas.add(e.coordenada());
        }

        int n = ids.size();

        // 5. Arrays por nodo (entregas)
        long[] demanda = new long[n];
        long[] servicio = new long[n];
        long[] desde = new long[n];
        long[] hasta = new long[n];
        long[] penalizacion = new long[n];
        for (int k = 0; k < problema.entregas().size(); k++) {
            Entrega e = problema.entregas().get(k);
            int i = primerNodoEntrega + k;
            demanda[i] = e.demanda();
            servicio[i] = e.servicioMin() * 60L;
            desde[i] = e.ventana() == null ? 0 : e.ventana().desde().toSecondOfDay();
            hasta[i] = e.ventana() == null ? ModeloRuteo.HORIZONTE_SEG : e.ventana().hasta().toSecondOfDay();
            penalizacion[i] = parametros.penalizacionBase() * e.prioridad();
        }

        // 6. Arrays para depósitos y posiciones: ceros (no tienen demanda/servicio/ventana)
        // Los índices 0..primerNodoEntrega-1 ya están en 0 por defecto

        // 7. Array de tiempo de estadía en depósito por vehículo virtual (en segundos)
        long[] estadiaDepositoSeg = new long[nvVirtual];
        for (int v = 0; v < nvVirtual; v++) {
            VehiculoVirtual vv = vehiculosVirtuales.get(v);
            // La estadía solo aplica entre viajes consecutivos (no hay siguiente viaje después del último).
            if (vv.totalViajes() > 1 && vv.numeroViaje() < vv.totalViajes() - 1) {
                estadiaDepositoSeg[v] = vv.estadiaSeg();
            }
        }

        return new ModeloRuteo(
                List.copyOf(ids),
                List.copyOf(coordenadas),
                inicios,
                fines,
                vehiculosVirtuales.stream().map(VehiculoVirtual::vehiculoOriginal).toList(),
                problema.entregas(),
                primerNodoEntrega,
                salida,
                limite,
                capacidad,
                demanda,
                servicio,
                desde,
                hasta,
                penalizacion,
                estadiaDepositoSeg);
    }

    /**
     * Expande cada vehículo físico en una lista de vehículos virtuales (uno por viaje).
     * Cada vehículo virtual tiene su propia ventana temporal calculada dividiendo
     * la jornada total entre el número de viajes, incluyendo el tiempo de estadía
     * en el depósito entre viajes consecutivos.
     */
    private static List<VehiculoVirtual> expandirVehiculosVirtuales(ProblemaVRP problema,
                                                                     Map<String, Integer> nodoDeposito,
                                                                     Map<String, Integer> nodoPosicion,
                                                                     Map<String, Coordenada> posiciones,
                                                                     Long ahoraSeg) {
        List<VehiculoVirtual> resultado = new ArrayList<>();

        for (Vehiculo veh : problema.vehiculos()) {
            Deposito depositoSalida = problema.depositoSalida(veh);
            Deposito depositoLlegada = problema.depositoLlegada(veh);
            int finIdx = nodoDeposito.get(depositoLlegada.id());
            // Si el chofer informó su posición, el viaje arranca en ese nodo; si no, en el depósito.
            int inicioIdx = nodoPosicion.getOrDefault(veh.id(), nodoDeposito.get(depositoSalida.id()));

            int maxViajes = veh.maxViajes();
            if (maxViajes <= 1) {
                // Vehículo normal (un solo viaje)
                resultado.add(crearVirtualUnico(veh, inicioIdx, finIdx, ahoraSeg));
            } else {
                // Multi-viaje: crear maxViajes copias virtuales
                List<VehiculoVirtual> virtuales = crearVirtualesMultiViaje(
                        veh, inicioIdx, finIdx, depositoSalida, depositoLlegada, ahoraSeg, maxViajes);
                resultado.addAll(virtuales);
            }
        }
        return resultado;
    }

    /** Crea un vehículo virtual único (comportamiento original). */
    private static VehiculoVirtual crearVirtualUnico(Vehiculo veh,
                                                     int inicioIdx,
                                                     int finIdx,
                                                     Long ahoraSeg) {
        long salidaSeg = veh.horaSalida().toSecondOfDay();
        if (ahoraSeg != null) salidaSeg = Math.max(salidaSeg, ahoraSeg);
        long limiteSeg = veh.horaFin() == null ? -1 : veh.horaFin().toSecondOfDay();
        return new VehiculoVirtual(veh, inicioIdx, finIdx, salidaSeg, limiteSeg, veh.capacidad(), 0, 1, 0L);
    }

    /**
     * Crea múltiples vehículos virtuales para un vehículo con maxViajes > 1.
     * <p>
     * La jornada total (desde horaSalida hasta horaFin) se comparte entre los viajes. El tiempo
     * de estadía en depósito ({@link Deposito#estadiaMin()}) se usa para escalonar la salida de
     * los viajes siguientes: el viaje {@code k} no puede salir antes de
     * {@code horaSalida + k * estadiaMin}, que es una cota inferior del regreso del viaje anterior
     * más la carga/descarga. El regreso de cada viaje sigue limitado por {@code horaFin}.
     */
    private static List<VehiculoVirtual> crearVirtualesMultiViaje(Vehiculo veh,
                                                                   int inicioIdx,
                                                                   int finIdx,
                                                                   Deposito depositoSalida,
                                                                   Deposito depositoLlegada,
                                                                   Long ahoraSeg,
                                                                   int maxViajes) {
        List<VehiculoVirtual> virtuales = new ArrayList<>();
        long salidaBase = veh.horaSalida().toSecondOfDay();
        if (ahoraSeg != null) salidaBase = Math.max(salidaBase, ahoraSeg);
        long limiteBase = veh.horaFin() == null ? -1 : veh.horaFin().toSecondOfDay();

        // Tiempo de estadía en depósito (en segundos) para carga/descarga entre viajes
        long estadiaSeg = Math.max(depositoSalida.estadiaMin(), depositoLlegada.estadiaMin()) * 60L;

        for (int viaje = 0; viaje < maxViajes; viaje++) {
            long salidaViaje = salidaBase + viaje * estadiaSeg;
            virtuales.add(new VehiculoVirtual(
                    veh, inicioIdx, finIdx, salidaViaje, limiteBase, veh.capacidad(), viaje, maxViajes, estadiaSeg));
        }
        return virtuales;
    }

    /**
     * Representa un vehículo virtual (una copia/turno de un vehículo físico).
     * Para multi-viaje, varios VehiculoVirtual apuntan al mismo Vehiculo original.
     */
    private record VehiculoVirtual(
            Vehiculo vehiculoOriginal,
            int inicio,
            int fin,
            long salidaSeg,
            long limiteSeg,
            long capacidad,
            int numeroViaje,        // 0-indexed: 0 = primer viaje, 1 = segundo, etc.
            int totalViajes,        // maxViajes del vehículo original
            long estadiaSeg         // estadía en depósito antes del viaje siguiente
    ) {
    }
}