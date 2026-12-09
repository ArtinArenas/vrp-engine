package vrp.engine.testsupport;

import java.time.LocalTime;
import java.util.List;
import vrp.engine.model.Coordenada;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.model.VentanaHoraria;

/** Constructores cortos de modelos para los tests. */
public final class Problemas {

    private Problemas() {
    }

    public static Coordenada c(double lat, double lon) {
        return new Coordenada(lat, lon);
    }

    public static Deposito deposito(String id, double lat, double lon) {
        return new Deposito(id, id, c(lat, lon), LocalTime.of(0, 0), LocalTime.of(23, 59, 59), 0);
    }

    public static Deposito deposito(String id, double lat, double lon, int estadiaMin) {
        return new Deposito(id, id, c(lat, lon), LocalTime.of(0, 0), LocalTime.of(23, 59, 59), estadiaMin);
    }

    public static Entrega entrega(String id, double lat, double lon) {
        return new Entrega(id, id, c(lat, lon), 1, 5, null, 1);
    }

    public static Entrega entrega(String id, double lat, double lon, int demanda) {
        return new Entrega(id, id, c(lat, lon), demanda, 5, null, 1);
    }

    public static Entrega entrega(String id, double lat, double lon, int demanda, VentanaHoraria ventana) {
        return new Entrega(id, id, c(lat, lon), demanda, 5, ventana, 1);
    }

    public static Entrega entrega(String id, String nombre, double lat, double lon, int demanda,
            int servicioMin, VentanaHoraria ventana, int prioridad) {
        return new Entrega(id, nombre, c(lat, lon), demanda, servicioMin, ventana, prioridad);
    }

    public static Vehiculo vehiculo(String id, int capacidad) {
        return new Vehiculo(id, id, capacidad, LocalTime.of(8, 0), LocalTime.of(18, 0), null, null, 1);
    }

    public static Vehiculo vehiculo(String id, int capacidad, LocalTime salida, LocalTime fin, int maxViajes) {
        return new Vehiculo(id, id, capacidad, salida, fin, null, null, maxViajes);
    }

    public static VentanaHoraria ventana(int desdeHora, int hastaHora) {
        return new VentanaHoraria(LocalTime.of(desdeHora, 0), LocalTime.of(hastaHora, 0));
    }

    public static ProblemaVRP problema(Deposito deposito, List<Entrega> entregas, Vehiculo... vehiculos) {
        return new ProblemaVRP(java.time.LocalDate.of(2026, 10, 26), List.of(deposito), entregas,
                List.of(vehiculos));
    }

    public static ProblemaVRP problema(List<Deposito> depositos, List<Entrega> entregas, List<Vehiculo> vehiculos) {
        return new ProblemaVRP(java.time.LocalDate.of(2026, 10, 26), depositos, entregas, vehiculos);
    }
}
