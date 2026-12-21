package vrp.engine.solver;

import java.util.List;
import vrp.engine.model.Coordenada;
import vrp.engine.model.Entrega;
import vrp.engine.model.Incompatibilidad;
import vrp.engine.model.Vehiculo;
import vrp.engine.util.Tiempos;

public record ModeloRuteo(
        List<String> idsNodo,
        List<Coordenada> coordenadas,
        int[] inicios,
        int[] fines,
        List<Vehiculo> vehiculos,
        List<Entrega> entregas,
        int primerNodoEntrega,
        long[] salidaSeg,
        long[] salidaMaxSeg,
        long[] limiteSeg,
        long[] capacidad,
        long[] demanda,
        long[] servicioSeg,
        long[] desdeSeg,
        long[] hastaSeg,
        long[] penalizacion,
        long[] estadiaDepositoSeg,
        int[] viajeAnterior,
        List<Incompatibilidad> incompatibilidades) {

    public ModeloRuteo {
        incompatibilidades = incompatibilidades == null ? List.of() : List.copyOf(incompatibilidades);
    }

    /** Modelo sin incompatibilidades entre clases de carga. */
    public ModeloRuteo(List<String> idsNodo, List<Coordenada> coordenadas, int[] inicios, int[] fines,
                       List<Vehiculo> vehiculos, List<Entrega> entregas, int primerNodoEntrega, long[] salidaSeg,
                       long[] salidaMaxSeg, long[] limiteSeg, long[] capacidad, long[] demanda, long[] servicioSeg,
                       long[] desdeSeg, long[] hastaSeg, long[] penalizacion, long[] estadiaDepositoSeg,
                       int[] viajeAnterior) {
        this(idsNodo, coordenadas, inicios, fines, vehiculos, entregas, primerNodoEntrega, salidaSeg, salidaMaxSeg,
                limiteSeg, capacidad, demanda, servicioSeg, desdeSeg, hastaSeg, penalizacion, estadiaDepositoSeg,
                viajeAnterior, List.of());
    }

    public static final long HORIZONTE_SEG = 172_800L;

    /** Valor de {@link #salidaMaxSeg} y {@link #limiteSeg} cuando no hay límite. */
    public static final long SIN_LIMITE = -1L;

    // salidaSeg: salida más temprana de cada vehículo virtual (jornada, hora actual y apertura del depósito).
    // salidaMaxSeg: salida más tardía (cierre del depósito de salida) o SIN_LIMITE.
    // limiteSeg: regreso más tardío (fin de jornada y cierre del depósito de llegada) o SIN_LIMITE.
    // viajeAnterior: vehículo virtual del viaje anterior del mismo vehículo físico, o -1 si es el primero.

    /** Cantidad total de nodos del modelo. */
    public int nodos() {
        return idsNodo.size();
    }

    /** Verdadero si el nodo es un cliente y no un depósito o posición. */
    public boolean esEntrega(int nodo) {
        return nodo >= primerNodoEntrega;
    }

    /** Entrega correspondiente a un nodo cliente. */
    public Entrega entregaDeNodo(int nodo) {
        return entregas.get(nodo - primerNodoEntrega);
    }

    /** Verdadero si el vehículo virtual cumple los requisitos de la entrega del nodo. */
    public boolean puedeLlevar(int vehiculoVirtual, int nodo) {
        return vehiculos.get(vehiculoVirtual).puedeLlevar(entregaDeNodo(nodo));
    }

    /** Verdadero si las entregas de los dos nodos no pueden ir en el mismo viaje. */
    public boolean incompatibles(int nodo, int otro) {
        if (incompatibilidades.isEmpty() || !esEntrega(nodo) || !esEntrega(otro)) return false;
        java.util.Set<String> a = entregaDeNodo(nodo).clases();
        java.util.Set<String> b = entregaDeNodo(otro).clases();
        for (Incompatibilidad i : incompatibilidades) {
            if (i.separa(a, b)) return true;
        }
        return false;
    }

    /** Escala del peso para el solver, que trabaja con enteros: gramos. */
    public static final long ESCALA_PESO = 1_000L;
    /** Escala del volumen para el solver: centímetros cúbicos. */
    public static final long ESCALA_VOLUMEN = 1_000_000L;

    /** Peso de la entrega del nodo en gramos (0 para depósitos y posiciones). */
    public long pesoG(int nodo) {
        return esEntrega(nodo) ? Math.round(entregaDeNodo(nodo).pesoKg() * ESCALA_PESO) : 0L;
    }

    /** Volumen de la entrega del nodo en cm³ (0 para depósitos y posiciones). */
    public long volumenCm3(int nodo) {
        return esEntrega(nodo) ? Math.round(entregaDeNodo(nodo).volumenM3() * ESCALA_VOLUMEN) : 0L;
    }

    /** Peso máximo del vehículo virtual en gramos, o {@link #SIN_LIMITE}. */
    public long pesoMaxG(int vehiculoVirtual) {
        Double kg = vehiculos.get(vehiculoVirtual).pesoMaxKg();
        return kg == null ? SIN_LIMITE : Math.round(kg * ESCALA_PESO);
    }

    /** Volumen máximo del vehículo virtual en cm³, o {@link #SIN_LIMITE}. */
    public long volumenMaxCm3(int vehiculoVirtual) {
        Double m3 = vehiculos.get(vehiculoVirtual).volumenMaxM3();
        return m3 == null ? SIN_LIMITE : Math.round(m3 * ESCALA_VOLUMEN);
    }

    /** Verdadero si la entrega del nodo, sola, entra en el vehículo en unidades, peso y volumen. */
    public boolean entraSola(int vehiculoVirtual, int nodo) {
        return demanda[nodo] <= capacidad[vehiculoVirtual]
                && dentroDe(pesoG(nodo), pesoMaxG(vehiculoVirtual))
                && dentroDe(volumenCm3(nodo), volumenMaxCm3(vehiculoVirtual));
    }

    private static boolean dentroDe(long valor, long limite) {
        return limite == SIN_LIMITE || valor <= limite;
    }

    /**
     * Pausa del vehículo virtual como {desde, hasta} en segundos desde las 00:00 del día del plan, o
     * null si no tiene. Una pausa anterior a la salida de la jornada es del día siguiente (jornada
     * nocturna de 20:00 a 06:00 con pausa a las 02:00).
     */
    public long[] pausaSeg(int vehiculoVirtual) {
        Vehiculo v = vehiculos.get(vehiculoVirtual);
        if (v.pausa() == null || v.pausa().desde() == null || v.pausa().hasta() == null) return null;
        long desde = v.pausa().desde().toSecondOfDay();
        if (v.horaSalida() != null && v.pausa().desde().isBefore(v.horaSalida())) desde += Tiempos.DIA_SEG;
        long duracion = Tiempos.segundosHasta(v.pausa().desde(), v.pausa().hasta()) - v.pausa().desde().toSecondOfDay();
        return new long[]{desde, desde + duracion};
    }

    /** Tiempo de estadía en depósito (segundos) para un vehículo virtual.
     *  Devuelve 0 si no hay estadía configurada o el índice es inválido. */
    public long estadiaDepositoSeg(int vehiculoVirtual) {
        if (estadiaDepositoSeg == null || vehiculoVirtual < 0 || vehiculoVirtual >= estadiaDepositoSeg.length) {
            return 0L;
        }
        return estadiaDepositoSeg[vehiculoVirtual];
    }
}
