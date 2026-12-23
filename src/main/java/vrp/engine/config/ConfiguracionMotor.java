package vrp.engine.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import vrp.engine.solver.Objetivo;
import vrp.engine.solver.ParametrosSolver;

/**
 * @param ordenProveedores       orden en que se usan los proveedores (valhalla, osrm): el primero es el
 *                               principal y los siguientes completan lo que no pudo calcular. Uno que no
 *                               figura no se usa
 * @param pedidosSimultaneos     pedidos de matriz a la vez que se le hacen a cada proveedor
 * @param multiplicadorValhalla  factor que corrige los tiempos de Valhalla (1 = sin corregir)
 * @param multiplicadorOsrm      factor que corrige los tiempos de OSRM (1 = sin corregir)
 */
public record ConfiguracionMotor(
        String valhallaUrl,
        String osrmUrl,
        String valhallaCosting,
        int tamanoBloqueMatriz,
        int timeoutHttpSeg,
        Objetivo objetivo,
        int tiempoLimiteSolverSeg,
        long penalizacionBase,
        long coeficienteBalanceo,
        boolean permitirPuntosDesconectados,
        List<String> ordenProveedores,
        int pedidosSimultaneos,
        double multiplicadorValhalla,
        double multiplicadorOsrm) {

    public static final String VALHALLA = "valhalla";
    public static final String OSRM = "osrm";
    private static final List<String> ORDEN_POR_DEFECTO = List.of(VALHALLA, OSRM);

    public ConfiguracionMotor {
        ordenProveedores = ordenProveedores == null || ordenProveedores.isEmpty() ? ORDEN_POR_DEFECTO
                : ordenProveedores.stream().map(p -> p.trim().toLowerCase(Locale.ROOT)).distinct().toList();
        for (String p : ordenProveedores) {
            if (!ORDEN_POR_DEFECTO.contains(p)) {
                throw new IllegalArgumentException("Proveedor de ruteo desconocido: '" + p
                        + "'. Los validos son valhalla y osrm");
            }
        }
        validarMultiplicador("Valhalla", multiplicadorValhalla);
        validarMultiplicador("OSRM", multiplicadorOsrm);
    }

    /** Configuración con Valhalla primero, un pedido de matriz por vez y tiempos sin corregir. */
    public ConfiguracionMotor(String valhallaUrl, String osrmUrl, String valhallaCosting, int tamanoBloqueMatriz,
                              int timeoutHttpSeg, Objetivo objetivo, int tiempoLimiteSolverSeg, long penalizacionBase,
                              long coeficienteBalanceo, boolean permitirPuntosDesconectados) {
        this(valhallaUrl, osrmUrl, valhallaCosting, tamanoBloqueMatriz, timeoutHttpSeg, objetivo,
                tiempoLimiteSolverSeg, penalizacionBase, coeficienteBalanceo, permitirPuntosDesconectados,
                ORDEN_POR_DEFECTO, 1, 1.0, 1.0);
    }

    private static void validarMultiplicador(String proveedor, double valor) {
        if (!(valor > 0) || Double.isInfinite(valor)) {
            throw new IllegalArgumentException("El multiplicador de tiempos de " + proveedor
                    + " debe ser mayor a 0: " + valor);
        }
    }

    /** Extrae los parámetros que usa el solver. */
    public ParametrosSolver parametrosSolver() {
        return new ParametrosSolver(objetivo, tiempoLimiteSolverSeg, penalizacionBase, coeficienteBalanceo,
                permitirPuntosDesconectados);
    }

    /** Carga la configuración desde un archivo .properties. */
    public static ConfiguracionMotor desdeArchivo(Path archivo) throws IOException {
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(archivo)) {
            p.load(in);
        }
        return desdeProperties(p);
    }

    /** Arma la configuración con los valores del archivo, variables de entorno y valores por defecto. */
    public static ConfiguracionMotor desdeProperties(Properties p) {
        return new ConfiguracionMotor(
                textoConEnv(p, "Valhalla.url", "VALHALLA_URL", null),
                textoConEnv(p, "OSRM.url", "OSRM_URL", null),
                textoConEnv(p, "Valhalla.costing", "VALHALLA_COSTING", "auto"),
                (int) numeroConEnv(p, "Matriz.tamanoBloque", "MATRIZ_TAMANO_BLOQUE", 50),
                (int) numeroConEnv(p, "Http.timeoutSeg", "HTTP_TIMEOUT_SEG", 30),
                Objetivo.valueOf(textoConEnv(p, "Solver.objetivo", "SOLVER_OBJETIVO", "DISTANCIA").toUpperCase()),
                (int) numeroConEnv(p, "Solver.tiempoLimiteSeg", "SOLVER_TIEMPO_LIMITE", 40),
                numeroConEnv(p, "Solver.penalizacionBase", "SOLVER_PENALIZACION_BASE", 10_000_000L),
                numeroConEnv(p, "Solver.coeficienteBalanceo", "SOLVER_COEFICIENTE_BALANCEO", 0),
                booleanoConEnv(p, "Solver.permitirPuntosDesconectados", "SOLVER_PERMITIR_PUNTOS_DESCONECTADOS", true),
                Arrays.stream(textoConEnv(p, "Ruteo.orden", "RUTEO_ORDEN", "valhalla,osrm").split(",")).toList(),
                (int) numeroConEnv(p, "Matriz.pedidosSimultaneos", "MATRIZ_PEDIDOS_SIMULTANEOS", 4),
                Double.parseDouble(textoConEnv(p, "Valhalla.multiplicadorTiempo", "VALHALLA_MULTIPLICADOR_TIEMPO", "1")),
                Double.parseDouble(textoConEnv(p, "OSRM.multiplicadorTiempo", "OSRM_MULTIPLICADOR_TIEMPO", "1")));
    }

    /** Lee un booleano desde properties, variable de entorno o usa el valor por defecto. */
    private static boolean booleanoConEnv(Properties p, String claveProps, String claveEnv, boolean defecto) {
        String v = p.getProperty(claveProps);
        if (v != null && !v.isBlank()) return Boolean.parseBoolean(v.trim());
        String env = System.getenv(claveEnv);
        if (env != null && !env.isBlank()) return Boolean.parseBoolean(env.trim());
        return defecto;
    }

    /** Lee un texto desde properties, variable de entorno o usa el valor por defecto. */
    private static String textoConEnv(Properties p, String claveProps, String claveEnv, String defecto) {
        String v = p.getProperty(claveProps);
        if (v != null && !v.isBlank()) return v.trim();
        String env = System.getenv(claveEnv);
        if (env != null && !env.isBlank()) return env.trim();
        return defecto;
    }

    /** Lee un número entero desde properties, variable de entorno o usa el valor por defecto. */
    private static long numeroConEnv(Properties p, String claveProps, String claveEnv, long defecto) {
        String v = p.getProperty(claveProps);
        if (v != null && !v.isBlank()) return Long.parseLong(v.trim());
        String env = System.getenv(claveEnv);
        if (env != null && !env.isBlank()) return Long.parseLong(env.trim());
        return defecto;
    }
}