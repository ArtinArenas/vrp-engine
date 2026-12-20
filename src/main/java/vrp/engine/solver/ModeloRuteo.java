package vrp.engine.solver;

import java.util.List;
import vrp.engine.model.Coordenada;
import vrp.engine.model.Entrega;
import vrp.engine.model.Vehiculo;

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
        int[] viajeAnterior) {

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

    /** Tiempo de estadía en depósito (segundos) para un vehículo virtual.
     *  Devuelve 0 si no hay estadía configurada o el índice es inválido. */
    public long estadiaDepositoSeg(int vehiculoVirtual) {
        if (estadiaDepositoSeg == null || vehiculoVirtual < 0 || vehiculoVirtual >= estadiaDepositoSeg.length) {
            return 0L;
        }
        return estadiaDepositoSeg[vehiculoVirtual];
    }
}
