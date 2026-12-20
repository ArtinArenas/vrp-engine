package vrp.engine.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.testsupport.Problemas;

class ModeloBuilderTest {

    private static final Deposito D1 = Problemas.deposito("D1", -34.60, -58.50);
    private static final Entrega E1 = Problemas.entrega("E1", -34.61, -58.51, 2);
    private static final Entrega E2 = Problemas.entrega("E2", -34.62, -58.52, 3);
    private static final Entrega E3 = Problemas.entrega("E3", -34.63, -58.53, 1);

    private static ModeloRuteo construir(ProblemaVRP problema, Map<String, vrp.engine.model.Coordenada> posiciones,
            Long ahoraSeg) {
        return ModeloBuilder.construir(problema, posiciones, ahoraSeg, ParametrosSolver.porDefecto());
    }

    @Test
    void armaLosNodosYLosArreglosDelModelo() {
        ProblemaVRP problema = Problemas.problema(D1, List.of(E1, E2, E3),
                Problemas.vehiculo("V1", 10), Problemas.vehiculo("V2", 20));

        ModeloRuteo m = construir(problema, Map.of(), null);

        assertEquals(4, m.nodos());
        assertEquals(List.of("D1", "E1", "E2", "E3"), m.idsNodo());
        assertEquals(1, m.primerNodoEntrega());
        assertFalse(m.esEntrega(0));
        assertTrue(m.esEntrega(1));
        assertSame(E1, m.entregaDeNodo(1));
        assertSame(E3, m.entregaDeNodo(3));
        assertEquals(2, m.inicios().length);
        assertEquals(0, m.inicios()[0]);
        assertEquals(0, m.fines()[1]);
        assertEquals(8 * 3600, m.salidaSeg()[0]);
        assertEquals(18 * 3600, m.limiteSeg()[0]);
        assertEquals(10, m.capacidad()[0]);
        assertEquals(20, m.capacidad()[1]);
        assertEquals(0, m.demanda()[0]);
        assertEquals(2, m.demanda()[1]);
        assertEquals(3, m.demanda()[2]);
        assertEquals(1, m.demanda()[3]);
        assertEquals(300, m.servicioSeg()[1], "5 minutos de servicio en segundos");
    }

    @Test
    void sinVentanaSeUsaElHorizonteCompleto() {
        ModeloRuteo m = construir(Problemas.problema(D1, List.of(E1), Problemas.vehiculo("V1", 10)),
                Map.of(), null);
        assertEquals(0, m.desdeSeg()[1]);
        assertEquals(ModeloRuteo.HORIZONTE_SEG, m.hastaSeg()[1]);
    }

    @Test
    void respetaLaVentanaHoraria() {
        Entrega conVentana = new Entrega("E1", null, Problemas.c(-34.61, -58.51), 1, 0,
                new vrp.engine.model.VentanaHoraria(LocalTime.of(9, 0), LocalTime.of(12, 30)), 1);
        ModeloRuteo m = construir(Problemas.problema(D1, List.of(conVentana), Problemas.vehiculo("V1", 10)),
                Map.of(), null);
        assertEquals(9 * 3600, m.desdeSeg()[1]);
        assertEquals(12 * 3600 + 30 * 60, m.hastaSeg()[1]);
    }

    @Test
    void laPenalizacionSeMultiplicaPorLaPrioridad() {
        Entrega prioritaria = new Entrega("E1", null, Problemas.c(-34.61, -58.51), 1, 0, null, 3);
        ModeloRuteo m = construir(Problemas.problema(D1, List.of(prioritaria), Problemas.vehiculo("V1", 10)),
                Map.of(), null);
        assertEquals(ParametrosSolver.porDefecto().penalizacionBase() * 3, m.penalizacion()[1]);
    }

    @Test
    void laPosicionGpsDelChoferEsUnNodoDeInicio() {
        vrp.engine.model.Coordenada posicion = Problemas.c(-34.55, -58.45);
        ProblemaVRP problema = Problemas.problema(D1, List.of(E1, E2),
                Problemas.vehiculo("V1", 10), Problemas.vehiculo("V2", 10));

        ModeloRuteo m = construir(problema, Map.of("V1", posicion), null);

        assertEquals(List.of("D1", "P:V1", "E1", "E2"), m.idsNodo());
        assertEquals(2, m.primerNodoEntrega());
        assertEquals(1, m.inicios()[0], "V1 arranca en su posición");
        assertEquals(0, m.inicios()[1], "V2 sin posición arranca en el depósito");
        assertSame(posicion, m.coordenadas().get(1));
        assertSame(E1, m.entregaDeNodo(2));
        assertFalse(m.esEntrega(1), "la posición no es una entrega");
    }

    @Test
    void ahoraRecortaLaSalidaDelVehiculo() {
        ModeloRuteo m = construir(Problemas.problema(D1, List.of(E1), Problemas.vehiculo("V1", 10)),
                Map.of(), 9 * 3600L + 123);
        assertEquals(9 * 3600L + 123, m.salidaSeg()[0]);
    }

    @Test
    void unaHoraDeFinNulaNoLimitaLaJornada() {
        Vehiculo v = new Vehiculo("V1", null, 10, LocalTime.of(8, 0), null, null, null, 1);
        ModeloRuteo m = construir(Problemas.problema(D1, List.of(E1), v), Map.of(), null);
        assertEquals(-1, m.limiteSeg()[0]);
    }

    @Test
    void unVehiculoConVariosViajesSeVirtualiza() {
        Deposito conEstadia = Problemas.deposito("D1", -34.60, -58.50, 10);
        Vehiculo v = Problemas.vehiculo("V1", 10, LocalTime.of(8, 0), LocalTime.of(18, 0), 2);

        ModeloRuteo m = construir(Problemas.problema(conEstadia, List.of(E1), v), Map.of(), null);

        assertEquals(2, m.vehiculos().size());
        assertEquals("V1", m.vehiculos().get(0).id());
        assertEquals("V1", m.vehiculos().get(1).id());
        assertEquals(8 * 3600, m.salidaSeg()[0]);
        assertEquals(8 * 3600 + 600, m.salidaSeg()[1], "el segundo viaje arranca después de la estadía");
        assertEquals(600, m.estadiaDepositoSeg(0));
        assertEquals(0, m.estadiaDepositoSeg(1), "el último viaje no tiene estadía pendiente");
    }

    @Test
    void unVehiculoSinHoraDeSalidaFallaAlConstruirElModelo() {
        Vehiculo sinSalida = new Vehiculo("V1", null, 10, null, null, null, null, 1);
        org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                () -> construir(Problemas.problema(D1, List.of(E1), sinSalida), Map.of(), null));
    }

    @Test
    void losViajesVirtualesCompartenLaFlota() {
        Vehiculo v1 = Problemas.vehiculo("V1", 10, LocalTime.of(8, 0), LocalTime.of(18, 0), 3);
        Vehiculo v2 = Problemas.vehiculo("V2", 20, LocalTime.of(8, 0), LocalTime.of(18, 0), 1);
        ModeloRuteo m = construir(Problemas.problema(D1, List.of(E1), v1, v2), Map.of(), null);

        assertEquals(4, m.vehiculos().size());
        assertEquals(List.of(10L, 10L, 10L, 20L), List.of(m.capacidad()[0], m.capacidad()[1],
                m.capacidad()[2], m.capacidad()[3]));
    }

    private static Deposito depositoConHorario(LocalTime abre, LocalTime cierra) {
        return new Deposito("D1", "D1", D1.coordenada(), abre, cierra, 0);
    }

    @Test
    void elHorarioDelDepositoAcotaSalidaYRegreso() {
        Vehiculo v = Problemas.vehiculo("V1", 10, LocalTime.of(7, 0), LocalTime.of(20, 0), 1);
        ModeloRuteo m = construir(Problemas.problema(
                depositoConHorario(LocalTime.of(9, 0), LocalTime.of(18, 0)), List.of(E1), v), Map.of(), null);

        assertEquals(9 * 3600, m.salidaSeg()[0], "la salida espera la apertura");
        assertEquals(18 * 3600, m.salidaMaxSeg()[0]);
        assertEquals(18 * 3600, m.limiteSeg()[0], "el cierre es anterior al fin de jornada");
    }

    @Test
    void losHorariosQueCruzanLaMedianocheTerminanAlDiaSiguiente() {
        Vehiculo v = Problemas.vehiculo("V1", 10, LocalTime.of(20, 0), LocalTime.of(4, 0), 1);
        Entrega cruza = Problemas.entrega("E1", -34.61, -58.51, 1, Problemas.ventana(22, 2));
        Entrega madrugada = Problemas.entrega("E2", -34.62, -58.52, 1, Problemas.ventana(1, 3));
        Entrega deNoche = Problemas.entrega("E3", -34.63, -58.53, 1, Problemas.ventana(21, 23));
        ModeloRuteo m = construir(Problemas.problema(
                depositoConHorario(LocalTime.of(18, 0), LocalTime.of(5, 0)), List.of(cruza, madrugada, deNoche), v),
                Map.of(), null);

        int e = m.primerNodoEntrega();
        assertEquals(22 * 3600, m.desdeSeg()[e]);
        assertEquals(26 * 3600, m.hastaSeg()[e]);
        assertEquals(25 * 3600, m.desdeSeg()[e + 1], "termina antes de la salida: es la madrugada siguiente");
        assertEquals(27 * 3600, m.hastaSeg()[e + 1]);
        assertEquals(21 * 3600, m.desdeSeg()[e + 2]);
        assertEquals(23 * 3600, m.hastaSeg()[e + 2]);
        assertEquals(20 * 3600, m.salidaSeg()[0]);
        assertEquals(28 * 3600, m.limiteSeg()[0], "fin de jornada 04:00 del día siguiente");
        assertEquals(29 * 3600, m.salidaMaxSeg()[0], "el depósito cierra 05:00 del día siguiente");
    }

    @Test
    void unDepositoNocturnoYaEstaAbiertoALaMadrugada() {
        Vehiculo v = Problemas.vehiculo("V1", 10, LocalTime.of(3, 0), LocalTime.of(12, 0), 1);
        ModeloRuteo m = construir(Problemas.problema(
                depositoConHorario(LocalTime.of(18, 0), LocalTime.of(5, 0)), List.of(E1), v), Map.of(), null);

        assertEquals(3 * 3600, m.salidaSeg()[0], "sale a su hora: el depósito abrió la noche anterior");
        assertEquals(5 * 3600, m.salidaMaxSeg()[0]);
        assertEquals(5 * 3600, m.limiteSeg()[0]);
    }

    @Test
    void unCierreDe2359NoLimita() {
        Vehiculo v = new Vehiculo("V1", null, 10, LocalTime.of(8, 0), null, null, null, 1);
        for (LocalTime cierre : List.of(LocalTime.of(23, 59), LocalTime.of(23, 59, 59), LocalTime.MAX)) {
            ModeloRuteo m = construir(Problemas.problema(
                    depositoConHorario(LocalTime.MIN, cierre), List.of(E1), v), Map.of(), null);
            assertEquals(ModeloRuteo.SIN_LIMITE, m.limiteSeg()[0], cierre.toString());
            assertEquals(ModeloRuteo.SIN_LIMITE, m.salidaMaxSeg()[0], cierre.toString());
        }
    }

    @Test
    void desdeUnaPosicionGpsNoAplicaElHorarioDeSalidaDelDeposito() {
        Vehiculo v = Problemas.vehiculo("V1", 10);
        ModeloRuteo m = construir(Problemas.problema(
                        depositoConHorario(LocalTime.of(9, 0), LocalTime.of(18, 0)), List.of(E1), v),
                Map.of("V1", Problemas.c(-34.605, -58.505)), null);

        assertEquals(8 * 3600, m.salidaSeg()[0]);
        assertEquals(ModeloRuteo.SIN_LIMITE, m.salidaMaxSeg()[0]);
        assertEquals(18 * 3600, m.limiteSeg()[0], "el regreso igual debe ser antes del cierre");
    }

    @Test
    void losViajesConocenSuViajeAnterior() {
        Vehiculo unViaje = Problemas.vehiculo("V1", 10);
        Vehiculo tresViajes = Problemas.vehiculo("V2", 10, LocalTime.of(8, 0), LocalTime.of(18, 0), 3);
        ModeloRuteo m = construir(Problemas.problema(D1, List.of(E1), unViaje, tresViajes), Map.of(), null);

        assertEquals(-1, m.viajeAnterior()[0], "V1 tiene un solo viaje");
        assertEquals(-1, m.viajeAnterior()[1], "primer viaje de V2");
        assertEquals(1, m.viajeAnterior()[2]);
        assertEquals(2, m.viajeAnterior()[3]);
    }
}
