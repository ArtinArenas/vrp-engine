package vrp.engine.solver;

public record ParametrosSolver(
        Objetivo objetivo,
        int tiempoLimiteSeg,
        long penalizacionBase,
        long coeficienteBalanceo,
        boolean permitirPuntosDesconectados) {

    /**
     * {@code tiempoLimiteSeg} es un tope: la búsqueda termina antes si deja de mejorar.
     * Parámetros por defecto: distancia, 40 segundos, penalización de 10 millones, permitir puntos desconectados true.
     */
    public static ParametrosSolver porDefecto() {
        return new ParametrosSolver(Objetivo.DISTANCIA, 40, 10_000_000L, 0L, true);
    }

    public ParametrosSolver conObjetivo(Objetivo nuevo) {
        return new ParametrosSolver(nuevo, tiempoLimiteSeg, penalizacionBase, coeficienteBalanceo,
                permitirPuntosDesconectados);
    }

    public ParametrosSolver conTiempoLimiteSeg(int nuevo) {
        return new ParametrosSolver(objetivo, nuevo, penalizacionBase, coeficienteBalanceo,
                permitirPuntosDesconectados);
    }

    public ParametrosSolver conCoeficienteBalanceo(long nuevo) {
        return new ParametrosSolver(objetivo, tiempoLimiteSeg, penalizacionBase, nuevo,
                permitirPuntosDesconectados);
    }

    public ParametrosSolver conPuntosDesconectados(boolean permitir) {
        return new ParametrosSolver(objetivo, tiempoLimiteSeg, penalizacionBase, coeficienteBalanceo, permitir);
    }
}
