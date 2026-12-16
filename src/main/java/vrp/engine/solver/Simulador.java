package vrp.engine.solver;

import java.util.ArrayList;
import java.util.List;
import vrp.engine.routing.MatrizRuteo;

public final class Simulador {

    /** Un paso de la ruta; {@code duracionSeg} es el tiempo desde la parada anterior, incluida la espera. */
    public record Paso(int nodo, long inicioServicioSeg, double distanciaM, long duracionSeg) {
    }

    public record Resultado(
            List<Paso> pasos,
            long salidaSeg,
            long regresoSeg,
            double distanciaRegresoM,
            long duracionRegresoSeg) {

        /** Distancia de la ruta completa, incluido el regreso. */
        public double distanciaTotalM() {
            double total = distanciaRegresoM;
            for (Paso p : pasos) total += p.distanciaM();
            return total;
        }

        /** Segundos entre la salida y el regreso al depósito. */
        public long duracionTotalSeg() {
            return regresoSeg - salidaSeg;
        }
    }

    private Simulador() {
    }

    /** Recorre la ruta calculando llegada, espera, servicio y regreso de un vehículo. */
    public static Resultado simular(ModeloRuteo modelo, MatrizRuteo matriz, int vehiculo, List<Integer> nodos) {
        return simular(modelo, matriz, vehiculo, nodos, modelo.salidaSeg()[vehiculo]);
    }

    /**
     * Igual que {@link #simular(ModeloRuteo, MatrizRuteo, int, List)}, saliendo a la hora indicada.
     * Si a esa hora llegaria al primer cliente antes de que abra, la salida se demora para llegar
     * justo a la apertura: esperar en la puerta no adelanta nada (desde el primer servicio en
     * adelante los horarios son los mismos) y solo inflaba la duracion de la jornada.
     */
    public static Resultado simular(ModeloRuteo modelo, MatrizRuteo matriz, int vehiculo, List<Integer> nodos,
                                    long salidaSeg) {
        int anterior = modelo.inicios()[vehiculo];
        if (!nodos.isEmpty()) {
            int primero = nodos.getFirst();
            salidaSeg = Math.max(salidaSeg, modelo.desdeSeg()[primero] - matriz.tiemposSeg()[anterior][primero]);
        }
        long t = salidaSeg;
        List<Paso> pasos = new ArrayList<>();

        for (int nodo : nodos) {
            long viaje = matriz.tiemposSeg()[anterior][nodo];
            // Si llega antes de que abra la ventana, espera.
            long inicio = Math.max(t + viaje, modelo.desdeSeg()[nodo]);
            // La duración del tramo incluye la espera, así los tramos suman la duración total.
            pasos.add(new Paso(nodo, inicio, matriz.distanciasM()[anterior][nodo], inicio - t));
            t = inicio + modelo.servicioSeg()[nodo];
            anterior = nodo;
        }

        int fin = modelo.fines()[vehiculo];
        long viajeRegreso = matriz.tiemposSeg()[anterior][fin];
        return new Resultado(pasos, salidaSeg, t + viajeRegreso,
                matriz.distanciasM()[anterior][fin], viajeRegreso);
    }
}
