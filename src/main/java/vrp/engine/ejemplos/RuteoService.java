package vrp.engine.ejemplos;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import vrp.engine.config.ConfiguracionMotor;
import vrp.engine.model.Coordenada;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.plan.PlanDeRuteo;
import vrp.engine.resultado.ErrorLectura;
import vrp.engine.resultado.ErrorRuta;
import vrp.engine.resultado.PlanGenerado;
import vrp.engine.resultado.ProblemaInvalido;
import vrp.engine.resultado.ProveedorNoDisponible;
import vrp.engine.resultado.ResultadoFase2;
import vrp.engine.resultado.RutaImposible;
import vrp.engine.service.VrpEngine;

/**
 * Capa de aplicación lista para inyectar en una API (Spring, Quarkus, etc.).
 * <p>
 * El motor VRP es una función pura: recibe un problema ya geocodificado, calcula rutas y
 * devuelve un plan (o un error tipado). Este servicio no persiste nada, no guarda historial y
 * no conoce la base de datos: solo traduce entre el contrato HTTP y {@link VrpEngine}.
 * <p>
 * Ejemplo de uso:
 * <pre>{@code
 * RuteoService servicio = RuteoService.desdeArchivo(Path.of("vrp.properties"));
 * RuteoService.RespuestaRuteo respuesta = servicio.planificar(
 *         new RuteoService.SolicitudRuteo(fecha, depositos, entregas, vehiculos));
 *
 * if (respuesta.exitoso()) {
 *     PlanDeRuteo plan = respuesta.plan();
 * }
 * }</pre>
 */
public final class RuteoService {

    private final VrpEngine motor;

    public RuteoService(VrpEngine motor) {
        this.motor = Objects.requireNonNull(motor, "motor no puede ser null");
    }

    /** Crea el servicio leyendo la configuración desde un archivo .properties. */
    public static RuteoService desdeArchivo(Path archivo) throws IOException {
        return new RuteoService(VrpEngine.crear(ConfiguracionMotor.desdeArchivo(archivo)));
    }

    /** Crea el servicio con una configuración ya resuelta. */
    public static RuteoService desdeConfiguracion(ConfiguracionMotor configuracion) {
        return new RuteoService(VrpEngine.crear(configuracion));
    }

    /** Expone el motor subyacente para casos avanzados (tests, lectura de archivos, matrices). */
    public VrpEngine motor() {
        return motor;
    }

    /**
     * Planifica la jornada completa.
     * <p>
     * Nunca lanza una excepción por datos del negocio: los problemas de validación, los pares
     * sin ruta o la caída del proveedor de matriz vuelven como {@link RespuestaRuteo} con
     * {@code exitoso() == false}. Sí propaga {@link IllegalStateException} si el problema no
     * tiene todas las coordenadas (hay que geocodificarlo antes).
     */
    public RespuestaRuteo planificar(SolicitudRuteo solicitud) {
        Objects.requireNonNull(solicitud, "solicitud no puede ser null");
        ResultadoFase2 resultado = motor.planificar(
                solicitud.aProblema(),
                solicitud.posiciones(),
                solicitud.ahoraSeg(),
                solicitud.version(),
                solicitud.permitirPuntosDesconectados());
        return RespuestaRuteo.de(resultado);
    }

    /** Acepta explícitamente las omisiones de un plan y lo deja en estado CONFIRMADO. */
    public PlanDeRuteo confirmar(PlanDeRuteo plan, Set<String> omisionesAceptadas) {
        Objects.requireNonNull(plan, "plan no puede ser null");
        return motor.confirmar(plan, omisionesAceptadas == null ? Set.of() : omisionesAceptadas);
    }

    /** Serializa el plan al JSON que devuelve la API (horas como {@code HH:mm}). */
    public String aJson(PlanDeRuteo plan) {
        Objects.requireNonNull(plan, "plan no puede ser null");
        return motor.codificarPlan(plan);
    }

    /**
     * Entrada de una planificación, tal como la recibe la API.
     * <p>
     * {@code fecha}, {@code depositos}, {@code entregas} y {@code vehiculos} son los mismos
     * tipos que se deserializan del JSON del motor, por lo que el controller puede recibirlos
     * directamente. Las listas nulas se normalizan a vacías.
     */
    public record SolicitudRuteo(
            LocalDate fecha,
            List<Deposito> depositos,
            List<Entrega> entregas,
            List<Vehiculo> vehiculos,
            Map<String, Coordenada> posiciones,
            long ahoraSeg,
            int version,
            boolean permitirPuntosDesconectados) {

        public SolicitudRuteo {
            depositos = depositos == null ? List.of() : List.copyOf(depositos);
            entregas = entregas == null ? List.of() : List.copyOf(entregas);
            vehiculos = vehiculos == null ? List.of() : List.copyOf(vehiculos);
            posiciones = posiciones == null ? Map.of() : Map.copyOf(posiciones);
            if (version <= 0) version = 1;
        }

        /** Jornada completa sin posiciones GPS ni reoptimización. */
        public static SolicitudRuteo de(LocalDate fecha, List<Deposito> depositos,
                List<Entrega> entregas, List<Vehiculo> vehiculos) {
            return new SolicitudRuteo(fecha, depositos, entregas, vehiculos, Map.of(), 0L, 1, true);
        }

        /** Problema equivalente para el motor. */
        public ProblemaVRP aProblema() {
            return new ProblemaVRP(fecha, depositos, entregas, vehiculos);
        }
    }

    /**
     * Resultado plano y serializable de una planificación.
     *
     * @param estado   {@code plan_generado}, {@code problema_invalido}, {@code ruta_imposible}
     *                 o {@code proveedor_no_disponible}
     * @param plan     plan calculado; {@code null} si hubo error
     * @param errores  errores de lectura/validación del problema
     * @param pares    pares de nodos sin ruta que impiden planificar
     * @param detalle  mensaje del proveedor de ruteo cuando no está disponible
     */
    public record RespuestaRuteo(
            String estado,
            PlanDeRuteo plan,
            List<ErrorLectura> errores,
            List<ErrorRuta> pares,
            String detalle) {

        public RespuestaRuteo {
            errores = errores == null ? List.of() : List.copyOf(errores);
            pares = pares == null ? List.of() : List.copyOf(pares);
        }

        /** Verdadero si se generó un plan. */
        public boolean exitoso() {
            return plan != null;
        }

        static RespuestaRuteo de(ResultadoFase2 resultado) {
            return switch (resultado) {
                case PlanGenerado generado ->
                        new RespuestaRuteo("plan_generado", generado.plan(), List.of(), List.of(), null);
                case ProblemaInvalido invalido ->
                        new RespuestaRuteo("problema_invalido", null, invalido.errores(), List.of(), null);
                case RutaImposible imposible ->
                        new RespuestaRuteo("ruta_imposible", null, List.of(), imposible.errores(), null);
                case ProveedorNoDisponible noDisponible ->
                        new RespuestaRuteo("proveedor_no_disponible", null, List.of(), List.of(),
                                noDisponible.detalle());
            };
        }
    }
}
