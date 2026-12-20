package vrp.engine.solver;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import vrp.engine.model.Coordenada;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.util.Tiempos;

/**
 * Construye el modelo numérico para OR-Tools a partir del problema VRP.
 * <p>
 * SOPORTE MULTI-VIAJE: Si un vehículo tiene {@code maxViajes > 1}, se crean
 * copias virtuales del vehículo (una por viaje). Cada copia comparte la misma
 * capacidad. Los viajes intermedios vuelven al depósito de salida a cargar y solo el último
 * termina en el depósito de llegada. El solver encadena los viajes: cada uno sale recién cuando
 * volvió el anterior y pasó la estadía en el depósito de salida ({@link Deposito#estadiaMin()}).
 * <p>
 * HORARIO DEL DEPÓSITO: un viaje que sale del depósito no sale antes de que abra ni
 * después de que cierre, y todo regreso debe llegar antes de que cierre el depósito de llegada.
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
        long[] salidaMax = new long[nvVirtual];
        long[] limite = new long[nvVirtual];
        long[] capacidad = new long[nvVirtual];
        int[] viajeAnterior = new int[nvVirtual];

        for (int v = 0; v < nvVirtual; v++) {
            VehiculoVirtual vv = vehiculosVirtuales.get(v);
            inicios[v] = vv.inicio();
            fines[v] = vv.fin();
            salida[v] = vv.salidaSeg();
            salidaMax[v] = vv.salidaMaxSeg();
            limite[v] = vv.limiteSeg();
            capacidad[v] = vv.capacidad();
            // Los viajes de un mismo vehículo se crean consecutivos.
            viajeAnterior[v] = vv.numeroViaje() > 0 ? v - 1 : -1;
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
        long primeraSalida = primeraSalidaJornada(problema);
        for (int k = 0; k < problema.entregas().size(); k++) {
            Entrega e = problema.entregas().get(k);
            int i = primerNodoEntrega + k;
            demanda[i] = e.demanda();
            servicio[i] = e.servicioMin() * 60L;
            if (e.ventana() == null) {
                desde[i] = 0;
                hasta[i] = ModeloRuteo.HORIZONTE_SEG;
            } else {
                // Una ventana que cruza la medianoche (22:00 a 02:00) termina al dia siguiente.
                desde[i] = e.ventana().desde().toSecondOfDay();
                hasta[i] = Tiempos.segundosHasta(e.ventana().desde(), e.ventana().hasta());
                // Una ventana que termina antes de que salga cualquier vehiculo no se puede cumplir
                // ese dia: en un plan nocturno (salida 20:00) "01:00 a 03:00" es la madrugada siguiente.
                if (hasta[i] < Tiempos.DIA_SEG && hasta[i] <= primeraSalida) {
                    desde[i] += Tiempos.DIA_SEG;
                    hasta[i] += Tiempos.DIA_SEG;
                }
            }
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
                salidaMax,
                limite,
                capacidad,
                demanda,
                servicio,
                desde,
                hasta,
                penalizacion,
                estadiaDepositoSeg,
                viajeAnterior);
    }

    /**
     * Expande cada vehículo físico en una lista de vehículos virtuales (uno por viaje).
     * Los viajes de un mismo vehículo quedan consecutivos en la lista.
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
            Integer posicionIdx = nodoPosicion.get(veh.id());
            boolean saleDelDeposito = posicionIdx == null;
            int inicioIdx = saleDelDeposito ? nodoDeposito.get(depositoSalida.id()) : posicionIdx;

            // Salida más temprana: jornada, hora actual y, si sale del depósito, su apertura.
            long salidaBase = veh.horaSalida().toSecondOfDay();
            if (ahoraSeg != null) salidaBase = Math.max(salidaBase, ahoraSeg);
            if (saleDelDeposito) salidaBase = Math.max(salidaBase, apertura(depositoSalida, veh));
            // Salida más tardía: el cierre del depósito, solo si sale de él.
            long salidaMax = saleDelDeposito ? cierre(depositoSalida, veh) : ModeloRuteo.SIN_LIMITE;
            // Regreso más tardío: el menor entre el fin de jornada y el cierre del depósito de llegada.
            long limite = minimoLimite(
                    finJornada(veh), cierre(depositoLlegada, veh));

            int maxViajes = Math.max(1, veh.maxViajes());
            // Estadía en depósito (en segundos) para cargar entre viajes. La carga se hace en el
            // depósito de salida, que es donde terminan los viajes intermedios.
            long estadiaSeg = maxViajes > 1 ? depositoSalida.estadiaMin() * 60L : 0L;

            // Viajes intermedios: vuelven al depósito de salida a cargar. Solo el último termina en
            // el depósito de llegada. Antes todos terminaban en el de llegada y el viaje siguiente
            // arrancaba en el de salida sin contar el traslado entre ambos.
            int salidaIdx = nodoDeposito.get(depositoSalida.id());
            boolean llegadaDistinta = !depositoLlegada.id().equals(depositoSalida.id());
            Vehiculo intermedio = llegadaDistinta
                    ? new Vehiculo(veh.id(), veh.nombre(), veh.capacidad(), veh.horaSalida(), veh.horaFin(),
                            veh.depositoSalidaId(), depositoSalida.id(), veh.maxViajes())
                    : veh;
            long limiteIntermedio = minimoLimite(
                    finJornada(veh), cierre(depositoSalida, veh));
            for (int viaje = 0; viaje < maxViajes; viaje++) {
                boolean ultimo = viaje == maxViajes - 1;
                // Solo el primer viaje puede partir de la posición del chofer; los siguientes salen
                // del depósito, después de cargar.
                boolean primero = viaje == 0;
                int inicio = primero ? inicioIdx : salidaIdx;
                long salidaMaxViaje = primero ? salidaMax : cierre(depositoSalida, veh);
                // El viaje k no sale antes de salidaBase + k * estadía (cota inferior); el solver
                // además lo encadena con el regreso real del viaje anterior.
                resultado.add(new VehiculoVirtual(ultimo ? veh : intermedio, inicio, ultimo ? finIdx : salidaIdx,
                        salidaBase + viaje * estadiaSeg, salidaMaxViaje, ultimo ? limite : limiteIntermedio,
                        veh.capacidad(), viaje, maxViajes, estadiaSeg));
            }
        }
        return resultado;
    }

    /**
     * Apertura del depósito en segundos desde las 00:00. Un depósito nocturno (18:00 a 08:00) ya está
     * abierto desde la noche anterior para un vehículo que sale antes de su cierre de la mañana.
     */
    private static long apertura(Deposito d, Vehiculo veh) {
        if (abiertoDesdeLaNocheAnterior(d, veh)) return 0L;
        return d.ventanaDesde().toSecondOfDay();
    }

    /** Depósito que cruza la medianoche y un vehículo que sale antes de que cierre a la mañana. */
    private static boolean abiertoDesdeLaNocheAnterior(Deposito d, Vehiculo veh) {
        return Tiempos.cruzaMedianoche(d.ventanaDesde(), d.ventanaHasta())
                && veh.horaSalida() != null && veh.horaSalida().isBefore(d.ventanaHasta());
    }

    /** Desde esta hora, el cierre se toma como "sin cierre" (23:59, 23:59:59 y LocalTime.MAX). */
    private static final LocalTime CIERRE_SIN_LIMITE = LocalTime.of(23, 59);

    /**
     * Cierre del depósito en segundos desde las 00:00, o SIN_LIMITE si no tiene horario de cierre.
     * Si cierra antes de abrir (18:00 a 02:00), cierra al día siguiente.
     */
    private static long cierre(Deposito d, Vehiculo veh) {
        // Abre y cierra a la misma hora: abierto todo el día.
        if (d.ventanaDesde().equals(d.ventanaHasta())) return ModeloRuteo.SIN_LIMITE;
        if (abiertoDesdeLaNocheAnterior(d, veh)) return d.ventanaHasta().toSecondOfDay();
        if (Tiempos.cruzaMedianoche(d.ventanaDesde(), d.ventanaHasta())) {
            return Tiempos.segundosHasta(d.ventanaDesde(), d.ventanaHasta());
        }
        return d.ventanaHasta().isBefore(CIERRE_SIN_LIMITE)
                ? d.ventanaHasta().toSecondOfDay()
                : ModeloRuteo.SIN_LIMITE;
    }

    /** Fin de jornada en segundos desde las 00:00; si termina antes de la salida, es del día siguiente. */
    private static long finJornada(Vehiculo veh) {
        if (veh.horaFin() == null) return ModeloRuteo.SIN_LIMITE;
        return Tiempos.segundosHasta(veh.horaSalida(), veh.horaFin());
    }

    /** Salida de jornada más temprana entre todos los vehículos (segundos desde las 00:00). */
    private static long primeraSalidaJornada(ProblemaVRP problema) {
        return problema.vehiculos().stream()
                .filter(v -> v.horaSalida() != null)
                .mapToLong(v -> v.horaSalida().toSecondOfDay())
                .min().orElse(0L);
    }

    /** El menor de dos límites, ignorando los que valen SIN_LIMITE. */
    private static long minimoLimite(long a, long b) {
        if (a == ModeloRuteo.SIN_LIMITE) return b;
        if (b == ModeloRuteo.SIN_LIMITE) return a;
        return Math.min(a, b);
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
            long salidaMaxSeg,
            long limiteSeg,
            long capacidad,
            int numeroViaje,        // 0-indexed: 0 = primer viaje, 1 = segundo, etc.
            int totalViajes,        // maxViajes del vehículo original
            long estadiaSeg         // estadía en depósito antes del viaje siguiente
    ) {
    }
}