package vrp.engine.ejemplos;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import vrp.engine.model.Coordenada;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.PosicionVehiculo;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.model.VentanaHoraria;
import vrp.engine.plan.Parada;
import vrp.engine.plan.PlanDeRuteo;
import vrp.engine.plan.RutaVehiculo;
import vrp.engine.resultado.PlanGenerado;
import vrp.engine.resultado.ResultadoPlanificacion;
import vrp.engine.routing.MatrizRuteo;
import vrp.engine.routing.RouteGeometryProvider;
import vrp.engine.routing.RoutingMatrixProvider;
import vrp.engine.service.CambiosJornada;
import vrp.engine.service.Planificador;
import vrp.engine.service.Reprogramacion;
import vrp.engine.service.VrpEngine;
import vrp.engine.solver.Objetivo;
import vrp.engine.solver.OrToolsVrpSolver;
import vrp.engine.solver.ParametrosSolver;
import vrp.engine.util.Polyline6;

/**
 * Ejemplos ejecutables del motor VRP desde Java, sin servicios externos.
 * <p>
 * Ejecutar con Maven (desde la raíz del proyecto):
 * <pre>
 * mvn -q -o compile -pl vrp-engine
 * mvn -q -o exec:java -pl vrp-engine -Dexec.mainClass=vrp.engine.ejemplos.EjemploUso
 * </pre>
 * o desde el IDE ejecutando {@link #main(String[])}.
 * <p>
 * Para no depender de Valhalla/OSRM, este ejemplo inyecta una matriz de distancias en línea
 * recta (haversine) y una geometría que dibuja cada tramo como una recta. En producción alcanza
 * con {@code RuteoService.desdeArchivo(Path.of("vrp.properties"))} para usar los proveedores HTTP.
 */
public final class EjemploUso {

    private static final LocalDate FECHA = LocalDate.of(2026, 10, 26);

    public static void main(String[] args) {
        VrpEngine motor = motorEnMemoria();
        RuteoService servicio = new RuteoService(motor);

        ProblemaVRP problema = problemaDeEjemplo();
        RuteoService.SolicitudRuteo solicitud = RuteoService.SolicitudRuteo.de(
                problema.fecha(), problema.depositos(), problema.entregas(), problema.vehiculos());

        System.out.println("== 1. Planificacion de la jornada ==");
        RuteoService.RespuestaRuteo respuesta = servicio.planificar(solicitud);
        if (!respuesta.exitoso()) {
            System.out.println("No se pudo planificar: " + respuesta.estado() + " " + respuesta.detalle());
            return;
        }
        PlanDeRuteo plan = respuesta.plan();
        imprimirPlan(plan);

        System.out.println("\n== 2. Plan serializado a JSON (recortado) ==");
        System.out.println(servicio.aJson(plan));

        System.out.println("\n== 3. Reoptimizacion a mitad de jornada ==");
        reoptimizar(motor, plan);
    }

    /** Planifica, imprime rutas y devuelve el plan. */
    private static void imprimirPlan(PlanDeRuteo plan) {
        System.out.println("Estado: " + plan.estado()
                + " | version: " + plan.version()
                + " | distancia: " + Math.round(plan.distanciaTotalM()) + " m"
                + " | duracion: " + plan.duracionTotalSeg() / 60 + " min");

        for (RutaVehiculo ruta : plan.rutas()) {
            System.out.printf("Vehiculo %s: %s -> %s | %d paradas | %.0f m | %d min%n",
                    ruta.vehiculo().id(), ruta.salida().toLocalTime(), ruta.regreso().toLocalTime(),
                    ruta.paradas().size(), ruta.distanciaTotalM(), ruta.duracionTotalSeg() / 60);
            for (Parada parada : ruta.paradas()) {
                System.out.printf("  %d. %-6s ETA %s  (+%.0f m)%n",
                        parada.orden(), parada.entrega().id(), parada.eta().toLocalTime(),
                        parada.distanciaDesdeAnteriorM());
            }
        }
        plan.omisiones().forEach(o -> System.out.println("Omitida " + o.entregaId() + ": " + o.detalle()));
        plan.advertencias().forEach(a -> System.out.println("Advertencia " + a.tipo() + ": " + a.mensaje()));
    }

    /** Mueve la ventana de una entrega y simula que el chofer ya salio del deposito. */
    private static void reoptimizar(VrpEngine motor, PlanDeRuteo plan) {
        Entrega primera = plan.rutas().get(0).paradas().get(0).entrega();
        VentanaHoraria nuevaVentana = new VentanaHoraria(LocalTime.of(9, 0), LocalTime.of(13, 0));

        CambiosJornada cambios = new CambiosJornada(
                plan.fecha().atTime(9, 30),
                List.of(new PosicionVehiculo("V1", primera.coordenada(), plan.fecha().atTime(9, 30))),
                List.of(),
                List.of(),
                List.of(new Reprogramacion(primera.id(), nuevaVentana)));

        ResultadoPlanificacion resultado = motor.reoptimizar(plan, cambios);
        switch (resultado) {
            case PlanGenerado generado -> {
                System.out.println("Nueva version: " + generado.plan().version());
                imprimirPlan(generado.plan());
            }
            default -> System.out.println("No se pudo reoptimizar: " + resultado);
        }
    }

    /** Problema de ejemplo: un deposito, cuatro entregas y dos vehiculos. */
    private static ProblemaVRP problemaDeEjemplo() {
        Deposito central = new Deposito("D1", "Central", new Coordenada(-34.6037, -58.3816),
                LocalTime.of(7, 0), LocalTime.of(20, 0), 10);

        List<Entrega> entregas = List.of(
                new Entrega("E1", "Palermo", new Coordenada(-34.5785, -58.4242), 1, 10,
                        new VentanaHoraria(LocalTime.of(8, 0), LocalTime.of(12, 0)), 2),
                new Entrega("E2", "Belgrano", new Coordenada(-34.5627, -58.4583), 2, 15, null, 1),
                new Entrega("E3", "Caballito", new Coordenada(-34.6197, -58.4444), 1, 10, null, 1),
                new Entrega("E4", "San Telmo", new Coordenada(-34.6212, -58.3731), 2, 20,
                        new VentanaHoraria(LocalTime.of(10, 0), LocalTime.of(16, 0)), 3));

        List<Vehiculo> vehiculos = List.of(
                new Vehiculo("V1", "Camion 1", 5, LocalTime.of(8, 0), LocalTime.of(18, 0), "D1", "D1", 1),
                new Vehiculo("V2", "Camion 2", 5, LocalTime.of(8, 30), LocalTime.of(18, 0), "D1", "D1", 1));

        return new ProblemaVRP(FECHA, List.of(central), entregas, vehiculos);
    }

    /**
     * Motor con proveedores en memoria: no hace ninguna llamada HTTP.
     * En produccion se reemplaza por {@code RuteoService.desdeArchivo(...)}.
     */
    private static VrpEngine motorEnMemoria() {
        ParametrosSolver parametros = new ParametrosSolver(
                Objetivo.DISTANCIA, 5, 10_000_000L, 0L, true);
        Planificador planificador = new Planificador(
                new MatrizLineal(), new GeometriaRecta(), new OrToolsVrpSolver(), parametros);
        return VrpEngine.crear(planificador);
    }

    /** Matriz de prueba: distancia haversine por 1.3 (factor de calles) y 30 km/h promedio. */
    private static final class MatrizLineal implements RoutingMatrixProvider {

        private static final double VELOCIDAD_M_S = 30_000.0 / 3_600.0;

        @Override
        public String nombre() {
            return "lineal";
        }

        @Override
        public MatrizRuteo calcular(List<Coordenada> puntos) {
            int n = puntos.size();
            double[][] distancias = new double[n][n];
            long[][] tiempos = new long[n][n];
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    double metros = i == j ? 0 : haversine(puntos.get(i), puntos.get(j)) * 1.3;
                    distancias[i][j] = metros;
                    tiempos[i][j] = Math.round(metros / VELOCIDAD_M_S);
                }
            }
            return new MatrizRuteo(distancias, tiempos);
        }

        private static double haversine(Coordenada a, Coordenada b) {
            double radio = 6_371_000;
            double dLat = Math.toRadians(b.lat() - a.lat());
            double dLon = Math.toRadians(b.lon() - a.lon());
            double lat1 = Math.toRadians(a.lat());
            double lat2 = Math.toRadians(b.lat());
            double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                    + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
            return 2 * radio * Math.asin(Math.sqrt(h));
        }
    }

    /** Geometria de prueba: cada tramo es la recta entre sus dos puntos. */
    private static final class GeometriaRecta implements RouteGeometryProvider {

        @Override
        public String nombre() {
            return "recta";
        }

        @Override
        public List<String> tramos(List<Coordenada> puntosEnOrden) {
            List<String> tramos = new ArrayList<>();
            for (int i = 0; i + 1 < puntosEnOrden.size(); i++) {
                tramos.add(Polyline6.codificar(List.of(puntosEnOrden.get(i), puntosEnOrden.get(i + 1))));
            }
            return tramos;
        }
    }

    private EjemploUso() {
    }
}
